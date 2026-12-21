import argparse
import json

from dataclasses import replace
from pathlib import Path

import numpy as np
import pandas as pd

from intelligence_recipe import DEFAULT_RECIPE

from assess_agricultural_evidence import (
    checksum,
    read_product,
    write_products,
)


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = DEFAULT_RECIPE.methodology(
    "market_pressure"
)


MINIMUM_RATE_RECORDS = 2
MINIMUM_USABLE_WEEKS = 2
MINIMUM_MATCHED_CORRIDORS = 20
MINIMUM_ASSOCIATION_MONTHS = 12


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

def input_paths(recipe):

    rates = recipe.assessment_version(
        "agricultural_rates"
    )

    volume = recipe.assessment_version(
        "agricultural_volume"
    )

    indicators = recipe.assessment_version(
        "market_indicators"
    )

    border = recipe.assessment_version(
        "cross_border"
    )

    return {
        "rates": (
            f"agricultural_rates/{rates}/"
            "monthly_corridor_rates.parquet"
        ),
        "availability": (
            f"agricultural_rates/{rates}/"
            "monthly_origin_availability.parquet"
        ),
        "volume": (
            f"agricultural_volume/{volume}/"
            "monthly_regional_volume.parquet"
        ),
        "indicators": (
            f"market_indicators/{indicators}/"
            "market_indicator_observations.parquet"
        ),
        "border": (
            f"cross_border/{border}/"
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


def load_inputs(catalog_id, *, recipe=DEFAULT_RECIPE):

    base = (
        ROOT
        / "results"
        / "assessments"
        / catalog_id
    )

    inputs = {}
    dependencies = []

    for name, relative in input_paths(recipe).items():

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


def prepare_periods(table, *, recipe=DEFAULT_RECIPE):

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
        recipe.market_through_year * 12
        + recipe.market_through_month
        - 1
    )

    return table.loc[
        table["year"].ge(recipe.recent_start_year)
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


def prepare_rates(table, *, recipe=DEFAULT_RECIPE):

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

    table = prepare_periods(table, recipe=recipe)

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


def build_common_cohort(rates, *, recipe=DEFAULT_RECIPE):

    eligible = rates.loc[
        rates["year"].between(
            recipe.market_through_year - 2,
            recipe.market_through_year,
        )
        & rates["month"].le(recipe.market_through_month)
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
        recipe.market_through_year - 2,
        recipe.market_through_year - 1,
        recipe.market_through_year,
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
        "month": range(1, recipe.market_through_month + 1)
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


def build_availability(table, *, recipe=DEFAULT_RECIPE):

    table = prepare_periods(table, recipe=recipe)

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


def build_demand(table, *, recipe=DEFAULT_RECIPE):

    table = prepare_periods(table, recipe=recipe)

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


def build_market_indicators(table, *, recipe=DEFAULT_RECIPE):

    table = prepare_periods(table, recipe=recipe)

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


def build_border_activity(table, *, recipe=DEFAULT_RECIPE):

    table = prepare_periods(table, recipe=recipe)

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


def build_panel(tables, *, recipe=DEFAULT_RECIPE):

    first_period = (recipe.recent_start_year + 1) * 12

    last_period = (
        recipe.market_through_year * 12
        + recipe.market_through_month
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
        panel["year"].le(recipe.baseline_end_year),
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


def calculate_association(panel, target, feature, lag, *, recipe=DEFAULT_RECIPE):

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
        "baseline_start_year": recipe.recent_start_year,
        "baseline_end_year": recipe.baseline_end_year,
        "first_response_period": (
            int(paired["period"].min())
            if count else None
        ),
        "last_response_period": (
            int(paired["period"].max())
            if count else None
        ),
    }


def build_associations(panel, *, recipe=DEFAULT_RECIPE):

    baseline = panel.loc[
        panel["year"].between(
            recipe.recent_start_year + 1,
            recipe.baseline_end_year,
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
                        lag, recipe=recipe,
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

    parser.add_argument(
        "--through-year",
        type=int,
        default=DEFAULT_RECIPE.market_through_year,
    )

    parser.add_argument(
        "--through-month",
        type=int,
        default=DEFAULT_RECIPE.market_through_month,
    )

    parser.add_argument(
        "--verify-existing",
        action="store_true",
        help=(
            "Recompute and compare an existing "
            "assessment without writing products."
        ),
    )

    args = parser.parse_args()

    try:

        recipe = replace(
            DEFAULT_RECIPE,
            market_through_year=args.through_year,
            market_through_month=args.through_month,
        )

    except ValueError as error:

        parser.error(str(error))

    if recipe.market_through_year <= recipe.baseline_end_year:

        parser.error(
            "Market monitoring must extend beyond "
            "the completed seasonal baseline."
        )

    output = (
        ROOT
        / "results"
        / "assessments"
        / args.catalog_id
        / "market_pressure"
        / recipe.assessment_version("market_pressure")
    )

    if args.verify_existing:

        if not output.is_dir():

            raise FileNotFoundError(
                f"Existing assessment not found: {output}"
            )

    elif output.exists():

        raise FileExistsError(
            f"Refusing to overwrite assessment: {output}"
        )

    print("===== FREIGHT MARKET PRESSURE INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {args.catalog_id}")
    print(f"Baseline: {recipe.recent_start_year}-{recipe.baseline_end_year}")
    print(
        f"Monitoring through: "
        f"{recipe.market_through_year}-{recipe.market_through_month:02d}"
    )

    print("\n===== LOAD ANALYTICAL INPUTS =====")

    inputs, dependencies = load_inputs(args.catalog_id, recipe=recipe)

    cutoff_observed = inputs["rates"].loc[
        inputs["rates"]["year"].eq(
            recipe.market_through_year
        )
        & inputs["rates"]["month"].eq(
            recipe.market_through_month
        )
        & inputs["rates"]["valid_rpm_records"].gt(0)
    ]

    if cutoff_observed.empty:

        raise RuntimeError(
            "No valid corridor rate observations "
            f"at the requested reporting cutoff: "
            f"{recipe.market_cutoff}"
        )

    print("\n===== BUILD MATCHED RATE OBSERVATIONS =====")

    rates = prepare_rates(inputs["rates"], recipe=recipe)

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
        rates, recipe=recipe
    )

    print(f"Common corridor-month groups: {len(cohort):,}")

    print("\n===== BUILD AVAILABILITY COMPARISONS =====")

    availability, monthly_availability = (
        build_availability(inputs["availability"], recipe=recipe)
    )

    print("\n===== BUILD DIRECT MARKET EVIDENCE =====")

    direct, direct_monthly = build_direct_evidence(
        origin_rates,
        availability,
    )

    print(f"Directly matched evidence: {len(direct):,}")

    print("\n===== BUILD AGRICULTURAL DEMAND =====")

    demand, monthly_demand = build_demand(
        inputs["volume"], recipe=recipe
    )

    print("\n===== BUILD MARKET INDICATOR COMPARISONS =====")

    market, monthly_market = build_market_indicators(
        inputs["indicators"], recipe=recipe
    )

    print("\n===== BUILD BORDER ACTIVITY COMPARISONS =====")

    border, monthly_border = build_border_activity(
        inputs["border"], recipe=recipe
    )

    print("\n===== BUILD INTEGRATED MONTHLY PANEL =====")

    panel = build_panel([
        monthly_rates,
        monthly_availability,
        direct_monthly,
        monthly_demand,
        monthly_market,
        monthly_border,
    ], recipe=recipe)

    print("\n===== BUILD MARKET ASSOCIATIONS =====")

    associations = build_associations(panel, recipe=recipe)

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


    manifest = {
        "assessment": "market_pressure",
        "methodology_version": METHODOLOGY_VERSION,
        "catalog_id": args.catalog_id,
        "dependencies": dependencies,
        "parameters": {
            "baseline_start_year": recipe.recent_start_year,
            "baseline_end_year": recipe.baseline_end_year,
            "through_year": recipe.market_through_year,
            "through_month": recipe.market_through_month,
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

            f"Observations after {recipe.market_cutoff} "
            "are excluded by the selected reporting cutoff.",

            "Driver regulations and licensing effects are "
            "not isolated by this assessment.",
        ],
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    if args.verify_existing:

        existing = json.loads(
            (output / "manifest.json").read_text(
                encoding="utf-8"
            )
        )

        for key in [
            "catalog_id",
            "assessment",
            "methodology_version",
            "parameters",
            "methodology",
            "dependencies",
        ]:

            if existing[key] != manifest[key]:

                raise RuntimeError(
                    f"Existing assessment contract mismatch: {key}"
                )

        inventory = {
            item["name"]: item
            for item in existing["products"]
        }

        if (
            len(inventory) != len(existing["products"])
            or set(inventory) != set(products)
        ):

            raise RuntimeError(
                "Existing assessment inventory mismatch."
            )

        for name, table in products.items():

            item = inventory[name]

            if item["file"] != f"{name}.parquet":

                raise RuntimeError(
                    f"Unexpected product filename: {name}"
                )

            product_path = output / item["file"]

            if checksum(product_path) != item["sha256"]:

                raise RuntimeError(
                    f"Existing product checksum mismatch: {name}"
                )

            previous = read_product(
                product_path
            )

            pd.testing.assert_frame_equal(
                table.reset_index(drop=True),
                previous.reset_index(drop=True),
                check_dtype=False,
                check_exact=True,
            )

            print(
                f"PASS | Recomputed product: {name}"
            )

        print(
            "PASS | All existing analytical products reproduced"
        )

        print(
            "Verification-only mode: no products written."
        )

    else:

        write_products(
            products,
            output,
            manifest,
        )

    print(f"\nOutput: {output}")

    print("\n===== MARKET PRESSURE ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
