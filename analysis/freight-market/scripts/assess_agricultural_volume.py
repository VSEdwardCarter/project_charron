import argparse
import json
from functools import lru_cache
from pathlib import Path

import pandas as pd
import pyarrow.parquet as pq


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.0"
HISTORICAL_START_YEAR = 2020
TONS_PER_SOURCE_UNIT = 5.0


def load_data(catalog_id):

    reference = (
        ROOT / "processed" / "reference" / catalog_id
    )

    fact = (
        ROOT / "processed" / "facts" / catalog_id
        / "usda" / "fact_agricultural_volume.parquet"
    )

    validation = (
        ROOT / "results" / "validation" / catalog_id
        / "analytical_validation.json"
    )

    if not validation.is_file():
        raise RuntimeError(
            "Analytical validation report is missing"
        )

    geography = {
        row["geography_id"]: row
        for row in pq.read_table(
            reference / "dim_geography.parquet"
        ).to_pylist()
    }

    commodities = {
        row["commodity_id"]: row["name"]
        for row in pq.read_table(
            reference / "dim_commodity.parquet"
        ).to_pylist()
    }

    df = pq.read_table(
        fact,
        columns=[
            "observation_date",
            "origin_geography_id",
            "commodity_id",
            "source_marketing_season",
            "source_volume_tenkunits",
            "source_release_id",
        ],
    ).to_pandas()

    return df, geography, commodities


def prepare_data(df, geography, commodities):

    @lru_cache(maxsize=None)
    def resolve_region(identifier):

        visited = set()

        while identifier is not None:

            if identifier in visited:
                raise RuntimeError(
                    "Circular geographic hierarchy"
                )

            visited.add(identifier)

            row = geography[identifier]

            if (
                row["geography_system"] == "USDA_VOLUME"
                and row["geography_type"]
                == "agricultural_region"
            ):
                return identifier

            identifier = row["parent_geography_id"]

        raise RuntimeError(
            "Unable to resolve agricultural region"
        )

    df["date"] = pd.to_datetime(
        df["observation_date"],
        errors="raise",
    )

    if df["date"].isna().any():
        raise RuntimeError("Missing observation dates")

    df["year"] = df["date"].dt.year
    df["month"] = df["date"].dt.month

    df["region_id"] = (
        df["origin_geography_id"].map(resolve_region)
    )

    df["region"] = df["region_id"].map(
        lambda identifier: geography[identifier]["name"]
    )

    df["commodity"] = (
        df["commodity_id"].map(commodities)
    )

    if df["commodity"].isna().any():
        raise RuntimeError("Unresolved commodity")

    df["short_tons"] = (
        pd.to_numeric(
            df["source_volume_tenkunits"],
            errors="raise",
        )
        * TONS_PER_SOURCE_UNIT
    )

    df["negative_volume"] = df["short_tons"].lt(0)
    df["reported_zero"] = df["short_tons"].eq(0)

    return df


def aggregate_volume(df, keys):

    groups = df.groupby(
        keys,
        dropna=False,
        observed=True,
    )

    summary = groups.agg(
        records=("short_tons", "size"),
        valid_records=("short_tons", "count"),
        reporting_days=("date", "nunique"),
        negative_records=("negative_volume", "sum"),
        zero_records=("reported_zero", "sum"),
    )

    summary["reported_short_tons"] = (
        groups["short_tons"].sum(min_count=1)
    )

    summary["missing_records"] = (
        summary["records"] - summary["valid_records"]
    )

    return summary.reset_index()


def build_monthly_observations(df):

    # Retain the geographic, commodity and marketing
    # season dimensions required for future filtering.

    detail = aggregate_volume(
        df,
        [
            "year",
            "month",
            "region_id",
            "region",
            "origin_geography_id",
            "commodity_id",
            "commodity",
            "source_marketing_season",
        ],
    )

    regional = aggregate_volume(
        df,
        [
            "year",
            "month",
            "region_id",
            "region",
        ],
    )

    regional["scope"] = "region"

    overall = aggregate_volume(
        df,
        ["year", "month"],
    )

    overall["scope"] = "all_reported"
    overall["region_id"] = "ALL_REPORTED"
    overall["region"] = "All reported regions"

    monthly = pd.concat(
        [overall, regional],
        ignore_index=True,
    )

    return detail, monthly


def build_seasonal_profiles(
    monthly,
    recent_start_year,
    baseline_end_year,
):

    geography_keys = [
        "scope",
        "region_id",
        "region",
    ]

    annual_keys = geography_keys + ["year"]

    annual = (
        monthly.groupby(annual_keys)
        .agg(
            observed_months=("month", "nunique"),
            valid_months=("reported_short_tons", "count"),
            reported_short_tons=(
                "reported_short_tons",
                lambda values: values.sum(min_count=1),
            ),
            records=("records", "sum"),
            missing_records=("missing_records", "sum"),
            negative_months=(
                "reported_short_tons",
                lambda values: int(values.lt(0).sum()),
            ),
        )
        .reset_index()
    )

    annual["eligible_for_seasonality"] = (
        annual["observed_months"].eq(12)
        & annual["valid_months"].eq(12)
        & annual["reported_short_tons"].gt(0)
        & annual["negative_months"].eq(0)
        & annual["year"].between(
            HISTORICAL_START_YEAR,
            baseline_end_year,
        )
    )

    reference = annual.loc[
        annual["eligible_for_seasonality"]
    ].copy()

    reference["annual_monthly_average"] = (
        reference["reported_short_tons"] / 12
    )

    indexed = monthly.merge(
        reference[
            annual_keys + ["annual_monthly_average"]
        ],
        on=annual_keys,
        how="inner",
        validate="many_to_one",
    )

    indexed["seasonal_index"] = (
        indexed["reported_short_tons"]
        / indexed["annual_monthly_average"]
        * 100
    )

    profiles = []

    for baseline_name, start_year in [
        ("historical", HISTORICAL_START_YEAR),
        ("recent", recent_start_year),
    ]:

        selected = indexed.loc[
            indexed["year"].between(
                start_year,
                baseline_end_year,
            )
        ]

        profile = (
            selected.groupby(
                geography_keys + ["month"]
            )["seasonal_index"]
            .agg(
                median_index="median",
                mean_index="mean",
                minimum_index="min",
                maximum_index="max",
                standard_deviation="std",
                historical_years="count",
            )
            .reset_index()
        )

        profile["baseline"] = baseline_name
        profile["baseline_start_year"] = start_year
        profile["baseline_end_year"] = baseline_end_year

        profile["expected_years"] = (
            baseline_end_year - start_year + 1
        )

        profile["year_coverage_pct"] = (
            profile["historical_years"]
            / profile["expected_years"]
            * 100
        )

        profiles.append(profile)

    profiles = pd.concat(
        profiles,
        ignore_index=True,
    )

    return annual, indexed, profiles


def reconcile(df, detail, monthly):

    source_total = float(
        df["short_tons"].sum()
    )

    detail_total = float(
        detail["reported_short_tons"].sum()
    )

    regional_total = float(
        monthly.loc[
            monthly["scope"].eq("region"),
            "reported_short_tons",
        ].sum()
    )

    overall_total = float(
        monthly.loc[
            monthly["scope"].eq("all_reported"),
            "reported_short_tons",
        ].sum()
    )

    for name, value in [
        ("monthly detail", detail_total),
        ("regional observations", regional_total),
        ("overall observations", overall_total),
    ]:

        if abs(value - source_total) > 0.01:
            raise RuntimeError(
                f"Tonnage reconciliation failed: {name}"
            )

        print(
            f"PASS | {name:25s} "
            f"{value:,.2f} short tons"
        )

    if int(detail["records"].sum()) != len(df):
        raise RuntimeError(
            "Detail record count reconciliation failed"
        )

    print("PASS | Source record count")

    return source_total


def main():

    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    parser.add_argument(
        "--recent-start-year",
        type=int,
        required=True,
    )

    parser.add_argument(
        "--baseline-end-year",
        type=int,
        required=True,
    )

    args = parser.parse_args()

    if not (
        HISTORICAL_START_YEAR
        <= args.recent_start_year
        <= args.baseline_end_year
    ):
        raise RuntimeError("Invalid baseline period")

    print("===== AGRICULTURAL SEASONAL INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {args.catalog_id}")

    df, geography, commodities = load_data(
        args.catalog_id
    )

    df = prepare_data(
        df,
        geography,
        commodities,
    )

    if args.baseline_end_year >= df["year"].max():
        raise RuntimeError(
            "Baseline must end before the latest "
            "observation year"
        )

    print(f"Source records: {len(df):,}")
    print(f"First observation: {df['date'].min()}")
    print(f"Last observation: {df['date'].max()}")

    print("\n===== BUILD MONTHLY OBSERVATIONS =====")

    detail, monthly = build_monthly_observations(df)

    print(f"Detailed monthly records: {len(detail):,}")
    print(f"Regional and overall records: {len(monthly):,}")

    print("\n===== BUILD SEASONAL PROFILES =====")

    annual, indexed, profiles = build_seasonal_profiles(
        monthly,
        args.recent_start_year,
        args.baseline_end_year,
    )

    print(f"Annual observations: {len(annual):,}")
    print(f"Indexed observations: {len(indexed):,}")
    print(f"Seasonal profiles: {len(profiles):,}")

    print("\n===== SOURCE RECONCILIATION =====")

    total_tons = reconcile(
        df,
        detail,
        monthly,
    )

    print("\n===== REGIONAL BASELINE COVERAGE =====")

    regional = annual.loc[
        annual["scope"].eq("region")
        & annual["year"].between(
            HISTORICAL_START_YEAR,
            args.baseline_end_year,
        )
    ]

    coverage = regional.pivot(
        index="region",
        columns="year",
        values="eligible_for_seasonality",
    )

    print(coverage.to_string())

    print("\n===== OVERALL SEASONAL PROFILES =====")

    overall = profiles.loc[
        profiles["scope"].eq("all_reported")
    ]

    comparison = overall.pivot(
        index="month",
        columns="baseline",
        values="median_index",
    )

    print(comparison.round(2).to_string())

    print("\n===== REGIONAL PEAK MONTHS =====")

    recent = profiles.loc[
        profiles["baseline"].eq("recent")
        & profiles["scope"].eq("region")
    ]

    peaks = recent.loc[
        recent.groupby("region_id")
        ["median_index"].idxmax()
    ]

    print(
        peaks[
            [
                "region",
                "month",
                "median_index",
                "historical_years",
                "year_coverage_pct",
            ]
        ]
        .sort_values("region")
        .round(2)
        .to_string(index=False)
    )

    output = (
        ROOT / "results" / "assessments"
        / args.catalog_id
        / "agricultural_volume"
        / (
            f"recent-{args.recent_start_year}"
            f"-{args.baseline_end_year}"
            f"-v{METHODOLOGY_VERSION}"
        )
    )

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    products = {
        "monthly_commodity_volume": detail,
        "monthly_regional_volume": monthly,
        "annual_volume_coverage": annual,
        "monthly_seasonal_indices": indexed,
        "seasonal_profiles": profiles,
    }

    manifest = {
        "catalog_id": args.catalog_id,
        "methodology_version": METHODOLOGY_VERSION,
        "source_release_ids": sorted(
            df["source_release_id"].unique().tolist()
        ),
        "historical_start_year": HISTORICAL_START_YEAR,
        "recent_start_year": args.recent_start_year,
        "baseline_end_year": args.baseline_end_year,
        "first_observation": str(df["date"].min().date()),
        "last_observation": str(df["date"].max().date()),
        "source_records": len(df),
        "reported_short_tons": total_tons,
        "weight_unit": "short_tons",
        "products": [],
        "limitations": [
            "USDA specialty crop freight coverage only",
            "Missing observations are not imputed",
            "Reported negative corrections are retained",
            "Seasonal baselines exclude incomplete years",
            "Month indices reflect reported weight",
            "All reported regions include import regions",
            "Sparse seasonal profiles require separate treatment",
        ],
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    for name, table in products.items():

        destination = output / f"{name}.parquet"
        temporary = destination.with_suffix(".parquet.part")

        table.to_parquet(
            temporary,
            index=False,
            compression="zstd",
        )

        observed_rows = pq.ParquetFile(
            temporary
        ).metadata.num_rows

        if observed_rows != len(table):
            raise RuntimeError(
                f"Persistence validation failed: {name}"
            )

        temporary.replace(destination)

        manifest["products"].append({
            "name": name,
            "file": destination.name,
            "records": len(table),
            "bytes": destination.stat().st_size,
        })

        print(
            f"{name:32s} "
            f"{len(table):>10,} records"
        )

    temporary_manifest = output / "manifest.json.part"

    temporary_manifest.write_text(
        json.dumps(manifest, indent=2) + "\n",
        encoding="utf-8",
    )

    temporary_manifest.replace(
        output / "manifest.json"
    )

    print(f"\nOutput: {output}")
    print("\n===== AGRICULTURAL ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
