import argparse
from pathlib import Path

import numpy as np
import pandas as pd

from assess_agricultural_evidence import (
    checksum,
    read_product,
    write_products,
)


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.0"

BASELINE_START = 2023
BASELINE_END = 2025

MINIMUM_RATE_RECORDS = 2
MINIMUM_USABLE_WEEKS = 2
MINIMUM_MATCHED_CORRIDORS = 20
MINIMUM_ASSOCIATION_MONTHS = 12

THROUGH_YEAR = 2026
THROUGH_MONTH = 11

PERIOD_KEYS = ["year", "month"]

CORRIDOR_KEYS = [
    "origin_geography_id",
    "destination_geography_id",
    "commodity_id",
    "transportation_mode",
    "distance_miles",
]

ORIGIN_KEYS = [
    "origin_geography_id",
    "commodity_id",
    "transportation_mode",
]

INPUTS = {
    "rates": (
        "agricultural_rates/v1.0.0/"
        "monthly_corridor_rates.parquet"
    ),
    "availability": (
        "agricultural_rates/v1.0.0/"
        "monthly_origin_availability.parquet"
    ),
    "volume": (
        "agricultural_volume/recent-2023-2025-v1.0.0/"
        "monthly_regional_volume.parquet"
    ),
    "indicators": (
        "market_indicators/reference-2023-v1.0.0/"
        "market_indicator_observations.parquet"
    ),
    "border": (
        "cross_border/recent-2023-2025-v1.0.0/"
        "monthly_port_crossings.parquet"
    ),
}

SERIES_NAMES = {
    "EMD_EPD2D_PTE_NUS_DPG":
        "national_diesel",

    "PCU484110484110":
        "local_trucking_ppi",

    "PCU484121484121":
        "truckload_ppi",

    "PCU484122484122":
        "less_than_truckload_ppi",

    "PCU4842204842206":
        "specialized_local_ppi",

    "PCU484230484230":
        "specialized_long_distance_ppi",

    "heavy_truck_sales":
        "heavy_truck_sales",

    "system_use_freight_rail":
        "rail_carloads",

    "system_use_freight_rail_1":
        "rail_intermodal",

    "transportation_services_index_freight":
        "freight_tsi",

    "truck_tonnage_index":
        "truck_tonnage",

    "transportation_economic_3":
        "trucking_employment",
}


# ============================================================
# SOURCE LOADING AND VALIDATION
# ============================================================


def load_inputs(catalog_id):

    base = (
        ROOT
        / "results"
        / "assessments"
        / catalog_id
    )

    inputs = {}
    dependencies = []

    for name, relative in INPUTS.items():

        path = base / relative

        manifest = path.parent / "manifest.json"

        if not path.is_file():
            raise RuntimeError(
                f"Missing analytical product: {path}"
            )

        if not manifest.is_file():
            raise RuntimeError(
                f"Missing source manifest: {manifest}"
            )

        table = read_product(path)

        inputs[name] = table

        dependencies.append({
            "name": name,
            "path": str(path.relative_to(ROOT)),
            "sha256": checksum(path),
            "records": len(table),
            "manifest": str(manifest.relative_to(ROOT)),
            "manifest_sha256": checksum(manifest),
        })

        print(f"{name:<20} {len(table):>10,}")

    return inputs, dependencies


def require_fields(table, fields, name):

    missing = set(fields).difference(table.columns)

    if missing:
        raise RuntimeError(
            f"{name}: missing fields {sorted(missing)}"
        )


def validate_unique(table, keys, name):

    if table[keys].isna().any().any():
        raise RuntimeError(
            f"{name}: missing business key."
        )

    duplicates = table.duplicated(keys)

    if duplicates.any():
        raise RuntimeError(
            f"{name}: duplicate keys "
            f"{int(duplicates.sum()):,}"
        )


def prepare_periods(table):

    table = table.copy()

    for field in PERIOD_KEYS:

        table[field] = pd.to_numeric(
            table[field],
            errors="raise",
        )

        if (
            table[field].isna().any()
            or table[field].mod(1).ne(0).any()
        ):
            raise RuntimeError(
                f"Invalid period field: {field}"
            )

        table[field] = table[field].astype("int32")

    if not table["month"].between(1, 12).all():
        raise RuntimeError("Invalid calendar month.")

    table["period"] = (
        table["year"] * 12
        + table["month"]
        - 1
    )

    maximum = (
        THROUGH_YEAR * 12
        + THROUGH_MONTH
        - 1
    )

    return table.loc[
        table["year"].ge(BASELINE_START)
        & table["period"].le(maximum)
    ].copy()


def period_label(period):

    return (
        f"{int(period) // 12:04d}-"
        f"{int(period) % 12 + 1:02d}"
    )


def pct_change(current, previous):

    return (
        current
        / previous.where(previous > 0)
        - 1
    ) * 100.0


def match_previous_year(table, keys, fields):

    validate_unique(
        table,
        keys + ["period"],
        "Previous-year comparison input",
    )

    previous = table[
        keys + ["period"] + fields
    ].copy()

    previous["period"] += 12

    previous = previous.rename(
        columns={
            field: f"{field}_previous"
            for field in fields
        }
    )

    matched = table.merge(
        previous,
        on=keys + ["period"],
        how="inner",
        validate="one_to_one",
    )

    matched["previous_year"] = matched["year"] - 1

    return matched


# ============================================================
# AGRICULTURAL PRICING
# ============================================================


def prepare_rates(table):

    require_fields(
        table,
        CORRIDOR_KEYS
        + PERIOD_KEYS
        + [
            "origin",
            "median_rpm",
            "valid_rpm_records",
            "observed_weeks",
        ],
        "Agricultural rates",
    )

    table = prepare_periods(table)

    return table.loc[
        table["median_rpm"].gt(0)
        & table["distance_miles"].gt(0)
        & np.isfinite(table["median_rpm"])
        & np.isfinite(table["distance_miles"])
    ].copy()


def match_rates(table, minimum_records):

    eligible = table.loc[
        table["valid_rpm_records"].ge(minimum_records)
        & table["observed_weeks"].ge(minimum_records)
    ].copy()

    matched = match_previous_year(
        eligible,
        CORRIDOR_KEYS,
        [
            "median_rpm",
            "valid_rpm_records",
            "observed_weeks",
        ],
    )

    matched["rate_change_pct"] = pct_change(
        matched["median_rpm"],
        matched["median_rpm_previous"],
    )

    matched["positive_rate_change"] = (
        matched["rate_change_pct"] > 0
    )

    matched["minimum_rate_records"] = minimum_records

    return matched


def build_origin_rate_changes(matched):

    origins = (
        matched
        .groupby(
            PERIOD_KEYS
            + ["period"]
            + ORIGIN_KEYS
            + ["origin"],
            dropna=False,
        )
        .agg(
            matched_corridors=("rate_change_pct", "size"),
            median_rate_change_pct=(
                "rate_change_pct", "median"
            ),
            positive_corridors=(
                "positive_rate_change", "sum"
            ),
        )
        .reset_index()
    )

    return origins


def summarize_rates(matched):

    monthly = (
        matched.groupby("period")
        .agg(
            matched_corridors=("rate_change_pct", "size"),
            matched_origins=(
                "origin_geography_id", "nunique"
            ),
            median_rate_change_pct=(
                "rate_change_pct", "median"
            ),
            lower_quartile_pct=(
                "rate_change_pct",
                lambda x: x.quantile(0.25),
            ),
            upper_quartile_pct=(
                "rate_change_pct",
                lambda x: x.quantile(0.75),
            ),
            positive_rate_share_pct=(
                "positive_rate_change", "mean"
            ),
        )
        .reset_index()
    )

    monthly["positive_rate_share_pct"] *= 100

    # Equal-origin weighting rather than equal-corridor
    # weighting. Commodity groups are combined here.

    origins = (
        matched.groupby([
            "period",
            "origin_geography_id",
        ])
        .agg(
            origin_corridors=("rate_change_pct", "size"),
            origin_median_pct=(
                "rate_change_pct", "median"
            ),
        )
        .reset_index()
    )

    concentration = (
        origins.groupby("period")
        .agg(
            equal_origin_median_pct=(
                "origin_median_pct", "median"
            ),
            largest_origin_corridors=(
                "origin_corridors", "max"
            ),
        )
        .reset_index()
    )

    monthly = monthly.merge(
        concentration,
        on="period",
        validate="one_to_one",
    )

    monthly["largest_origin_share_pct"] = (
        monthly["largest_origin_corridors"]
        / monthly["matched_corridors"]
        * 100.0
    )

    monthly["weighting_difference_pp"] = (
        monthly["equal_origin_median_pct"]
        - monthly["median_rate_change_pct"]
    )

    monthly["rate_sample_qualified"] = (
        monthly["matched_corridors"].ge(
            MINIMUM_MATCHED_CORRIDORS
        )
    )

    monthly["single_origin_sample"] = (
        monthly["matched_origins"].eq(1)
    )

    return monthly


def build_threshold_sensitivity(rates):

    results = []

    for minimum in [1, 2, 3]:

        matched = match_rates(rates, minimum)

        summary = summarize_rates(matched)

        summary["minimum_rate_records"] = minimum

        results.append(summary)

    return pd.concat(
        results,
        ignore_index=True,
    )


# ============================================================
# THREE-YEAR CORRIDOR COHORT
# ============================================================


def build_common_cohort(rates):

    eligible = rates.loc[
        rates["year"].between(
            BASELINE_END - 1,
            THROUGH_YEAR,
        )
        & rates["month"].le(THROUGH_MONTH)
        & rates["valid_rpm_records"].ge(
            MINIMUM_RATE_RECORDS
        )
        & rates["observed_weeks"].ge(
            MINIMUM_RATE_RECORDS
        )
    ].copy()

    validate_unique(
        eligible,
        CORRIDOR_KEYS + PERIOD_KEYS,
        "Three-year corridor observations",
    )

    years = [
        THROUGH_YEAR - 2,
        THROUGH_YEAR - 1,
        THROUGH_YEAR,
    ]

    cohort = eligible.pivot(
        index=CORRIDOR_KEYS + ["month"],
        columns="year",
        values="median_rpm",
    )

    cohort = cohort.reindex(columns=years)

    cohort = cohort.dropna().reset_index()

    cohort = cohort.rename(
        columns={
            year: f"median_rpm_{year}"
            for year in years
        }
    )

    cohort.columns.name = None

    first = f"median_rpm_{years[0]}"
    middle = f"median_rpm_{years[1]}"
    latest = f"median_rpm_{years[2]}"

    cohort["previous_change_pct"] = pct_change(
        cohort[middle],
        cohort[first],
    )

    cohort["current_change_pct"] = pct_change(
        cohort[latest],
        cohort[middle],
    )

    cohort["acceleration_pp"] = (
        cohort["current_change_pct"]
        - cohort["previous_change_pct"]
    )

    cohort["accelerating"] = (
        cohort["acceleration_pp"] > 0
    )

    cohort["first_year"] = years[0]
    cohort["previous_year"] = years[1]
    cohort["current_year"] = years[2]

    summary = (
        cohort.groupby("month")
        .agg(
            common_corridors=("current_change_pct", "size"),
            represented_origins=(
                "origin_geography_id", "nunique"
            ),
            median_previous_change_pct=(
                "previous_change_pct", "median"
            ),
            median_current_change_pct=(
                "current_change_pct", "median"
            ),
            accelerating_pct=("accelerating", "mean"),
        )
        .reset_index()
    )

    summary["accelerating_pct"] *= 100

    # Preserve months without a qualifying common cohort.

    calendar = pd.DataFrame({
        "month": range(1, THROUGH_MONTH + 1)
    })

    summary = calendar.merge(
        summary,
        on="month",
        how="left",
        validate="one_to_one",
    )

    for field in [
        "common_corridors",
        "represented_origins",
    ]:

        summary[field] = (
            summary[field].fillna(0).astype("int64")
        )

    summary["cohort_available"] = (
        summary["common_corridors"] > 0
    )

    summary["first_year"] = years[0]
    summary["previous_year"] = years[1]
    summary["current_year"] = years[2]

    return cohort, summary


# ============================================================
# AGRICULTURAL AVAILABILITY
# ============================================================


def build_availability(table):

    table = prepare_periods(table)

    usable = table.loc[
        table["usable_weeks"].ge(
            MINIMUM_USABLE_WEEKS
        )
        & table["tight_capacity_pct"].between(0, 100)
    ].copy()

    matched = match_previous_year(
        usable,
        ORIGIN_KEYS,
        [
            "tight_capacity_pct",
            "usable_weeks",
        ],
    )

    matched["capacity_change_pp"] = (
        matched["tight_capacity_pct"]
        - matched["tight_capacity_pct_previous"]
    )

    matched["tighter_capacity"] = (
        matched["capacity_change_pp"] > 0
    )

    monthly = (
        matched.groupby("period")
        .agg(
            matched_availability_groups=(
                "capacity_change_pp", "size"
            ),
            matched_availability_origins=(
                "origin_geography_id", "nunique"
            ),
            median_capacity_change_pp=(
                "capacity_change_pp", "median"
            ),
            mean_capacity_change_pp=(
                "capacity_change_pp", "mean"
            ),
            tighter_group_pct=(
                "tighter_capacity", "mean"
            ),
        )
        .reset_index()
    )

    monthly["tighter_group_pct"] *= 100

    return matched, monthly


# ============================================================
# DIRECT PRICE-CAPACITY EVIDENCE
# ============================================================


def build_direct_evidence(origin_rates, availability):

    fields = (
        ORIGIN_KEYS
        + ["period"]
        + [
            "tight_capacity_pct",
            "tight_capacity_pct_previous",
            "usable_weeks",
            "usable_weeks_previous",
            "capacity_change_pp",
        ]
    )

    matched = origin_rates.merge(
        availability[fields],
        on=ORIGIN_KEYS + ["period"],
        how="inner",
        validate="one_to_one",
    )

    matched["pricing_pressure"] = (
        matched["median_rate_change_pct"] > 0
    )

    matched["capacity_pressure"] = (
        matched["capacity_change_pp"] > 0
    )

    matched["corroborating_pressure"] = (
        matched["pricing_pressure"]
        & matched["capacity_pressure"]
    )

    matched["pricing_only"] = (
        matched["pricing_pressure"]
        & ~matched["capacity_pressure"]
    )

    matched["capacity_only"] = (
        matched["capacity_pressure"]
        & ~matched["pricing_pressure"]
    )

    matched["no_positive_pressure"] = (
        ~matched["pricing_pressure"]
        & ~matched["capacity_pressure"]
    )

    matched["evidence_status"] = np.select(
        [
            matched["corroborating_pressure"],
            matched["pricing_only"],
            matched["capacity_only"],
        ],
        [
            "pricing_and_capacity_pressure",
            "pricing_pressure_only",
            "capacity_pressure_only",
        ],
        default="no_positive_pressure_detected",
    )

    monthly = (
        matched.groupby("period")
        .agg(
            direct_matched_groups=(
                "median_rate_change_pct", "size"
            ),
            direct_matched_origins=(
                "origin_geography_id", "nunique"
            ),
            direct_median_rate_change_pct=(
                "median_rate_change_pct", "median"
            ),
            direct_median_capacity_change_pp=(
                "capacity_change_pp", "median"
            ),
            corroborating_groups=(
                "corroborating_pressure", "sum"
            ),
            pricing_only_groups=(
                "pricing_only", "sum"
            ),
            capacity_only_groups=(
                "capacity_only", "sum"
            ),
            no_positive_pressure_groups=(
                "no_positive_pressure", "sum"
            ),
        )
        .reset_index()
    )

    monthly["corroborating_group_pct"] = (
        monthly["corroborating_groups"]
        / monthly["direct_matched_groups"]
        * 100.0
    )

    return matched, monthly


# ============================================================
# AGRICULTURAL DEMAND
# ============================================================


def build_demand(table):

    table = prepare_periods(table)

    regional = table.loc[
        table["scope"].eq("region")
        & table["valid_records"].gt(0)
        & table["reported_short_tons"].notna()
    ].copy()

    matched = match_previous_year(
        regional,
        ["region_id"],
        [
            "reported_short_tons",
            "valid_records",
            "reporting_days",
        ],
    )

    monthly = (
        matched.groupby("period")
        .agg(
            matched_regions=("region_id", "nunique"),
            agricultural_reported_tons=(
                "reported_short_tons", "sum"
            ),
            agricultural_previous_tons=(
                "reported_short_tons_previous", "sum"
            ),
        )
        .reset_index()
    )

    monthly["agricultural_volume_change_pct"] = (
        pct_change(
            monthly["agricultural_reported_tons"],
            monthly["agricultural_previous_tons"],
        )
    )

    return matched, monthly


# ============================================================
# NATIONAL MARKET INDICATORS
# ============================================================


def build_market_indicators(table):

    table = prepare_periods(table)

    selected = table.loc[
        table["source_series_id"].isin(SERIES_NAMES)
        & table["frequency"].eq("monthly")
        & table["valid_observation"].eq(True)
        & table["measurement"].gt(0)
        & np.isfinite(table["measurement"])
    ].copy()

    selected["series"] = (
        selected["source_series_id"].map(SERIES_NAMES)
    )

    matched = match_previous_year(
        selected,
        ["series"],
        ["measurement", "source_release_id", "unit"],
    )

    if not matched["unit"].eq(
        matched["unit_previous"]
    ).all():
        raise RuntimeError(
            "Market indicator units changed."
        )

    matched["change_pct"] = pct_change(
        matched["measurement"],
        matched["measurement_previous"],
    )

    monthly = (
        matched.pivot(
            index="period",
            columns="series",
            values="change_pct",
        )
        .reset_index()
    )

    monthly.columns.name = None

    return matched, monthly


# ============================================================
# BORDER ACTIVITY
# ============================================================


def build_border_activity(table):

    table = prepare_periods(table)

    ports = table.loc[
        table["valid_observation"].eq(True)
        & table["daily_crossings"].ge(0)
        & table["country"].isin(["CA", "MX"])
    ].copy()

    matched = match_previous_year(
        ports,
        ["country", "port_geography_id"],
        ["daily_crossings"],
    )

    country = (
        matched.groupby([
            "period",
            "country",
        ])
        .agg(
            matched_ports=("port_geography_id", "nunique"),
            current_daily_crossings=(
                "daily_crossings", "sum"
            ),
            previous_daily_crossings=(
                "daily_crossings_previous", "sum"
            ),
        )
        .reset_index()
    )

    country["change_pct"] = pct_change(
        country["current_daily_crossings"],
        country["previous_daily_crossings"],
    )

    monthly = (
        country.pivot(
            index="period",
            columns="country",
            values="change_pct",
        )
        .rename(
            columns={
                "CA": "canada_crossings",
                "MX": "mexico_crossings",
            }
        )
        .reset_index()
    )

    monthly.columns.name = None

    return country, monthly


# ============================================================
# INTEGRATED MARKET PANEL
# ============================================================


def build_panel(tables):

    first_period = (BASELINE_START + 1) * 12

    last_period = (
        THROUGH_YEAR * 12
        + THROUGH_MONTH
        - 1
    )

    panel = pd.DataFrame({
        "period": range(first_period, last_period + 1)
    })

    for table in tables:

        validate_unique(
            table,
            ["period"],
            "Monthly panel dependency",
        )

        panel = panel.merge(
            table,
            on="period",
            how="left",
            validate="one_to_one",
        )

    panel["year"] = panel["period"] // 12

    panel["month"] = (
        panel["period"] % 12 + 1
    )

    panel["month_label"] = (
        panel["period"].map(period_label)
    )

    panel["assessment_period"] = np.where(
        panel["year"].le(BASELINE_END),
        "recent_baseline",
        "current_monitoring",
    )

    panel["rate_sample_qualified"] = (
        panel["matched_corridors"]
        .ge(MINIMUM_MATCHED_CORRIDORS)
        .fillna(False)
    )

    return panel


# ============================================================
# MARKET ASSOCIATIONS
# ============================================================


def calculate_association(
    panel,
    target,
    feature,
    lag,
):

    response = panel[
        ["period", target, "matched_corridors"]
    ].copy()

    predictor = panel[
        ["period", feature]
    ].copy()

    predictor["period"] += lag

    paired = response.merge(
        predictor,
        on="period",
        how="inner",
        validate="one_to_one",
    ).dropna()

    paired = paired.loc[
        paired["matched_corridors"].ge(
            MINIMUM_MATCHED_CORRIDORS
        )
    ]

    count = len(paired)

    qualified = (
        count >= MINIMUM_ASSOCIATION_MONTHS
        and paired[target].nunique() >= 2
        and paired[feature].nunique() >= 2
    )

    pearson = None
    spearman = None

    if qualified:

        pearson = float(
            paired[target].corr(paired[feature])
        )

        spearman = float(
            paired[target].rank().corr(
                paired[feature].rank()
            )
        )

    return {
        "target": target,
        "indicator": feature,
        "lag_months": lag,
        "matched_months": count,
        "qualified": qualified,
        "pearson": pearson,
        "spearman": spearman,
        "baseline_start_year": BASELINE_START,
        "baseline_end_year": BASELINE_END,
        "first_response_period": (
            int(paired["period"].min())
            if count else None
        ),
        "last_response_period": (
            int(paired["period"].max())
            if count else None
        ),
    }


def build_associations(panel):

    baseline = panel.loc[
        panel["year"].between(
            BASELINE_START + 1,
            BASELINE_END,
        )
    ].copy()

    features = list(SERIES_NAMES.values()) + [
        "agricultural_volume_change_pct",
        "mean_capacity_change_pp",
        "canada_crossings",
        "mexico_crossings",
    ]

    results = []

    for target in [
        "median_rate_change_pct",
        "equal_origin_median_pct",
    ]:

        for feature in features:

            if feature not in baseline.columns:
                continue

            lags = (
                [0, 1, 2, 3]
                if feature == "national_diesel"
                else [0]
            )

            for lag in lags:

                results.append(
                    calculate_association(
                        baseline,
                        target,
                        feature,
                        lag,
                    )
                )

    return pd.DataFrame(results)


# ============================================================
# RECONCILIATION
# ============================================================


def validate_products(
    matched_rates,
    monthly_rates,
    origin_rates,
    threshold_sensitivity,
    direct,
    direct_monthly,
    cohort,
    cohort_summary,
    panel,
    associations,
):

    validate_unique(
        matched_rates,
        CORRIDOR_KEYS + ["period"],
        "Matched corridor rates",
    )

    validate_unique(
        origin_rates,
        ORIGIN_KEYS + ["period"],
        "Matched origin rates",
    )

    if monthly_rates["matched_corridors"].sum() != len(
        matched_rates
    ):
        raise RuntimeError(
            "Monthly rate reconciliation failed."
        )

    if origin_rates["matched_corridors"].sum() != len(
        matched_rates
    ):
        raise RuntimeError(
            "Origin rate reconciliation failed."
        )

    threshold_two = threshold_sensitivity.loc[
        threshold_sensitivity[
            "minimum_rate_records"
        ].eq(MINIMUM_RATE_RECORDS)
    ]

    if threshold_two["matched_corridors"].sum() != len(
        matched_rates
    ):
        raise RuntimeError(
            "Rate threshold reconciliation failed."
        )

    print("PASS | Matched corridor rate reconciliation")
    print("PASS | Origin rate reconciliation")
    print("PASS | Reporting threshold reconciliation")

    validate_unique(
        direct,
        ORIGIN_KEYS + ["period"],
        "Direct market evidence",
    )

    if not direct["capacity_change_pp"].between(
        -100,
        100,
    ).all():
        raise RuntimeError(
            "Invalid capacity pressure change."
        )

    classified = direct[
        [
            "corroborating_pressure",
            "pricing_only",
            "capacity_only",
            "no_positive_pressure",
        ]
    ].sum(axis=1)

    if not classified.eq(1).all():
        raise RuntimeError(
            "Evidence classification failed."
        )

    if direct_monthly["direct_matched_groups"].sum() != len(
        direct
    ):
        raise RuntimeError(
            "Direct evidence reconciliation failed."
        )

    print("PASS | Direct price-capacity reconciliation")
    print("PASS | Evidence classification")

    if cohort_summary["common_corridors"].sum() != len(
        cohort
    ):
        raise RuntimeError(
            "Common cohort reconciliation failed."
        )

    print("PASS | Common corridor cohort reconciliation")

    validate_unique(
        panel,
        ["period"],
        "Integrated monthly market panel",
    )

    qualified = associations.loc[
        associations["qualified"]
    ]

    for field in ["pearson", "spearman"]:

        if not qualified[field].between(
            -1.00000001,
            1.00000001,
        ).all():
            raise RuntimeError(
                f"Invalid correlation: {field}"
            )

    print("PASS | Monthly panel uniqueness")
    print("PASS | Association coefficient bounds")


# ============================================================
# REPORTING
# ============================================================


def print_summary(panel, cohort_summary, associations):

    fields = [
        "month_label",
        "matched_corridors",
        "matched_origins",
        "median_rate_change_pct",
        "equal_origin_median_pct",
        "national_diesel",
        "truckload_ppi",
        "agricultural_volume_change_pct",
        "direct_matched_groups",
        "corroborating_groups",
    ]

    print("\n===== MONTHLY MARKET PRESSURE =====")

    print(
        panel[fields]
        .round(2)
        .to_string(index=False)
    )

    print("\n===== COMMON CORRIDOR COHORT =====")

    print(
        cohort_summary.round(2)
        .to_string(index=False)
    )

    print("\n===== BASELINE ASSOCIATIONS =====")

    print(
        associations.loc[
            associations["qualified"]
            & associations["target"].eq(
                "median_rate_change_pct"
            )
            & associations["lag_months"].eq(0)
        ][
            [
                "indicator",
                "matched_months",
                "pearson",
                "spearman",
            ]
        ]
        .sort_values(
            "spearman",
            key=lambda x: x.abs(),
            ascending=False,
        )
        .round(3)
        .to_string(index=False)
    )

    print("\n===== LAGGED DIESEL ASSOCIATIONS =====")

    print(
        associations.loc[
            associations["indicator"].eq(
                "national_diesel"
            )
        ][
            [
                "target",
                "lag_months",
                "matched_months",
                "pearson",
                "spearman",
            ]
        ]
        .round(3)
        .to_string(index=False)
    )

    print("\n===== DIRECT EVIDENCE BY ASSESSMENT PERIOD =====")

    print(
        panel.groupby("assessment_period")
        .agg(
            matched_groups=(
                "direct_matched_groups", "sum"
            ),
            corroborating_groups=(
                "corroborating_groups", "sum"
            ),
        )
        .to_string()
    )


# ============================================================
# ENTRY POINT
# ============================================================


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Assess operating cost, pricing, demand "
            "and transportation availability relationships."
        )
    )

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    args = parser.parse_args()

    print("===== FREIGHT MARKET PRESSURE INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {args.catalog_id}")
    print(f"Baseline: {BASELINE_START}-{BASELINE_END}")
    print(
        f"Monitoring through: "
        f"{THROUGH_YEAR}-{THROUGH_MONTH:02d}"
    )

    print("\n===== LOAD ANALYTICAL INPUTS =====")

    inputs, dependencies = load_inputs(args.catalog_id)

    print("\n===== BUILD MATCHED RATE OBSERVATIONS =====")

    rates = prepare_rates(inputs["rates"])

    matched_rates = match_rates(
        rates,
        MINIMUM_RATE_RECORDS,
    )

    monthly_rates = summarize_rates(matched_rates)

    origin_rates = build_origin_rate_changes(
        matched_rates
    )

    print(f"Matched corridor observations: {len(matched_rates):,}")

    print("\n===== BUILD REPORTING SENSITIVITY =====")

    threshold_sensitivity = build_threshold_sensitivity(
        rates
    )

    print("\n===== BUILD COMMON CORRIDOR COHORT =====")

    cohort, cohort_summary = build_common_cohort(
        rates
    )

    print(f"Common corridor-month groups: {len(cohort):,}")

    print("\n===== BUILD AVAILABILITY COMPARISONS =====")

    availability, monthly_availability = (
        build_availability(inputs["availability"])
    )

    print("\n===== BUILD DIRECT MARKET EVIDENCE =====")

    direct, direct_monthly = build_direct_evidence(
        origin_rates,
        availability,
    )

    print(f"Directly matched evidence: {len(direct):,}")

    print("\n===== BUILD AGRICULTURAL DEMAND =====")

    demand, monthly_demand = build_demand(
        inputs["volume"]
    )

    print("\n===== BUILD MARKET INDICATOR COMPARISONS =====")

    market, monthly_market = build_market_indicators(
        inputs["indicators"]
    )

    print("\n===== BUILD BORDER ACTIVITY COMPARISONS =====")

    border, monthly_border = build_border_activity(
        inputs["border"]
    )

    print("\n===== BUILD INTEGRATED MONTHLY PANEL =====")

    panel = build_panel([
        monthly_rates,
        monthly_availability,
        direct_monthly,
        monthly_demand,
        monthly_market,
        monthly_border,
    ])

    print("\n===== BUILD MARKET ASSOCIATIONS =====")

    associations = build_associations(panel)

    print("\n===== PRODUCT RECONCILIATION =====")

    validate_products(
        matched_rates,
        monthly_rates,
        origin_rates,
        threshold_sensitivity,
        direct,
        direct_monthly,
        cohort,
        cohort_summary,
        panel,
        associations,
    )

    print_summary(
        panel,
        cohort_summary,
        associations,
    )

    products = {
        "matched_corridor_price_changes": matched_rates,
        "matched_origin_price_changes": origin_rates,
        "monthly_rate_pressure": monthly_rates,
        "rate_reporting_sensitivity": threshold_sensitivity,
        "common_corridor_cohort": cohort,
        "common_corridor_summary": cohort_summary,
        "matched_availability_pressure": availability,
        "direct_price_capacity_evidence": direct,
        "monthly_price_capacity_evidence": direct_monthly,
        "matched_agricultural_demand": demand,
        "matched_market_indicators": market,
        "matched_border_activity": border,
        "monthly_market_pressure": panel,
        "market_indicator_associations": associations,
    }

    output = (
        ROOT
        / "results"
        / "assessments"
        / args.catalog_id
        / "market_pressure"
        / (
            f"recent-{BASELINE_START}-{BASELINE_END}"
            f"-through-{THROUGH_YEAR}-{THROUGH_MONTH:02d}"
            f"-v{METHODOLOGY_VERSION}"
        )
    )

    manifest = {
        "assessment": "market_pressure",
        "methodology_version": METHODOLOGY_VERSION,
        "catalog_id": args.catalog_id,
        "dependencies": dependencies,
        "parameters": {
            "baseline_start_year": BASELINE_START,
            "baseline_end_year": BASELINE_END,
            "through_year": THROUGH_YEAR,
            "through_month": THROUGH_MONTH,
            "minimum_rate_records": MINIMUM_RATE_RECORDS,
            "minimum_usable_weeks": MINIMUM_USABLE_WEEKS,
            "minimum_matched_corridors": (
                MINIMUM_MATCHED_CORRIDORS
            ),
            "minimum_association_months": (
                MINIMUM_ASSOCIATION_MONTHS
            ),
            "rate_sensitivity_thresholds": [1, 2, 3],
            "diesel_lag_months": [0, 1, 2, 3],
        },
        "methodology": {
            "price_comparison": (
                "Same corridor, commodity, transportation "
                "mode, distance and calendar month "
                "compared to previous year"
            ),
            "capacity_comparison": (
                "Same origin, commodity, mode and "
                "calendar month compared to previous year"
            ),
            "direct_evidence": (
                "Positive price and capacity changes "
                "at compatible origin measurement grain"
            ),
            "demand_comparison": (
                "Common observed agricultural regions"
            ),
            "border_comparison": (
                "Common reporting ports using average "
                "daily inbound truck crossings"
            ),
            "association_scope": (
                "Baseline year-over-year monthly changes "
                "using Pearson and Spearman correlations"
            ),
            "geographic_weighting": (
                "Equal-corridor median and median of "
                "origin-specific medians"
            ),
            "lag_interpretation": (
                "Positive lag places indicator observations "
                "before freight rate observations"
            ),
        },
        "limitations": [
            "Matched observations are not representative "
            "of all nationwide freight movements.",

            "Reporting coverage and geographic composition "
            "change over time.",

            "Minimum sample thresholds are analytical "
            "eligibility rules, not statistical guarantees.",

            "Observed weeks do not necessarily establish "
            "distinct weeks with valid rate measurements.",

            "Small origin groups remain descriptive evidence.",

            "Agricultural reported volume is not complete "
            "national agricultural demand.",

            "Inbound border crossings are not freight weight "
            "or available transportation capacity.",

            "Heavy truck sales and employment are indirect "
            "capacity context rather than available equipment.",

            "Price indices are not observed corridor rates.",

            "National diesel prices do not establish actual "
            "carrier fuel purchase costs.",

            "Correlations do not establish causal effects.",

            "Overlapping year-over-year observations may "
            "introduce temporal dependence.",

            "No statistical significance or causal "
            "interpretation is assigned to associations.",

            "December 2026 is excluded because reporting "
            "is incomplete.",

            "Driver regulations and licensing effects are "
            "not isolated by this assessment.",
        ],
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    write_products(
        products,
        output,
        manifest,
    )

    print(f"\nOutput: {output}")

    print("\n===== MARKET PRESSURE ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
