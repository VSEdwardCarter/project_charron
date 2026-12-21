import argparse
import json
from pathlib import Path

import numpy as np
import pandas as pd
import pyarrow.parquet as pq

from assess_structural_freight import write_products


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.0"

SOURCES = [
    {
        "source": "EIA",
        "file": "fact_fuel_price.parquet",
        "date": "observation_date",
        "value": "price_usd_per_gallon",
    },
    {
        "source": "BLS",
        "file": "fact_trucking_price_index.parquet",
        "date": "month_start",
        "value": "index_value",
    },
    {
        "source": "BTS",
        "file": "fact_transportation_indicator.parquet",
        "date": "period_start",
        "value": "value",
    },
]

SERIES_KEYS = [
    "source_name",
    "source_series_id",
    "indicator_id",
    "geography_id",
    "geography",
    "frequency",
    "unit",
]


def load_references(catalog_id):

    geography = {
        row["geography_id"]: row["name"]
        for row in pq.read_table(
            ROOT / "processed" / "reference"
            / catalog_id / "dim_geography.parquet"
        ).to_pylist()
    }

    indicators = pq.read_table(
        ROOT / "processed" / "indicator"
        / catalog_id / "dim_indicator.parquet"
    ).to_pandas()

    indicators = indicators[
        [
            "indicator_id",
            "source_name",
            "source_series_id",
            "frequency",
            "unit",
            "base_period",
            "seasonally_adjusted",
        ]
    ]

    if indicators["indicator_id"].duplicated().any():
        raise RuntimeError(
            "Repeated indicator definitions"
        )

    return geography, indicators


def load_observations(
    catalog_id,
    definition,
    geography,
    indicators,
):

    path = (
        ROOT / "processed" / "facts"
        / catalog_id / "market_indicators"
        / definition["file"]
    )

    source = pq.read_table(path).to_pandas()

    df = pd.DataFrame({
        "indicator_id": source["indicator_id"],
        "geography_id": source["geography_id"],
        "source_release_id": source["source_release_id"],
        "observation_date": pd.to_datetime(
            source[definition["date"]],
            errors="raise",
        ),
        "measurement": pd.to_numeric(
            source[definition["value"]],
            errors="raise",
        ),
        "quality_flags": source["quality_flags"],
    })

    if "preliminary" in source.columns:

        df["preliminary"] = (
            source["preliminary"].astype("boolean")
        )

    else:

        df["preliminary"] = pd.Series(
            pd.NA,
            index=df.index,
            dtype="boolean",
        )

    df = df.merge(
        indicators,
        on="indicator_id",
        how="left",
        validate="many_to_one",
    )

    if df["source_series_id"].isna().any():
        raise RuntimeError(
            "Unresolved indicator definition"
        )

    if not df["source_name"].eq(
        definition["source"]
    ).all():

        raise RuntimeError(
            "Unexpected indicator source"
        )

    if not df["frequency"].isin(
        ["weekly", "monthly"]
    ).all():

        raise RuntimeError(
            "Unexpected indicator frequency"
        )

    if "frequency" in source.columns:

        source_frequency = (
            source["indicator_id"]
            .map(
                indicators.set_index(
                    "indicator_id"
                )["frequency"]
            )
        )

        if not source["frequency"].eq(
            source_frequency
        ).all():

            raise RuntimeError(
                "Source frequency differs from definition"
            )

    df["geography"] = (
        df["geography_id"].map(geography)
    )

    if df["geography"].isna().any():
        raise RuntimeError(
            "Unresolved indicator geography"
        )

    if df["observation_date"].isna().any():
        raise RuntimeError(
            "Missing observation date"
        )

    valid = df["measurement"].dropna()

    if not np.isfinite(valid).all():
        raise RuntimeError(
            "Nonfinite indicator measurement"
        )

    df["period_start"] = df["observation_date"]

    monthly = df["frequency"].eq("monthly")

    df.loc[monthly, "period_start"] = (
        df.loc[monthly, "observation_date"]
        .dt.to_period("M")
        .dt.to_timestamp()
    )

    df["year"] = df["period_start"].dt.year
    df["month"] = df["period_start"].dt.month
    df["valid_observation"] = df["measurement"].notna()

    key = [
        "indicator_id",
        "geography_id",
        "period_start",
    ]

    if df.duplicated(key).any():
        raise RuntimeError(
            "Repeated indicator reporting periods"
        )

    print(
        f"{definition['source']:5s} | "
        f"Records: {len(df):,} | "
        f"Valid: {df['valid_observation'].sum():,}"
    )

    return df


def build_annual_summaries(monthly):

    annual = (
        monthly.groupby(
            SERIES_KEYS + ["year"],
            dropna=False,
        )
        .agg(
            observed_months=("month", "nunique"),
            valid_months=("measurement", "count"),
            mean_value=("measurement", "mean"),
            minimum_value=("measurement", "min"),
            maximum_value=("measurement", "max"),
            preliminary_months=(
                "preliminary",
                lambda values: int(
                    values.fillna(False).sum()
                ),
            ),
        )
        .reset_index()
    )

    annual["missing_measurements"] = (
        annual["observed_months"]
        - annual["valid_months"]
    )

    annual["unobserved_months"] = (
        12 - annual["observed_months"]
    )

    annual["complete_year"] = (
        annual["valid_months"].eq(12)
    )

    return annual


def build_price_rebasing(monthly, reference_year):

    prices = monthly.loc[
        monthly["source_name"].eq("BLS")
    ].copy()

    keys = [
        "indicator_id",
        "geography_id",
    ]

    reference = (
        prices.loc[
            prices["year"].eq(reference_year)
        ]
        .groupby(keys)
        .agg(
            reference_value=("measurement", "mean"),
            reference_months=("measurement", "count"),
        )
        .reset_index()
    )

    reference = reference.loc[
        reference["reference_months"].eq(12)
        & reference["reference_value"].gt(0)
    ]

    prices = prices.merge(
        reference,
        on=keys,
        how="left",
        validate="many_to_one",
    )

    prices["reference_year"] = reference_year

    prices["rebased_index"] = (
        prices["measurement"]
        / prices["reference_value"]
        * 100
    )

    prices["reference_available"] = (
        prices["reference_value"].notna()
    )

    return prices


def build_ytd_comparison(monthly):

    current_year = int(monthly["year"].max())
    previous_year = current_year - 1

    comparisons = []

    for identifiers, group in monthly.groupby(
        SERIES_KEYS,
        dropna=False,
    ):

        selected = group.loc[
            group["year"].isin(
                [previous_year, current_year]
            )
        ]

        values = selected.pivot(
            index="month",
            columns="year",
            values="measurement",
        ).reindex(
            columns=[previous_year, current_year]
        )

        matched = values.dropna()

        previous = matched[previous_year].mean()
        current = matched[current_year].mean()

        record = dict(
            zip(SERIES_KEYS, identifiers)
        )

        preliminary = group.loc[
            group["year"].eq(current_year)
            & group["month"].isin(matched.index),
            "preliminary",
        ]

        record.update({
            "previous_year": previous_year,
            "current_year": current_year,
            "matched_months": len(matched),
            "matched_month_numbers": ",".join(
                str(month)
                for month in matched.index
            ),
            "previous_mean": previous,
            "current_mean": current,
            "measurement_change": current - previous,
            "change_pct": (
                (current / previous - 1) * 100
                if pd.notna(previous) and previous > 0
                else None
            ),
            "current_preliminary_months": int(
                preliminary.fillna(False).sum()
            ),
            "comparison_available": not matched.empty,
        })

        comparisons.append(record)

    return pd.DataFrame(comparisons)


def build_series_coverage(df):

    coverage = (
        df.groupby(
            SERIES_KEYS,
            dropna=False,
        )
        .agg(
            first_reporting_period=("period_start", "min"),
            last_reporting_period=("period_start", "max"),
            source_records=("period_start", "size"),
            valid_records=("measurement", "count"),
            first_valid_period=(
                "period_start",
                lambda values: values[
                    df.loc[
                        values.index,
                        "valid_observation",
                    ]
                ].min(),
            ),
            last_valid_period=(
                "period_start",
                lambda values: values[
                    df.loc[
                        values.index,
                        "valid_observation",
                    ]
                ].max(),
            ),
        )
        .reset_index()
    )

    coverage["missing_measurements"] = (
        coverage["source_records"]
        - coverage["valid_records"]
    )

    coverage["valid_coverage_pct"] = (
        coverage["valid_records"]
        / coverage["source_records"]
        * 100
    )

    return coverage


def reconcile(df, annual, coverage):

    monthly = df.loc[
        df["frequency"].eq("monthly")
    ]

    if int(
        coverage["source_records"].sum()
    ) != len(df):

        raise RuntimeError(
            "Indicator coverage record mismatch"
        )

    if int(
        coverage["valid_records"].sum()
    ) != int(df["valid_observation"].sum()):

        raise RuntimeError(
            "Valid indicator coverage mismatch"
        )

    if int(
        annual["observed_months"].sum()
    ) != len(monthly):

        raise RuntimeError(
            "Annual observation reconciliation failed"
        )

    if int(
        annual["valid_months"].sum()
    ) != int(monthly["valid_observation"].sum()):

        raise RuntimeError(
            "Annual valid observation mismatch"
        )

    print(
        f"PASS | Source observations: {len(df):,}"
    )

    print(
        f"PASS | Monthly observations: {len(monthly):,}"
    )

    print(
        "PASS | Weekly observations: "
        f"{len(df) - len(monthly):,}"
    )

    print("PASS | Valid measurement reconciliation")


def main():

    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    parser.add_argument(
        "--reference-year",
        type=int,
        required=True,
    )

    args = parser.parse_args()

    validation = (
        ROOT / "results" / "validation"
        / args.catalog_id
        / "analytical_validation.json"
    )

    if not validation.is_file():
        raise RuntimeError(
            "Analytical validation report is missing"
        )

    print("===== MARKET AND OPERATING COST INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {args.catalog_id}")

    geography, indicators = load_references(
        args.catalog_id
    )

    print("\n===== LOAD MARKET OBSERVATIONS =====")

    observations = pd.concat(
        [
            load_observations(
                args.catalog_id,
                definition,
                geography,
                indicators,
            )
            for definition in SOURCES
        ],
        ignore_index=True,
    )

    observations["preliminary"] = (
        observations["preliminary"].astype("boolean")
    )

    observations["seasonally_adjusted"] = (
        observations["seasonally_adjusted"].astype("boolean")
    )

    monthly = observations.loc[
        observations["frequency"].eq("monthly")
    ].copy()

    print("\n===== BUILD ANNUAL SUMMARIES =====")

    annual = build_annual_summaries(monthly)

    print("\n===== BUILD PRICE INDEX REBASING =====")

    prices = build_price_rebasing(
        monthly,
        args.reference_year,
    )

    print("\n===== BUILD MATCHED YTD COMPARISONS =====")

    comparisons = build_ytd_comparison(monthly)

    print(
        comparisons[
            [
                "source_name",
                "source_series_id",
                "matched_months",
                "previous_mean",
                "current_mean",
                "change_pct",
            ]
        ].round(3).to_string(index=False)
    )

    print("\n===== BUILD SERIES COVERAGE =====")

    coverage = build_series_coverage(observations)

    print(
        coverage[
            [
                "source_name",
                "source_series_id",
                "frequency",
                "source_records",
                "valid_records",
                "missing_measurements",
                "valid_coverage_pct",
            ]
        ].round(2).to_string(index=False)
    )

    print("\n===== SOURCE RECONCILIATION =====")

    reconcile(
        observations,
        annual,
        coverage,
    )

    output = (
        ROOT / "results" / "assessments"
        / args.catalog_id
        / "market_indicators"
        / (
            f"reference-{args.reference_year}"
            f"-v{METHODOLOGY_VERSION}"
        )
    )

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    products = {
        "market_indicator_observations": observations,
        "annual_indicator_summaries": annual,
        "rebased_trucking_price_indices": prices,
        "matched_ytd_indicators": comparisons,
        "indicator_reporting_coverage": coverage,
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
            observations["source_release_id"]
            .unique().tolist()
        ),
        "source_records": len(observations),
        "price_reference_year": args.reference_year,
        "first_observation": str(
            observations["observation_date"].min().date()
        ),
        "last_observation": str(
            observations["observation_date"].max().date()
        ),
        "products": product_manifest,
        "limitations": [
            "Measurement units differ between indicators",
            "Official reporting frequencies are preserved",
            "Missing measurements are not imputed",
            "Annual means are descriptive summaries",
            "Incomplete annual periods are identified",
            "Producer price indices are not freight rates",
            "Price indices are not dollars per mile",
            "Diesel prices do not establish total operating costs",
            "Seasonal adjustment metadata is preserved",
            "Unknown seasonal adjustment status remains unknown",
            "Preliminary measurements remain identifiable",
            "YTD comparisons use matching valid months",
            "No composite market score is calculated",
            "Nominal freight value does not measure physical volume",
            "Observed associations do not establish causality",
        ],
    }

    temporary = output / "manifest.json.part"

    temporary.write_text(
        json.dumps(manifest, indent=2) + "\n",
        encoding="utf-8",
    )

    temporary.replace(output / "manifest.json")

    print(f"\nOutput: {output}")
    print("\n===== MARKET INDICATOR ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
