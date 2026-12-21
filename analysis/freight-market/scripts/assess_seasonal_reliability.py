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

HISTORICAL_START_YEAR = 2020
RECENT_START_YEAR = 2023
BASELINE_END_YEAR = 2025

MINIMUM_BASELINE_YEARS = 3

HIGH_VOLUME_THRESHOLD = 110
SHIPPING_THRESHOLDS = [105, 110, 120]

REGION_KEYS = ["region_id", "region"]

ANNUAL_KEYS = REGION_KEYS + ["year"]

MONTHLY_KEYS = ANNUAL_KEYS + ["month"]

PROFILE_KEYS = REGION_KEYS + ["month"]


# ============================================================
# SOURCE LOAD
# ============================================================


def load_source(catalog_id):

    source = (
        ROOT
        / "results"
        / "assessments"
        / catalog_id
        / "agricultural_volume"
        / "recent-2023-2025-v1.0.0"
        / "monthly_regional_volume.parquet"
    )

    manifest = source.parent / "manifest.json"

    if not source.is_file():
        raise RuntimeError(
            f"Missing agriculture product: {source}"
        )

    if not manifest.is_file():
        raise RuntimeError(
            f"Missing agriculture manifest: {manifest}"
        )

    table = read_product(source)

    required = set(
        MONTHLY_KEYS + [
            "scope",
            "records",
            "valid_records",
            "reporting_days",
            "reported_short_tons",
        ]
    )

    missing = required.difference(table.columns)

    if missing:
        raise RuntimeError(
            f"Missing source fields: {sorted(missing)}"
        )

    print(f"Source monthly observations: {len(table):,}")

    return table, source, manifest


# ============================================================
# REPORTING COVERAGE
# ============================================================


def prepare_regional_observations(table):

    regional = table.loc[
        table["scope"].eq("region")
        & table["year"].between(
            HISTORICAL_START_YEAR,
            BASELINE_END_YEAR,
        )
    ].copy()

    if regional[MONTHLY_KEYS].isna().any().any():
        raise RuntimeError(
            "Missing regional business keys."
        )

    if regional.duplicated(MONTHLY_KEYS).any():
        raise RuntimeError(
            "Duplicate regional monthly observations."
        )

    if not regional["month"].between(1, 12).all():
        raise RuntimeError(
            "Invalid calendar month."
        )

    regional["calendar_days"] = pd.to_datetime({
        "year": regional["year"],
        "month": regional["month"],
        "day": 1,
    }).dt.days_in_month

    regional["valid_month"] = (
        regional["reported_short_tons"].notna()
        & np.isfinite(regional["reported_short_tons"])
        & regional["reported_short_tons"].ge(0)
        & regional["valid_records"].gt(0)
        & regional["reporting_days"].gt(0)
    )

    regional["daily_reported_tons"] = (
        regional["reported_short_tons"]
        / regional["calendar_days"]
    ).where(regional["valid_month"])

    return regional


def build_coverage(regional):

    regions = regional[
        REGION_KEYS
    ].drop_duplicates()

    years = pd.DataFrame({
        "year": range(
            HISTORICAL_START_YEAR,
            BASELINE_END_YEAR + 1,
        )
    })

    months = pd.DataFrame({
        "month": range(1, 13)
    })

    calendar = (
        regions.merge(years, how="cross")
        .merge(months, how="cross")
    )

    calendar = calendar.merge(
        regional,
        on=MONTHLY_KEYS,
        how="left",
        validate="one_to_one",
        indicator=True,
    )

    calendar["source_observed"] = (
        calendar["_merge"].eq("both")
    )

    calendar = calendar.drop(columns="_merge")

    calendar["valid_month"] = (
        calendar["valid_month"]
        .eq(True)
        .fillna(False)
    )

    calendar["reporting_status"] = np.select(
        [
            ~calendar["source_observed"],
            calendar["valid_month"],
        ],
        [
            "not_reported",
            "observed_valid",
        ],
        default="observed_invalid",
    )

    annual = (
        calendar.groupby(ANNUAL_KEYS)
        .agg(
            observed_months=("source_observed", "sum"),
            valid_months=("valid_month", "sum"),
            reported_tons=(
                "reported_short_tons",
                lambda x: x.sum(min_count=1),
            ),
            source_records=(
                "records",
                lambda x: x.sum(min_count=1),
            ),
            valid_records=(
                "valid_records",
                lambda x: x.sum(min_count=1),
            ),
        )
        .reset_index()
    )

    annual["eligible_year"] = (
        annual["valid_months"].eq(12)
        & annual["reported_tons"].gt(0)
    )

    annual["month_coverage_pct"] = (
        annual["valid_months"] / 12.0 * 100.0
    )

    return calendar, annual


# ============================================================
# SEASONAL NORMALIZATION
# ============================================================


def build_annual_indices(regional, coverage):

    eligible = regional.merge(
        coverage[
            ANNUAL_KEYS + ["eligible_year"]
        ],
        on=ANNUAL_KEYS,
        validate="many_to_one",
    )

    eligible = eligible.loc[
        eligible["eligible_year"]
    ].copy()

    annual = (
        eligible.groupby(ANNUAL_KEYS)
        .agg(
            annual_tons=("reported_short_tons", "sum"),
            annual_days=("calendar_days", "sum"),
        )
        .reset_index()
    )

    annual["annual_daily_tons"] = (
        annual["annual_tons"]
        / annual["annual_days"]
    )

    indexed = eligible.merge(
        annual,
        on=ANNUAL_KEYS,
        validate="many_to_one",
    )

    indexed["seasonal_index"] = (
        indexed["daily_reported_tons"]
        / indexed["annual_daily_tons"]
        * 100.0
    )

    return indexed


# ============================================================
# PEAK TIMING
# ============================================================


def build_annual_peaks(indexed):

    peaks = []

    for key, group in indexed.groupby(ANNUAL_KEYS):

        maximum = group["seasonal_index"].max()

        selected = group.loc[
            np.isclose(
                group["seasonal_index"],
                maximum,
                rtol=0,
                atol=1e-8,
            )
        ]

        for _, peak in selected.iterrows():

            peaks.append({
                **dict(zip(ANNUAL_KEYS, key)),
                "month": int(peak["month"]),
                "peak_index": float(maximum),
                "reported_short_tons": float(
                    peak["reported_short_tons"]
                ),
                "tied_peak": len(selected) > 1,
            })

    return pd.DataFrame(peaks)


# ============================================================
# MONTHLY SEASONAL PROFILES
# ============================================================


def summarize_profile(indexed):

    profile = (
        indexed.groupby(PROFILE_KEYS)
        .agg(
            eligible_years=("year", "nunique"),
            median_index=("seasonal_index", "median"),
            minimum_index=("seasonal_index", "min"),
            maximum_index=("seasonal_index", "max"),
            mean_index=("seasonal_index", "mean"),
            standard_deviation=("seasonal_index", "std"),
            median_daily_tons=(
                "daily_reported_tons", "median"
            ),
        )
        .reset_index()
    )

    profile["index_range"] = (
        profile["maximum_index"]
        - profile["minimum_index"]
    )

    profile["coefficient_of_variation_pct"] = (
        profile["standard_deviation"]
        / profile["mean_index"].where(
            profile["mean_index"] > 0
        )
        * 100.0
    )

    return profile


def build_recent_profile(recent, regions):

    observed = summarize_profile(recent)

    calendar = regions.merge(
        pd.DataFrame({"month": range(1, 13)}),
        how="cross",
    )

    profile = calendar.merge(
        observed,
        on=PROFILE_KEYS,
        how="left",
        validate="one_to_one",
    )

    profile["eligible_years"] = (
        profile["eligible_years"]
        .fillna(0)
        .astype("int64")
    )

    profile["profile_qualified"] = (
        profile["eligible_years"].ge(
            MINIMUM_BASELINE_YEARS
        )
    )

    profile["baseline_start_year"] = RECENT_START_YEAR
    profile["baseline_end_year"] = BASELINE_END_YEAR

    return profile


def build_peak_recurrence(profile, annual_peaks):

    results = []

    for key, group in profile.groupby(REGION_KEYS):

        available = group.loc[
            group["median_index"].notna()
        ]

        record = {
            **dict(zip(REGION_KEYS, key)),
            "eligible_years": int(
                group["eligible_years"].max()
            ),
            "profile_qualified": bool(
                group["profile_qualified"].all()
            ),
        }

        if available.empty:

            record.update({
                "profile_peak_months": None,
                "median_peak_index": None,
                "peak_recurrence_years": 0,
                "peak_recurrence_pct": None,
            })

        else:

            maximum = available["median_index"].max()

            peak_months = available.loc[
                np.isclose(
                    available["median_index"],
                    maximum,
                    rtol=0,
                    atol=1e-8,
                ),
                "month",
            ].tolist()

            observed = annual_peaks.loc[
                annual_peaks["region_id"].eq(key[0])
                & annual_peaks["year"].between(
                    RECENT_START_YEAR,
                    BASELINE_END_YEAR,
                )
                & annual_peaks["month"].isin(peak_months)
            ]

            recurrence = observed["year"].nunique()

            record.update({
                "profile_peak_months": ",".join(
                    map(str, peak_months)
                ),
                "median_peak_index": maximum,
                "peak_recurrence_years": recurrence,
                "peak_recurrence_pct": (
                    recurrence
                    / record["eligible_years"]
                    * 100.0
                ),
            })

        results.append(record)

    return pd.DataFrame(results)


# ============================================================
# SHIPPING WINDOW RECURRENCE
# ============================================================


def build_shipping_windows(recent, profile):

    calendar = profile[
        PROFILE_KEYS
        + ["eligible_years", "profile_qualified"]
    ].copy()

    results = []

    for threshold in SHIPPING_THRESHOLDS:

        observed = recent.copy()

        observed["high_volume"] = (
            observed["seasonal_index"].ge(threshold)
        )

        recurrence = (
            observed.groupby(PROFILE_KEYS)
            .agg(
                high_volume_years=("high_volume", "sum")
            )
            .reset_index()
        )

        result = calendar.merge(
            recurrence,
            on=PROFILE_KEYS,
            how="left",
            validate="one_to_one",
        )

        result["high_volume_years"] = (
            result["high_volume_years"]
            .fillna(0)
            .astype("int64")
        )

        result["threshold"] = threshold

        result["recurrence_pct"] = (
            result["high_volume_years"]
            / result["eligible_years"].where(
                result["eligible_years"] > 0
            )
            * 100.0
        )

        result["recurring_high_volume"] = (
            result["profile_qualified"]
            & result["high_volume_years"].eq(
                result["eligible_years"]
            )
        )

        result["baseline_start_year"] = RECENT_START_YEAR
        result["baseline_end_year"] = BASELINE_END_YEAR

        results.append(result)

    return pd.concat(
        results,
        ignore_index=True,
    )


# ============================================================
# LEAVE-ONE-YEAR-OUT VALIDATION
# ============================================================


def circular_month_distance(a, b):

    difference = abs(int(a) - int(b))

    return min(difference, 12 - difference)


def peak_months(table, field):

    maximum = table[field].max()

    return table.loc[
        np.isclose(
            table[field],
            maximum,
            rtol=0,
            atol=1e-8,
        ),
        "month",
    ].tolist()


def build_validation(recent):

    results = []
    monthly_results = []

    for key, group in recent.groupby(REGION_KEYS):

        years = sorted(group["year"].unique())

        if len(years) < MINIMUM_BASELINE_YEARS:
            continue

        for held_year in years:

            training = group.loc[
                group["year"].ne(held_year)
            ]

            holdout = group.loc[
                group["year"].eq(held_year)
            ]

            reference = (
                training.groupby("month")[
                    "seasonal_index"
                ]
                .median()
                .rename("reference_index")
                .reset_index()
            )

            compared = holdout[
                ["month", "seasonal_index"]
            ].merge(
                reference,
                on="month",
                validate="one_to_one",
            )

            if len(compared) != 12:
                raise RuntimeError(
                    f"Incomplete validation profile: {key}"
                )

            actual_peaks = peak_months(
                compared,
                "seasonal_index",
            )

            reference_peaks = peak_months(
                compared,
                "reference_index",
            )

            peak_error = min(
                circular_month_distance(a, b)
                for a in actual_peaks
                for b in reference_peaks
            )

            compared["actual_high_volume"] = (
                compared["seasonal_index"]
                .ge(HIGH_VOLUME_THRESHOLD)
            )

            compared["reference_high_volume"] = (
                compared["reference_index"]
                .ge(HIGH_VOLUME_THRESHOLD)
            )

            actual = compared["actual_high_volume"]
            predicted = compared["reference_high_volume"]

            true_positive = int(
                (actual & predicted).sum()
            )

            false_positive = int(
                (~actual & predicted).sum()
            )

            false_negative = int(
                (actual & ~predicted).sum()
            )

            true_negative = int(
                (~actual & ~predicted).sum()
            )

            precision_denominator = (
                true_positive + false_positive
            )

            recall_denominator = (
                true_positive + false_negative
            )

            compared["index_error"] = (
                compared["seasonal_index"]
                - compared["reference_index"]
            )

            compared["absolute_index_error"] = (
                compared["index_error"].abs()
            )

            for field, value in zip(REGION_KEYS, key):
                compared[field] = value

            compared["held_year"] = held_year

            compared["training_years"] = len(years) - 1

            compared["chronological_holdout"] = (
                held_year == max(years)
            )

            monthly_results.append(compared)

            results.append({
                **dict(zip(REGION_KEYS, key)),
                "held_year": held_year,
                "training_years": len(years) - 1,
                "chronological_holdout": (
                    held_year == max(years)
                ),
                "reference_peak_months": ",".join(
                    map(str, reference_peaks)
                ),
                "actual_peak_months": ",".join(
                    map(str, actual_peaks)
                ),
                "peak_error_months": peak_error,
                "exact_peak_match": peak_error == 0,
                "within_one_month": peak_error <= 1,
                "mean_absolute_index_error": (
                    compared[
                        "absolute_index_error"
                    ].mean()
                ),
                "maximum_absolute_index_error": (
                    compared[
                        "absolute_index_error"
                    ].max()
                ),
                "true_positive_months": true_positive,
                "false_positive_months": false_positive,
                "false_negative_months": false_negative,
                "true_negative_months": true_negative,
                "high_volume_precision": (
                    true_positive / precision_denominator
                    if precision_denominator else np.nan
                ),
                "high_volume_recall": (
                    true_positive / recall_denominator
                    if recall_denominator else np.nan
                ),
            })

    if not results:
        raise RuntimeError(
            "No qualifying seasonal validation folds."
        )

    return (
        pd.DataFrame(results),
        pd.concat(monthly_results, ignore_index=True),
    )


def summarize_validation(validation, regions):

    summary = (
        validation.groupby(REGION_KEYS)
        .agg(
            validation_years=("held_year", "nunique"),
            exact_peak_pct=("exact_peak_match", "mean"),
            within_one_month_pct=(
                "within_one_month", "mean"
            ),
            mean_absolute_index_error=(
                "mean_absolute_index_error", "mean"
            ),
            worst_index_error=(
                "maximum_absolute_index_error", "max"
            ),
            high_volume_precision_pct=(
                "high_volume_precision", "mean"
            ),
            high_volume_recall_pct=(
                "high_volume_recall", "mean"
            ),
        )
        .reset_index()
    )

    for field in [
        "exact_peak_pct",
        "within_one_month_pct",
        "high_volume_precision_pct",
        "high_volume_recall_pct",
    ]:

        summary[field] *= 100.0

    summary = regions.merge(
        summary,
        on=REGION_KEYS,
        how="left",
        validate="one_to_one",
    )

    summary["validation_years"] = (
        summary["validation_years"]
        .fillna(0)
        .astype("int64")
    )

    summary["validation_qualified"] = (
        summary["validation_years"].ge(
            MINIMUM_BASELINE_YEARS
        )
    )

    return summary


# ============================================================
# HISTORICAL PROFILE SENSITIVITY
# ============================================================


def build_profile_sensitivity(indexed, recent_profile):

    historical = summarize_profile(indexed)

    early = summarize_profile(
        indexed.loc[
            indexed["year"].lt(RECENT_START_YEAR)
        ]
    )

    comparison = recent_profile[
        PROFILE_KEYS
        + ["eligible_years", "median_index"]
    ].rename(
        columns={
            "eligible_years": "recent_years",
            "median_index": "recent_median_index",
        }
    )

    historical = historical[
        PROFILE_KEYS
        + ["eligible_years", "median_index"]
    ].rename(
        columns={
            "eligible_years": "historical_years",
            "median_index": "historical_median_index",
        }
    )

    early = early[
        PROFILE_KEYS
        + ["eligible_years", "median_index"]
    ].rename(
        columns={
            "eligible_years": "early_years",
            "median_index": "early_median_index",
        }
    )

    comparison = comparison.merge(
        historical,
        on=PROFILE_KEYS,
        how="left",
        validate="one_to_one",
    )

    comparison = comparison.merge(
        early,
        on=PROFILE_KEYS,
        how="left",
        validate="one_to_one",
    )

    for field in ["historical_years", "early_years"]:

        comparison[field] = (
            comparison[field]
            .fillna(0)
            .astype("int64")
        )

    comparison["recent_vs_historical_difference"] = (
        comparison["recent_median_index"]
        - comparison["historical_median_index"]
    )

    comparison["recent_vs_early_difference"] = (
        comparison["recent_median_index"]
        - comparison["early_median_index"]
    )

    comparison["absolute_historical_difference"] = (
        comparison[
            "recent_vs_historical_difference"
        ].abs()
    )

    comparison["absolute_early_difference"] = (
        comparison[
            "recent_vs_early_difference"
        ].abs()
    )

    return comparison


# ============================================================
# SPARSE MONTHLY OBSERVATIONS
# ============================================================


def build_sparse_coverage(calendar, annual):

    recent_annual = annual.loc[
        annual["year"].between(
            RECENT_START_YEAR,
            BASELINE_END_YEAR,
        )
    ]

    counts = (
        recent_annual.groupby(REGION_KEYS)
        .agg(
            eligible_years=("eligible_year", "sum")
        )
        .reset_index()
    )

    incomplete = counts.loc[
        counts["eligible_years"].lt(
            MINIMUM_BASELINE_YEARS
        )
    ]

    sparse = calendar.loc[
        calendar["year"].between(
            RECENT_START_YEAR,
            BASELINE_END_YEAR,
        )
        & calendar["region_id"].isin(
            incomplete["region_id"]
        )
    ].copy()

    sparse["valid_reported_tons"] = (
        sparse["reported_short_tons"]
        .where(sparse["valid_month"])
    )

    summary = (
        sparse.groupby(PROFILE_KEYS)
        .agg(
            observed_years=("source_observed", "sum"),
            valid_years=("valid_month", "sum"),
            median_reported_tons=(
                "valid_reported_tons", "median"
            ),
        )
        .reset_index()
    )

    summary = summary.merge(
        incomplete,
        on=REGION_KEYS,
        validate="many_to_one",
    )

    summary["expected_years"] = (
        BASELINE_END_YEAR - RECENT_START_YEAR + 1
    )

    summary["observation_recurrence_pct"] = (
        summary["observed_years"]
        / summary["expected_years"]
        * 100.0
    )

    summary["profile_qualified"] = False

    return summary


# ============================================================
# VALIDATION
# ============================================================


def validate_products(
    regional,
    monthly,
    annual,
    indexed,
    profile,
    peaks,
    windows,
    validation,
    validation_monthly,
):

    if int(monthly["source_observed"].sum()) != len(
        regional
    ):
        raise RuntimeError(
            "Monthly coverage reconciliation failed."
        )

    if annual["observed_months"].sum() != len(regional):
        raise RuntimeError(
            "Annual coverage reconciliation failed."
        )

    if len(indexed) != int(
        annual["eligible_year"].sum()
    ) * 12:
        raise RuntimeError(
            "Annual seasonal observation count failed."
        )

    print("PASS | Monthly and annual reporting coverage")
    print("PASS | Eligible annual observation count")

    checked = indexed.copy()

    checked["weighted_index"] = (
        checked["seasonal_index"]
        * checked["calendar_days"]
    )

    normalization = (
        checked.groupby(ANNUAL_KEYS)
        .agg(
            weighted_index=("weighted_index", "sum"),
            calendar_days=("calendar_days", "sum"),
        )
    )

    reference = (
        normalization["weighted_index"]
        / normalization["calendar_days"]
    )

    if not np.allclose(
        reference,
        100.0,
        atol=1e-8,
    ):
        raise RuntimeError(
            "Seasonal index normalization failed."
        )

    if peaks.groupby(ANNUAL_KEYS).ngroups != int(
        annual["eligible_year"].sum()
    ):
        raise RuntimeError(
            "Peak timing coverage failed."
        )

    print("PASS | Calendar-day seasonal normalization")
    print("PASS | Annual peak coverage")

    if profile.duplicated(PROFILE_KEYS).any():
        raise RuntimeError(
            "Duplicate recent seasonal profile."
        )

    if windows.duplicated(
        PROFILE_KEYS + ["threshold"]
    ).any():
        raise RuntimeError(
            "Duplicate shipping window."
        )

    if windows["high_volume_years"].gt(
        windows["eligible_years"]
    ).any():
        raise RuntimeError(
            "Invalid shipping recurrence count."
        )

    if windows.loc[
        windows["recurring_high_volume"],
        "profile_qualified",
    ].eq(False).any():
        raise RuntimeError(
            "Unqualified recurring shipping window."
        )

    print("PASS | Seasonal profile uniqueness")
    print("PASS | Shipping recurrence bounds")

    confusion_fields = [
        "true_positive_months",
        "false_positive_months",
        "false_negative_months",
        "true_negative_months",
    ]

    if not validation[
        confusion_fields
    ].sum(axis=1).eq(12).all():
        raise RuntimeError(
            "Validation monthly classification failed."
        )

    if len(validation_monthly) != len(validation) * 12:
        raise RuntimeError(
            "Held-year observation reconciliation failed."
        )

    if validation.duplicated(
        REGION_KEYS + ["held_year"]
    ).any():
        raise RuntimeError(
            "Duplicate seasonal validation fold."
        )

    print("PASS | Held-year classification reconciliation")
    print("PASS | Seasonal validation fold uniqueness")


# ============================================================
# REPORTING
# ============================================================


def print_summary(
    annual,
    recurrence,
    windows,
    validation_summary,
    sparse,
):

    print("\n===== REGIONAL REPORTING COVERAGE =====")

    print(
        annual.pivot(
            index="region",
            columns="year",
            values="valid_months",
        ).to_string()
    )

    print("\n===== REGIONAL PEAK RECURRENCE =====")

    print(
        recurrence.drop(columns="region_id")
        .round(2)
        .to_string(index=False)
    )

    print("\n===== RECURRING SHIPPING WINDOWS =====")

    recurring = windows.loc[
        windows["recurring_high_volume"]
    ]

    if not recurring.empty:

        print(
            recurring.groupby([
                "region",
                "threshold",
            ])["month"]
            .apply(
                lambda values: ", ".join(
                    map(str, sorted(values))
                )
            )
            .unstack("threshold")
            .reindex(columns=SHIPPING_THRESHOLDS)
            .fillna("-")
            .to_string()
        )

    print("\n===== LEAVE-ONE-YEAR-OUT SUMMARY =====")

    print(
        validation_summary.drop(columns="region_id")
        .round(2)
        .sort_values(
            "within_one_month_pct",
            ascending=False,
        )
        .to_string(index=False)
    )

    print("\n===== INCOMPLETE BASELINE OBSERVATIONS =====")

    print(
        sparse[
            [
                "region",
                "month",
                "observed_years",
                "valid_years",
                "median_reported_tons",
            ]
        ]
        .round(2)
        .to_string(index=False)
    )


# ============================================================
# ENTRY POINT
# ============================================================


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Assess agricultural seasonal reliability "
            "and recurring freight shipping windows."
        )
    )

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    args = parser.parse_args()

    print("===== SEASONAL FREIGHT RELIABILITY =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {args.catalog_id}")

    table, source, source_manifest = load_source(
        args.catalog_id
    )

    print("\n===== BUILD REPORTING COVERAGE =====")

    regional = prepare_regional_observations(table)

    regions = regional[
        REGION_KEYS
    ].drop_duplicates()

    monthly, annual = build_coverage(regional)

    print(f"Represented regions: {len(regions):,}")

    print("\n===== BUILD ANNUAL SEASONAL INDICES =====")

    indexed = build_annual_indices(
        regional,
        annual,
    )

    recent = indexed.loc[
        indexed["year"].between(
            RECENT_START_YEAR,
            BASELINE_END_YEAR,
        )
    ].copy()

    print(
        f"Eligible recent region-years: "
        f"{recent.groupby(ANNUAL_KEYS).ngroups:,}"
    )

    print("\n===== BUILD PEAK RECURRENCE =====")

    annual_peaks = build_annual_peaks(indexed)

    profile = build_recent_profile(
        recent,
        regions,
    )

    recurrence = build_peak_recurrence(
        profile,
        annual_peaks,
    )

    print("\n===== BUILD SHIPPING WINDOWS =====")

    windows = build_shipping_windows(
        recent,
        profile,
    )

    print("\n===== VALIDATE HISTORICAL CONSISTENCY =====")

    validation, validation_monthly = build_validation(
        recent
    )

    validation_summary = summarize_validation(
        validation,
        regions,
    )

    print(f"Validation folds: {len(validation):,}")

    print("\n===== BUILD HISTORICAL SENSITIVITY =====")

    sensitivity = build_profile_sensitivity(
        indexed,
        profile,
    )

    print("\n===== BUILD SPARSE REPORTING EVIDENCE =====")

    sparse = build_sparse_coverage(
        monthly,
        annual,
    )

    print("\n===== ANALYTICAL RECONCILIATION =====")

    validate_products(
        regional,
        monthly,
        annual,
        indexed,
        profile,
        annual_peaks,
        windows,
        validation,
        validation_monthly,
    )

    print_summary(
        annual,
        recurrence,
        windows,
        validation_summary,
        sparse,
    )

    products = {
        "regional_monthly_reporting": monthly,
        "regional_annual_coverage": annual,
        "annual_seasonal_indices": indexed,
        "annual_peak_months": annual_peaks,
        "recent_seasonal_profiles": profile,
        "regional_peak_recurrence": recurrence,
        "shipping_window_recurrence": windows,
        "seasonal_validation_folds": validation,
        "seasonal_validation_months": validation_monthly,
        "regional_validation_summary": validation_summary,
        "seasonal_profile_sensitivity": sensitivity,
        "sparse_reporting_evidence": sparse,
    }

    output = (
        ROOT
        / "results"
        / "assessments"
        / args.catalog_id
        / "seasonal_reliability"
        / (
            f"recent-{RECENT_START_YEAR}-{BASELINE_END_YEAR}"
            f"-v{METHODOLOGY_VERSION}"
        )
    )

    manifest = {
        "assessment": "seasonal_reliability",
        "methodology_version": METHODOLOGY_VERSION,
        "catalog_id": args.catalog_id,
        "dependencies": [
            {
                "path": str(source.relative_to(ROOT)),
                "sha256": checksum(source),
            },
            {
                "path": str(
                    source_manifest.relative_to(ROOT)
                ),
                "sha256": checksum(source_manifest),
            },
        ],
        "parameters": {
            "historical_start_year": HISTORICAL_START_YEAR,
            "recent_start_year": RECENT_START_YEAR,
            "baseline_end_year": BASELINE_END_YEAR,
            "minimum_baseline_years": MINIMUM_BASELINE_YEARS,
            "high_volume_threshold": HIGH_VOLUME_THRESHOLD,
            "shipping_thresholds": SHIPPING_THRESHOLDS,
        },
        "methodology": {
            "scope": "Reported USDA agricultural regions",
            "normalization": (
                "Monthly reported tons per calendar day "
                "divided by annual reported tons per "
                "calendar day, multiplied by 100"
            ),
            "annual_eligibility": (
                "Twelve valid observed months and "
                "positive annual reported weight"
            ),
            "missing_observations": (
                "Explicit reporting status; absent "
                "measurements remain null"
            ),
            "recurring_shipping_window": (
                "Threshold met in every eligible year "
                "with at least three baseline years"
            ),
            "validation": (
                "Leave one eligible recent year out, "
                "build median monthly profile from "
                "remaining years, compare against holdout"
            ),
            "peak_ties": (
                "Retain all tied peak months; use minimum "
                "circular distance between peak sets"
            ),
            "historical_sensitivity": (
                "Compare recent profile against pooled "
                "2020-2025 profile and separate "
                "2020-2022 profile"
            ),
        },
        "limitations": [
            "Seasonality represents reported agricultural "
            "weight, not all freight demand.",

            "Twelve observed months do not establish "
            "complete underlying shipment reporting.",

            "Missing observations are not confirmed "
            "zero freight activity.",

            "Only three recent baseline years are available.",

            "Leave-one-year-out historical consistency "
            "is not prospective forecast accuracy.",

            "Validation folds using earlier held years "
            "may include subsequent years in training.",

            "Minimum circular distance between tied peak "
            "sets may favor peak-match performance.",

            "Shipping thresholds are analytical choices "
            "rather than industry standards.",

            "Indices measure relative seasonal magnitude, "
            "not absolute commercial opportunity.",

            "Historical sensitivity includes pandemic-era "
            "and other potentially atypical conditions.",

            "Incomplete regional baselines retain observed "
            "evidence without full-year inference.",

            "The OTHER classification contains heterogeneous "
            "agricultural reporting geographies.",

            "No 2026 partial-year observations contribute "
            "to seasonal reliability baselines.",
        ],
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    write_products(
        products,
        output,
        manifest,
    )

    print(f"\nOutput: {output}")

    print("\n===== SEASONAL RELIABILITY ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
