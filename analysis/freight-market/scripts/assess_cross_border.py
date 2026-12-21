import argparse
import json
from pathlib import Path

import numpy as np
import pandas as pd
import pyarrow.parquet as pq

from assess_structural_freight import (
    load_references,
    write_products,
)


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.0"
HISTORICAL_START_YEAR = 2020

PORT_KEYS = [
    "country",
    "port_geography_id",
    "port",
]


def load_data(catalog_id):

    geography, _ = load_references(catalog_id)

    path = (
        ROOT / "processed" / "facts"
        / catalog_id / "market_indicators"
        / "fact_border_crossing.parquet"
    )

    df = pq.read_table(
        path,
        columns=[
            "month_start",
            "port_geography_id",
            "border_country_code",
            "crossing_measure",
            "direction",
            "crossing_count",
            "source_release_id",
        ],
    ).to_pandas()

    df = df.loc[
        df["crossing_measure"].eq("Trucks")
    ].copy()

    if not df["direction"].eq("inbound").all():
        raise RuntimeError(
            "Unexpected crossing direction"
        )

    df["date"] = pd.to_datetime(
        df["month_start"],
        errors="raise",
    )

    if (
        df["date"].isna().any()
        or not df["date"].dt.day.eq(1).all()
    ):
        raise RuntimeError(
            "Invalid monthly reporting period"
        )

    df["year"] = df["date"].dt.year
    df["month"] = df["date"].dt.month
    df["days"] = df["date"].dt.days_in_month

    df["country"] = df["border_country_code"]

    df["port"] = (
        df["port_geography_id"].map(
            lambda identifier: geography[
                identifier
            ]["name"]
        )
    )

    df["crossing_count"] = pd.to_numeric(
        df["crossing_count"],
        errors="raise",
    )

    values = df["crossing_count"].dropna()

    if (
        not np.isfinite(values).all()
        or values.lt(0).any()
        or values.mod(1).ne(0).any()
    ):
        raise RuntimeError(
            "Invalid truck crossing count"
        )

    if df.duplicated(
        ["country", "port_geography_id", "date"]
    ).any():

        raise RuntimeError(
            "Repeated port-month crossing observations"
        )

    df["valid_observation"] = (
        df["crossing_count"].notna()
    )

    df["daily_crossings"] = (
        df["crossing_count"] / df["days"]
    )

    return df


def build_reported_activity(df):

    monthly = (
        df.groupby(
            ["country", "year", "month", "date", "days"]
        )
        .agg(
            reported_crossings=(
                "crossing_count",
                lambda values: values.sum(min_count=1),
            ),
            reporting_ports=(
                "port_geography_id", "nunique"
            ),
            valid_port_records=(
                "valid_observation", "sum"
            ),
            source_records=(
                "port_geography_id", "size"
            ),
        )
        .reset_index()
    )

    monthly["missing_port_records"] = (
        monthly["source_records"]
        - monthly["valid_port_records"]
    )

    annual = (
        df.groupby(["country", "year"])
        .agg(
            reported_crossings=(
                "crossing_count",
                lambda values: values.sum(min_count=1),
            ),
            reporting_ports=(
                "port_geography_id", "nunique"
            ),
            observed_months=("month", "nunique"),
            source_records=("port_geography_id", "size"),
            valid_port_records=("valid_observation", "sum"),
        )
        .reset_index()
    )

    annual["all_calendar_months_observed"] = (
        annual["observed_months"].eq(12)
    )

    annual["missing_port_records"] = (
        annual["source_records"]
        - annual["valid_port_records"]
    )

    return monthly, annual


def build_panel(
    df,
    baseline,
    start_year,
    end_year,
):

    selected = df.loc[
        df["year"].between(start_year, end_year)
    ].copy()

    valid = selected.loc[
        selected["valid_observation"]
    ].copy()

    expected_months = (
        end_year - start_year + 1
    ) * 12

    membership = (
        selected.groupby(PORT_KEYS)
        .agg(
            observed_months=("date", "nunique"),
            valid_months=("valid_observation", "sum"),
            reported_crossings=(
                "crossing_count",
                lambda values: values.sum(min_count=1),
            ),
            first_observation=("date", "min"),
            last_observation=("date", "max"),
        )
        .reset_index()
    )

    membership["baseline"] = baseline
    membership["baseline_start_year"] = start_year
    membership["baseline_end_year"] = end_year
    membership["expected_months"] = expected_months

    membership["included"] = (
        membership["valid_months"].eq(expected_months)
    )

    eligible = membership.loc[
        membership["included"],
        PORT_KEYS,
    ]

    panel = valid.merge(
        eligible,
        on=PORT_KEYS,
        how="inner",
        validate="many_to_one",
    )

    coverage = (
        membership.groupby("country")
        .agg(
            all_reported_crossings=(
                "reported_crossings",
                lambda values: values.sum(min_count=1),
            ),
            observed_ports=(
                "port_geography_id", "nunique"
            ),
            included_ports=("included", "sum"),
        )
        .reset_index()
    )

    totals = (
        panel.groupby("country")["crossing_count"]
        .sum()
        .rename("panel_crossings")
        .reset_index()
    )

    coverage = coverage.merge(
        totals,
        on="country",
        how="left",
        validate="one_to_one",
    )

    coverage["panel_crossings"] = (
        coverage["panel_crossings"].fillna(0)
    )

    coverage["coverage_pct"] = (
        coverage["panel_crossings"]
        / coverage["all_reported_crossings"].where(
            coverage["all_reported_crossings"].gt(0)
        )
        * 100
    )

    coverage["baseline"] = baseline
    coverage["baseline_start_year"] = start_year
    coverage["baseline_end_year"] = end_year

    return panel, membership, coverage


def build_seasonal_indices(
    panel,
    keys,
    baseline,
    start_year,
    end_year,
):

    monthly = (
        panel.groupby(
            keys + ["year", "month", "days"]
        )["crossing_count"]
        .sum()
        .reset_index()
    )

    annual = (
        monthly.groupby(keys + ["year"])
        .agg(
            annual_crossings=("crossing_count", "sum"),
            annual_days=("days", "sum"),
            observed_months=("month", "nunique"),
        )
        .reset_index()
    )

    if not annual["observed_months"].eq(12).all():
        raise RuntimeError(
            "Incomplete year in consistent reporting panel"
        )

    annual["annual_daily_average"] = (
        annual["annual_crossings"]
        / annual["annual_days"]
    )

    monthly = monthly.merge(
        annual,
        on=keys + ["year"],
        validate="many_to_one",
    )

    monthly["daily_crossings"] = (
        monthly["crossing_count"] / monthly["days"]
    )

    monthly["seasonal_index"] = (
        monthly["daily_crossings"]
        / monthly["annual_daily_average"].where(
            monthly["annual_daily_average"].gt(0)
        )
        * 100
    )

    profile = (
        monthly.groupby(keys + ["month"])
        ["seasonal_index"]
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

    for table in [monthly, profile]:

        table["baseline"] = baseline
        table["baseline_start_year"] = start_year
        table["baseline_end_year"] = end_year

    profile["expected_years"] = (
        end_year - start_year + 1
    )

    profile["year_coverage_pct"] = (
        profile["historical_years"]
        / profile["expected_years"]
        * 100
    )

    return monthly, profile


def build_ytd_comparisons(df):

    latest_year = int(df["year"].max())
    previous_year = latest_year - 1

    port_results = []
    country_results = []

    for country, group in df.groupby("country"):

        current = group.loc[
            group["year"].eq(latest_year)
        ]

        if current.empty:
            continue

        cutoff_month = int(current["month"].max())

        observations = group.loc[
            group["year"].isin(
                [previous_year, latest_year]
            )
            & group["month"].le(cutoff_month)
            & group["valid_observation"]
        ].copy()

        coverage = (
            observations.groupby(
                ["port_geography_id", "year"]
            )["month"]
            .nunique()
            .unstack("year")
            .reindex(
                columns=[previous_year, latest_year]
            )
        )

        matched_ports = coverage.index[
            coverage.eq(cutoff_month).all(axis=1)
            & coverage.notna().all(axis=1)
        ]

        matched = observations.loc[
            observations["port_geography_id"].isin(
                matched_ports
            )
        ]

        if matched.empty:
            continue

        ports = (
            matched.pivot_table(
                index=[
                    "country",
                    "port_geography_id",
                    "port",
                ],
                columns="year",
                values="crossing_count",
                aggfunc="sum",
            )
            .reset_index()
            .rename(columns={
                previous_year: "previous_crossings",
                latest_year: "current_crossings",
            })
        )

        ports.columns.name = None

        ports["previous_year"] = previous_year
        ports["current_year"] = latest_year
        ports["through_month"] = cutoff_month

        ports["change_crossings"] = (
            ports["current_crossings"]
            - ports["previous_crossings"]
        )

        ports["change_pct"] = (
            ports["change_crossings"]
            / ports["previous_crossings"].where(
                ports["previous_crossings"].gt(0)
            )
            * 100
        )

        port_results.append(ports)

        previous_total = float(
            ports["previous_crossings"].sum()
        )

        current_total = float(
            ports["current_crossings"].sum()
        )

        country_results.append({
            "country": country,
            "previous_year": previous_year,
            "current_year": latest_year,
            "through_month": cutoff_month,
            "matched_ports": len(ports),
            "previous_crossings": previous_total,
            "current_crossings": current_total,
            "change_crossings": (
                current_total - previous_total
            ),
            "change_pct": (
                (current_total / previous_total - 1)
                * 100
                if previous_total > 0
                else None
            ),
        })

    if not port_results:
        raise RuntimeError(
            "No matched year-to-date observations"
        )

    return (
        pd.concat(port_results, ignore_index=True),
        pd.DataFrame(country_results),
    )


def reconcile(df, monthly, annual):

    source_records = len(df)
    source_crossings = float(df["crossing_count"].sum())

    for name, table in [
        ("monthly activity", monthly),
        ("annual activity", annual),
    ]:

        if int(table["source_records"].sum()) != source_records:
            raise RuntimeError(
                f"Record reconciliation failed: {name}"
            )

        if float(
            table["reported_crossings"].sum()
        ) != source_crossings:

            raise RuntimeError(
                f"Crossing reconciliation failed: {name}"
            )

        print(
            f"PASS | {name:25s} "
            f"{source_crossings:,.0f} crossings"
        )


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

    validation = (
        ROOT / "results" / "validation"
        / args.catalog_id
        / "analytical_validation.json"
    )

    if not validation.is_file():
        raise RuntimeError(
            "Analytical validation report is missing"
        )

    print("===== CROSS-BORDER SEASONAL INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {args.catalog_id}")

    df = load_data(args.catalog_id)

    if args.baseline_end_year >= df["year"].max():
        raise RuntimeError(
            "Baseline must end before latest observation year"
        )

    print(f"Truck observations: {len(df):,}")
    print(f"Distinct ports: {df['port_geography_id'].nunique()}")
    print(f"First observation: {df['date'].min()}")
    print(f"Last observation: {df['date'].max()}")

    print("\n===== BUILD REPORTED BORDER ACTIVITY =====")

    monthly, annual = build_reported_activity(df)

    print(
        annual[
            [
                "country",
                "year",
                "reported_crossings",
                "reporting_ports",
                "observed_months",
            ]
        ].to_string(index=False)
    )

    memberships = []
    coverages = []
    country_indices = []
    country_profiles = []
    port_indices = []
    port_profiles = []

    print("\n===== BUILD CONSISTENT REPORTING PANELS =====")

    for baseline, start_year in [
        ("historical", HISTORICAL_START_YEAR),
        ("recent", args.recent_start_year),
    ]:

        panel, membership, coverage = build_panel(
            df,
            baseline,
            start_year,
            args.baseline_end_year,
        )

        memberships.append(membership)
        coverages.append(coverage)

        indices, profile = build_seasonal_indices(
            panel,
            ["country"],
            baseline,
            start_year,
            args.baseline_end_year,
        )

        country_indices.append(indices)
        country_profiles.append(profile)

        indices, profile = build_seasonal_indices(
            panel,
            PORT_KEYS,
            baseline,
            start_year,
            args.baseline_end_year,
        )

        port_indices.append(indices)
        port_profiles.append(profile)

    membership = pd.concat(
        memberships,
        ignore_index=True,
    )

    coverage = pd.concat(
        coverages,
        ignore_index=True,
    )

    country_indices = pd.concat(
        country_indices,
        ignore_index=True,
    )

    country_profiles = pd.concat(
        country_profiles,
        ignore_index=True,
    )

    port_indices = pd.concat(
        port_indices,
        ignore_index=True,
    )

    port_profiles = pd.concat(
        port_profiles,
        ignore_index=True,
    )

    print("\n===== PANEL COVERAGE =====")

    print(
        coverage[
            [
                "baseline",
                "country",
                "observed_ports",
                "included_ports",
                "all_reported_crossings",
                "panel_crossings",
                "coverage_pct",
            ]
        ].round(2).to_string(index=False)
    )

    print("\n===== COUNTRY SEASONAL PROFILES =====")

    print(
        country_profiles.pivot(
            index=["country", "month"],
            columns="baseline",
            values="median_index",
        ).round(2).to_string()
    )

    print("\n===== RECENT PORT SEASONAL PEAKS =====")

    recent = port_profiles.loc[
        port_profiles["baseline"].eq("recent")
        & port_profiles["median_index"].notna()
    ]

    peaks = recent.loc[
        recent.groupby("port_geography_id")
        ["median_index"].idxmax()
    ]

    print(
        peaks[
            [
                "country",
                "port",
                "month",
                "median_index",
                "historical_years",
            ]
        ]
        .sort_values(
            ["country", "median_index"],
            ascending=[True, False],
        )
        .groupby("country")
        .head(10)
        .round(2)
        .to_string(index=False)
    )

    print("\n===== MATCHED YEAR-TO-DATE COMPARISONS =====")

    port_ytd, country_ytd = build_ytd_comparisons(df)

    print(
        country_ytd.round(2).to_string(index=False)
    )

    print("\n===== SOURCE RECONCILIATION =====")

    reconcile(df, monthly, annual)

    output = (
        ROOT / "results" / "assessments"
        / args.catalog_id
        / "cross_border"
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
        "monthly_port_crossings": df,
        "monthly_border_crossings": monthly,
        "annual_border_crossings": annual,
        "port_panel_membership": membership,
        "border_panel_coverage": coverage,
        "country_seasonal_indices": country_indices,
        "country_seasonal_profiles": country_profiles,
        "port_seasonal_indices": port_indices,
        "port_seasonal_profiles": port_profiles,
        "port_ytd_comparison": port_ytd,
        "country_ytd_comparison": country_ytd,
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
        "historical_start_year": HISTORICAL_START_YEAR,
        "recent_start_year": args.recent_start_year,
        "baseline_end_year": args.baseline_end_year,
        "measurement_unit": "inbound_truck_crossings",
        "products": product_manifest,
        "limitations": [
            "Inbound crossings only",
            "Crossing counts do not represent unique trucks",
            "Crossing counts do not establish freight weight",
            "Loaded and empty trucks are not distinguished",
            "Missing port observations are not zero crossings",
            "Seasonal indices use average daily crossings",
            "Seasonal panels require uninterrupted reporting",
            "Historical and recent panels may differ",
            "Panel changes can affect profile comparisons",
            "Zero-activity years have no normalized seasonal index",
            "Current year comparisons use matched ports and months",
        ],
    }

    temporary = output / "manifest.json.part"

    temporary.write_text(
        json.dumps(manifest, indent=2) + "\n",
        encoding="utf-8",
    )

    temporary.replace(output / "manifest.json")

    print(f"\nOutput: {output}")
    print("\n===== CROSS-BORDER ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
