import argparse
import json
from pathlib import Path

import pandas as pd
import pyarrow.parquet as pq


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.0"


def load_data(catalog_id):

    reference = (
        ROOT / "processed" / "reference" / catalog_id
    )

    fact = (
        ROOT / "processed" / "facts" / catalog_id
        / "usda" / "fact_agricultural_rate.parquet"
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
        row["geography_id"]: row["name"]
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

    df = pq.read_table(fact).to_pandas()

    return df, geography, commodities


def prepare_data(df, geography, commodities):

    df["date"] = pd.to_datetime(
        df["week_ending_date"],
        errors="raise",
    )

    if df["date"].isna().any():
        raise RuntimeError("Missing observation date")

    df["year"] = df["date"].dt.year
    df["month"] = df["date"].dt.month

    df["origin"] = (
        df["origin_geography_id"].map(geography)
    )

    df["destination"] = (
        df["destination_geography_id"].map(geography)
    )

    df["commodity"] = (
        df["commodity_id"].map(commodities)
    )

    for column in [
        "origin",
        "destination",
        "commodity",
    ]:

        if df[column].isna().any():
            raise RuntimeError(
                f"Unresolved reference: {column}"
            )

    numeric_columns = [
        "distance_miles",
        "rate_low_usd",
        "rate_high_usd",
        "rate_midpoint_usd",
        "rate_per_mile_usd",
        "availability_rating",
    ]

    for column in numeric_columns:

        df[column] = pd.to_numeric(
            df[column],
            errors="raise",
        )

    valid_availability = (
        df["availability_rating"].dropna()
    )

    if not valid_availability.isin(
        [1, 2, 3, 4, 5]
    ).all():

        raise RuntimeError(
            "Unexpected availability rating"
        )

    return df


def build_monthly_rates(df):

    keys = [
        "year",
        "month",
        "origin_geography_id",
        "origin",
        "destination_geography_id",
        "destination",
        "commodity_id",
        "commodity",
        "transportation_mode",
        "distance_miles",
    ]

    grouped = df.groupby(
        keys,
        dropna=False,
        observed=True,
    )

    monthly = grouped.agg(
        source_records=("date", "size"),
        observed_weeks=("date", "nunique"),
        valid_midpoint_records=(
            "rate_midpoint_usd", "count"
        ),
        valid_rpm_records=(
            "rate_per_mile_usd", "count"
        ),
        median_rate_usd=(
            "rate_midpoint_usd", "median"
        ),
        minimum_midpoint_usd=(
            "rate_midpoint_usd", "min"
        ),
        maximum_midpoint_usd=(
            "rate_midpoint_usd", "max"
        ),
        median_rpm=(
            "rate_per_mile_usd", "median"
        ),
        minimum_rpm=(
            "rate_per_mile_usd", "min"
        ),
        maximum_rpm=(
            "rate_per_mile_usd", "max"
        ),
        median_reported_low_usd=(
            "rate_low_usd", "median"
        ),
        median_reported_high_usd=(
            "rate_high_usd", "median"
        ),
    ).reset_index()

    monthly["rpm_coverage_pct"] = (
        monthly["valid_rpm_records"]
        / monthly["source_records"]
        * 100
    )

    return monthly


def build_availability(df):

    keys = [
        "date",
        "year",
        "month",
        "origin_geography_id",
        "origin",
        "commodity_id",
        "commodity",
        "transportation_mode",
    ]

    weekly = (
        df.groupby(
            keys,
            dropna=False,
            observed=True,
        )
        .agg(
            source_records=("date", "size"),
            destinations=(
                "destination_geography_id", "nunique"
            ),
            valid_ratings=(
                "availability_rating", "count"
            ),
            distinct_ratings=(
                "availability_rating", "nunique"
            ),
            minimum_rating=(
                "availability_rating", "min"
            ),
            maximum_rating=(
                "availability_rating", "max"
            ),
        )
        .reset_index()
    )

    weekly["rating_status"] = "consistent"

    weekly.loc[
        weekly["distinct_ratings"].eq(0),
        "rating_status",
    ] = "missing"

    weekly.loc[
        weekly["distinct_ratings"].gt(1),
        "rating_status",
    ] = "conflicting"

    weekly["consensus_rating"] = (
        weekly["minimum_rating"].where(
            weekly["rating_status"].eq("consistent")
        )
    )

    weekly["usable_rating"] = (
        weekly["rating_status"].eq("consistent")
    )

    weekly["conflicting_rating"] = (
        weekly["rating_status"].eq("conflicting")
    )

    weekly["missing_rating"] = (
        weekly["rating_status"].eq("missing")
    )

    weekly["tight_capacity"] = (
        weekly["consensus_rating"].ge(4)
        & weekly["usable_rating"]
    )

    monthly_keys = [
        "year",
        "month",
        "origin_geography_id",
        "origin",
        "commodity_id",
        "commodity",
        "transportation_mode",
    ]

    monthly = (
        weekly.groupby(
            monthly_keys,
            dropna=False,
            observed=True,
        )
        .agg(
            observed_weeks=("date", "nunique"),
            source_records=("source_records", "sum"),
            usable_weeks=("usable_rating", "sum"),
            conflicting_weeks=(
                "conflicting_rating", "sum"
            ),
            missing_weeks=("missing_rating", "sum"),
            tight_capacity_weeks=(
                "tight_capacity", "sum"
            ),
            median_availability=(
                "consensus_rating", "median"
            ),
        )
        .reset_index()
    )

    monthly["tight_capacity_pct"] = (
        monthly["tight_capacity_weeks"]
        / monthly["usable_weeks"].where(
            monthly["usable_weeks"].gt(0)
        )
        * 100
    )

    monthly["usable_coverage_pct"] = (
        monthly["usable_weeks"]
        / monthly["observed_weeks"]
        * 100
    )

    return weekly, monthly


def reconcile(df, rates, weekly, monthly):

    source_count = len(df)

    for name, table in [
        ("monthly rates", rates),
        ("weekly availability", weekly),
        ("monthly availability", monthly),
    ]:

        observed = int(
            table["source_records"].sum()
        )

        if observed != source_count:
            raise RuntimeError(
                f"Record reconciliation failed: {name}"
            )

        print(
            f"PASS | {name:25s} "
            f"{observed:>10,}"
        )

    source_rpm = int(
        df["rate_per_mile_usd"].notna().sum()
    )

    monthly_rpm = int(
        rates["valid_rpm_records"].sum()
    )

    if source_rpm != monthly_rpm:
        raise RuntimeError(
            "Valid RPM reconciliation failed"
        )

    print(
        f"PASS | Valid RPM records         "
        f"{source_rpm:>10,}"
    )

    source_midpoint = int(
        df["rate_midpoint_usd"].notna().sum()
    )

    if source_midpoint != int(
        rates["valid_midpoint_records"].sum()
    ):
        raise RuntimeError(
            "Valid midpoint reconciliation failed"
        )

    print(
        f"PASS | Valid midpoint records    "
        f"{source_midpoint:>10,}"
    )

    classified_weeks = (
        monthly["usable_weeks"]
        + monthly["conflicting_weeks"]
        + monthly["missing_weeks"]
    )

    if not classified_weeks.eq(
        monthly["observed_weeks"]
    ).all():

        raise RuntimeError(
            "Availability classification mismatch"
        )

    print("PASS | Availability classification")


def write_products(products, output):

    manifest = []

    for name, table in products.items():

        destination = output / f"{name}.parquet"
        temporary = destination.with_suffix(
            ".parquet.part"
        )

        table.to_parquet(
            temporary,
            index=False,
            compression="zstd",
        )

        actual = pq.ParquetFile(
            temporary
        ).metadata.num_rows

        if actual != len(table):
            raise RuntimeError(
                f"Persistence validation failed: {name}"
            )

        temporary.replace(destination)

        manifest.append({
            "name": name,
            "file": destination.name,
            "records": len(table),
            "bytes": destination.stat().st_size,
        })

        print(
            f"{name:32s} "
            f"{len(table):>10,} records"
        )

    return manifest


def main():

    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    args = parser.parse_args()

    print("===== AGRICULTURAL RATE INTELLIGENCE =====")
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

    print(f"Source observations: {len(df):,}")
    print(f"First observation: {df['date'].min()}")
    print(f"Last observation: {df['date'].max()}")

    print("\n===== RATE OBSERVATION COVERAGE =====")

    coverage = (
        df.groupby("year")
        .agg(
            source_records=("date", "size"),
            reporting_weeks=("date", "nunique"),
            valid_rpm=("rate_per_mile_usd", "count"),
            valid_midpoint=("rate_midpoint_usd", "count"),
        )
    )

    print(coverage.to_string())

    print("\n===== MONTHLY CORRIDOR RATE AGGREGATION =====")

    rates = build_monthly_rates(df)

    print(f"Monthly observations: {len(rates):,}")

    print("\n===== AVAILABILITY RECONCILIATION =====")

    weekly, monthly = build_availability(df)

    print(f"Weekly observations: {len(weekly):,}")
    print(f"Monthly observations: {len(monthly):,}")

    print("\nRating status:")

    print(
        weekly.groupby("rating_status")
        .agg(
            weekly_observations=("date", "size"),
            source_records=("source_records", "sum"),
        )
        .to_string()
    )

    conflicts = weekly.loc[
        weekly["rating_status"].eq("conflicting")
    ]

    print("\n===== ORIGINS WITH CONFLICTING RATINGS =====")

    print(
        conflicts.groupby("origin")
        .agg(
            conflicting_weeks=("date", "size"),
            source_records=("source_records", "sum"),
        )
        .sort_values(
            "conflicting_weeks",
            ascending=False,
        )
        .head(20)
        .to_string()
    )

    print("\n===== ANALYTICAL RECONCILIATION =====")

    reconcile(
        df,
        rates,
        weekly,
        monthly,
    )

    output = (
        ROOT / "results" / "assessments"
        / args.catalog_id
        / "agricultural_rates"
        / f"v{METHODOLOGY_VERSION}"
    )

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    products = {
        "weekly_rate_observations": df,
        "monthly_corridor_rates": rates,
        "weekly_origin_availability": weekly,
        "monthly_origin_availability": monthly,
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    product_manifest = write_products(
        products,
        output,
    )

    manifest = {
        "catalog_id": args.catalog_id,
        "methodology_version": METHODOLOGY_VERSION,
        "source_release_ids": sorted(
            df["source_release_id"].unique().tolist()
        ),
        "source_records": len(df),
        "first_observation": str(df["date"].min().date()),
        "last_observation": str(df["date"].max().date()),
        "products": product_manifest,
        "limitations": [
            "USDA refrigerated agricultural freight only",
            "Rates represent reported corridor observations",
            "Commodity descriptions may represent mixed cargo",
            "Calendar periods use observation dates",
            "Reporting coverage changes over time",
            "Missing rates are not imputed",
            "Monthly medians are not additive",
            "Availability is an ordinal measurement",
            "Availability ratings of 4 or 5 indicate tight capacity",
            "Conflicting ratings remain in weekly observations",
            "Conflicts are excluded from consensus statistics",
            "Consensus availability is provisional",
        ],
    }

    temporary = output / "manifest.json.part"

    temporary.write_text(
        json.dumps(manifest, indent=2) + "\n",
        encoding="utf-8",
    )

    temporary.replace(
        output / "manifest.json"
    )

    print(f"\nOutput: {output}")
    print("\n===== AGRICULTURAL RATE ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
