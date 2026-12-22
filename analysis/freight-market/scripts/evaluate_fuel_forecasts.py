import argparse
import json
import math
import re

from collections import Counter, defaultdict
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

from assess_fuel_forecasts import (
    ERROR_SCHEMA as WEEKLY_ERROR_SCHEMA,
    COVERAGE_SCHEMA as WEEKLY_COVERAGE_SCHEMA,
    load_observations,
    backtest_series,
    publish_tables,
    validate_output,
)

from assess_monthly_fuel_forecasts import (
    ERROR_SCHEMA as MONTHLY_ERROR_SCHEMA,
    COVERAGE_SCHEMA as MONTHLY_COVERAGE_SCHEMA,
    load_actuals,
    load_steo,
    backtest,
)

from calibrate_fuel_forecasts import (
    DESTINATION as CALIBRATION_RELEASES,
    CalibrationRecipe,
    load_locked_selection,
    validate_input_manifests,
    collect_locked_errors,
    retain_locked_errors,
)

from fuel_forecast_recipe import (
    DEFAULT_RECIPE as WEEKLY_RECIPE,
)

from monthly_fuel_forecast_recipe import (
    DEFAULT_MONTHLY_RECIPE,
)

from source_catalog import checksum, fingerprint


ROOT = Path(__file__).resolve().parents[1]

DESTINATION = (
    ROOT
    / "results"
    / "fuel-forecast"
    / "evaluation"
)

CONTRACT_VERSION = "1.0.0"

PARTITION = "evaluation"


INTERVAL_FIELDS = [
    ("naive_forecast_price", pa.float64()),
    ("naive_error", pa.float64()),
    ("lower_estimation_bound", pa.float64()),
    ("upper_estimation_bound", pa.float64()),
    ("within_interval", pa.bool_()),
]


EVALUATION_METRIC_SCHEMA = pa.schema([
    ("frequency", pa.string()),
    ("source_series_id", pa.string()),
    ("indicator_id", pa.string()),
    ("geography_id", pa.string()),
    ("horizon", pa.int32()),
    ("model_id", pa.string()),

    ("evaluation_observations", pa.int64()),
    ("mae", pa.float64()),
    ("rmse", pa.float64()),
    ("bias", pa.float64()),

    ("naive_mae", pa.float64()),
    ("naive_rmse", pa.float64()),
    ("naive_bias", pa.float64()),
    ("improvement_over_naive_pct", pa.float64()),

    ("calibration_observations", pa.int64()),
    ("nominal_interval_coverage", pa.float64()),
    ("absolute_error_radius", pa.float64()),

    ("covered_observations", pa.int64()),
    ("evaluation_interval_coverage", pa.float64()),
    ("mean_interval_width", pa.float64()),

    ("point_forecast_status", pa.string()),
    ("interval_evaluation_status", pa.string()),
])


def require(condition, message):

    if not condition:

        raise RuntimeError(message)


class EvaluationRecipe:

    def snapshot(self):

        return {
            "contract_version": CONTRACT_VERSION,

            "partition": PARTITION,

            "model_selection":
                "immutable_development_selection",

            "uncertainty_parameters":
                "immutable_calibration_release",

            "benchmark":
                "naive_on_common_comparison_cohort",

            "point_metrics": [
                "mae",
                "rmse",
                "bias",
                "improvement_over_naive_pct",
            ],

            "interval_metrics": [
                "observed_coverage",
                "mean_interval_width",
            ],

            "interval_status_rule":
                "observed_coverage_at_least_nominal",

            "commercial_acceptance":
                "separate_product_decision",

            "model_reselection": False,

            "recalibration": False,

            "weekly_recipe_fingerprint":
                WEEKLY_RECIPE.fingerprint(),

            "monthly_recipe_fingerprint":
                DEFAULT_MONTHLY_RECIPE.fingerprint(),
        }

    def fingerprint(self):

        return fingerprint(
            self.snapshot()
        )


def load_calibration(calibration_id):

    require(
        re.fullmatch(r"[0-9a-f]{64}", calibration_id),
        "Invalid calibration identifier",
    )

    directory = CALIBRATION_RELEASES / calibration_id

    manifest = json.loads(
        (directory / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    identity = manifest["identity"]

    require(
        manifest["assessment_id"] == calibration_id
        and fingerprint(identity) == calibration_id,
        "Calibration identity mismatch",
    )

    require(
        identity["partition"] == "calibration"
        and identity["contract_version"] == "1.0.0",
        "Unsupported calibration release",
    )

    require(
        identity["recipe_fingerprint"]
        == CalibrationRecipe().fingerprint(),
        "Calibration recipe mismatch",
    )

    expected_files = {
        "weekly_calibration_errors.parquet",
        "monthly_calibration_errors.parquet",
        "weekly_calibration_coverage.parquet",
        "monthly_calibration_coverage.parquet",
        "calibration_intervals.parquet",
    }

    tables = {
        filename: pq.read_table(
            directory / filename
        )
        for filename in sorted(expected_files)
    }

    validate_output(
        directory,
        identity,
        tables,
    )

    (
        selections,
        weekly_identity,
        monthly_identity,
        selection_manifest_sha,
    ) = load_locked_selection(
        identity["selection_id"]
    )

    require(
        selection_manifest_sha
        == identity["selection_manifest_sha256"],
        "Calibration selection lineage mismatch",
    )

    validate_input_manifests(
        weekly_identity,
        monthly_identity,
    )

    require(
        identity["weekly_normalization_id"]
        == weekly_identity["normalization_id"]

        and identity["weekly_manifest_sha256"]
        == weekly_identity["normalization_manifest_sha256"]

        and identity["monthly_normalization_id"]
        == monthly_identity["actual_normalization_id"]

        and identity["monthly_manifest_sha256"]
        == monthly_identity["actual_manifest_sha256"]

        and identity["steo_normalization_id"]
        == monthly_identity["steo_normalization_id"]

        and identity["steo_manifest_sha256"]
        == monthly_identity[
            "steo_normalization_manifest_sha256"
        ],
        "Calibration input lineage mismatch",
    )

    # Verify frozen interval parameters against the original
    # calibration residuals, never against evaluation data.

    reconstructed = []

    for frequency, recipe in [
        ("weekly", WEEKLY_RECIPE),
        ("monthly", DEFAULT_MONTHLY_RECIPE),
    ]:

        _, intervals = retain_locked_errors(
            tables[
                f"{frequency}_calibration_errors.parquet"
            ].to_pylist(),

            tables[
                f"{frequency}_calibration_coverage.parquet"
            ].to_pylist(),

            selections,
            frequency,
            recipe,
        )

        reconstructed.extend(intervals)

    saved = tables[
        "calibration_intervals.parquet"
    ].to_pylist()

    require(
        reconstructed == saved,
        "Frozen calibration parameter mismatch",
    )

    intervals = {
        (
            row["frequency"],
            row["source_series_id"],
            row["horizon"],
        ): row
        for row in saved
    }

    require(
        len(intervals) == len(saved)
        and set(intervals) == set(selections),
        "Incomplete frozen interval inventory",
    )

    return (
        identity,
        selections,
        intervals,
        weekly_identity,
        monthly_identity,
        checksum(directory / "manifest.json"),
    )


def error_metrics(values):

    count = len(values)

    require(
        count > 0
        and all(
            math.isfinite(value)
            for value in values
        ),
        "Invalid evaluation error cohort",
    )

    return {
        "mae": math.fsum(
            abs(value)
            for value in values
        ) / count,

        "rmse": math.sqrt(
            math.fsum(
                value * value
                for value in values
            ) / count
        ),

        "bias": math.fsum(values) / count,
    }


def evaluate_interval(
    forecast,
    actual,
    radius,
):

    require(
        math.isfinite(forecast)
        and forecast > 0
        and math.isfinite(actual)
        and actual > 0,
        "Invalid forecast or actual fuel price",
    )

    if radius is None:

        return None, None, None

    require(
        math.isfinite(radius) and radius >= 0,
        "Invalid frozen calibration radius",
    )

    lower = max(
        0.0,
        forecast - radius,
    )

    upper = forecast + radius

    return (
        lower,
        upper,
        lower <= actual <= upper,
    )


def evaluate_frequency(
    errors,
    coverage,
    selections,
    intervals,
    frequency,
    recipe,
):

    horizon_field = (
        "horizon_weeks"
        if frequency == "weekly"
        else "horizon_months"
    )

    origin_field = (
        "origin_date"
        if frequency == "weekly"
        else "issue_month"
    )

    target_field = (
        "target_date"
        if frequency == "weekly"
        else "target_month"
    )

    (
        retained,
        _,
        coverage_lookup,
        expected,
    ) = collect_locked_errors(
        errors,
        coverage,
        selections,
        frequency,
        recipe,
        partition=PARTITION,
    )

    benchmark = {}

    def observation_key(row):

        return (
            frequency,
            row["source_series_id"],
            row[horizon_field],
            row[origin_field],
            row[target_field],
        )

    for row in errors:

        if row["model_id"] != "naive":

            continue

        key = observation_key(row)

        require(
            key not in benchmark,
            "Duplicate naive evaluation benchmark",
        )

        benchmark[key] = row

    annotated = []

    groups = defaultdict(list)

    for row in retained:

        key = (
            frequency,
            row["source_series_id"],
            row[horizon_field],
        )

        calibration = intervals[key]

        require(
            calibration["model_id"] == row["model_id"],
            "Frozen interval model mismatch",
        )

        naive = benchmark.get(
            observation_key(row)
        )

        require(
            naive is not None
            and naive["actual_price"] == row["actual_price"]
            and naive["indicator_id"] == row["indicator_id"]
            and naive["geography_id"] == row["geography_id"],
            "Naive benchmark cohort mismatch",
        )

        lower, upper, covered = evaluate_interval(
            row["forecast_price"],
            row["actual_price"],
            calibration["absolute_error_radius"],
        )

        record = {
            **row,

            "naive_forecast_price":
                naive["forecast_price"],

            "naive_error":
                naive["error"],

            "lower_estimation_bound": lower,

            "upper_estimation_bound": upper,

            "within_interval": covered,
        }

        annotated.append(record)

        groups[key].append(record)

    summaries = []

    for key, selection in sorted(
        expected.items()
    ):

        records = groups[key]

        count = len(records)

        require(
            count > 0
            and count
            == coverage_lookup[key]["eligible_origins"],
            "Evaluation observation count mismatch",
        )

        calibration = intervals[key]

        point = error_metrics([
            row["error"]
            for row in records
        ])

        naive = error_metrics([
            row["naive_error"]
            for row in records
        ])

        radius = calibration[
            "absolute_error_radius"
        ]

        nominal = calibration[
            "nominal_interval_coverage"
        ]

        if radius is None:

            require(
                all(
                    row["within_interval"] is None
                    for row in records
                ),
                "Unexpected uncalibrated prediction interval",
            )

            covered = None

            observed_coverage = None

            mean_width = None

            status = calibration[
                "calibration_status"
            ]

        else:

            covered = sum(
                row["within_interval"]
                for row in records
            )

            observed_coverage = covered / count

            mean_width = math.fsum(
                row["upper_estimation_bound"]
                - row["lower_estimation_bound"]
                for row in records
            ) / count

            status = (
                "nominal_coverage_met"
                if observed_coverage >= nominal
                else "below_nominal_coverage"
            )

        summaries.append({
            "frequency": frequency,

            "source_series_id":
                selection["source_series_id"],

            "indicator_id":
                selection["indicator_id"],

            "geography_id":
                selection["geography_id"],

            "horizon":
                selection["horizon"],

            "model_id":
                selection["selected_model_id"],

            "evaluation_observations": count,

            **point,

            "naive_mae": naive["mae"],

            "naive_rmse": naive["rmse"],

            "naive_bias": naive["bias"],

            "improvement_over_naive_pct": (
                100.0 * (
                    naive["mae"] - point["mae"]
                ) / naive["mae"]
                if naive["mae"] > 0
                else None
            ),

            "calibration_observations":
                calibration["calibration_observations"],

            "nominal_interval_coverage":
                nominal,

            "absolute_error_radius":
                radius,

            "covered_observations":
                covered,

            "evaluation_interval_coverage":
                observed_coverage,

            "mean_interval_width":
                mean_width,

            "point_forecast_status":
                "evaluated",

            "interval_evaluation_status":
                status,
        })

    return annotated, summaries


def evaluate(calibration_id):

    (
        calibration_identity,
        selections,
        intervals,
        weekly_identity,
        monthly_identity,
        calibration_manifest_sha,
    ) = load_calibration(
        calibration_id
    )

    print("\n===== WEEKLY INDEPENDENT EVALUATION =====")

    weekly_series = load_observations(
        weekly_identity["normalization_id"],
        WEEKLY_RECIPE,
        partition=PARTITION,
    )

    weekly_errors = []

    weekly_coverage = []

    for series, records in sorted(
        weekly_series.items()
    ):

        errors, coverage = backtest_series(
            series,
            records,
            WEEKLY_RECIPE,
            partition=PARTITION,
        )

        weekly_errors.extend(errors)

        weekly_coverage.extend(coverage)

        print(f"PASS: {series}")

    weekly_results, weekly_metrics = (
        evaluate_frequency(
            weekly_errors,
            weekly_coverage,
            selections,
            intervals,
            "weekly",
            WEEKLY_RECIPE,
        )
    )

    print("\n===== MONTHLY INDEPENDENT EVALUATION =====")

    actuals, metadata = load_actuals(
        monthly_identity["actual_normalization_id"],
        DEFAULT_MONTHLY_RECIPE,
        partition=PARTITION,
    )

    (
        snapshot,
        snapshot_id,
        artifacts,
        forecasts,
    ) = load_steo(
        monthly_identity["steo_normalization_id"],
        DEFAULT_MONTHLY_RECIPE,
        partition=PARTITION,
    )

    monthly_errors, monthly_coverage = backtest(
        actuals,
        metadata,
        snapshot,
        snapshot_id,
        artifacts,
        forecasts,
        DEFAULT_MONTHLY_RECIPE,
        partition=PARTITION,
    )

    monthly_results, monthly_metrics = (
        evaluate_frequency(
            monthly_errors,
            monthly_coverage,
            selections,
            intervals,
            "monthly",
            DEFAULT_MONTHLY_RECIPE,
        )
    )

    metrics = weekly_metrics + monthly_metrics

    require(
        len(metrics) == len(selections),
        "Incomplete independent model evaluation",
    )

    tables = {
        "weekly_evaluation_errors.parquet":
            pa.Table.from_pylist(
                weekly_results,
                schema=pa.schema(
                    list(WEEKLY_ERROR_SCHEMA)
                    + [
                        pa.field(name, field_type)
                        for name, field_type
                        in INTERVAL_FIELDS
                    ]
                ),
            ),

        "monthly_evaluation_errors.parquet":
            pa.Table.from_pylist(
                monthly_results,
                schema=pa.schema(
                    list(MONTHLY_ERROR_SCHEMA)
                    + [
                        pa.field(name, field_type)
                        for name, field_type
                        in INTERVAL_FIELDS
                    ]
                ),
            ),

        "weekly_evaluation_coverage.parquet":
            pa.Table.from_pylist(
                weekly_coverage,
                schema=WEEKLY_COVERAGE_SCHEMA,
            ),

        "monthly_evaluation_coverage.parquet":
            pa.Table.from_pylist(
                monthly_coverage,
                schema=MONTHLY_COVERAGE_SCHEMA,
            ),

        "evaluation_metrics.parquet":
            pa.Table.from_pylist(
                metrics,
                schema=EVALUATION_METRIC_SCHEMA,
            ),
    }

    recipe = EvaluationRecipe()

    identity = {
        "contract_version": CONTRACT_VERSION,

        "partition": PARTITION,

        "selection_id":
            calibration_identity["selection_id"],

        "selection_manifest_sha256":
            calibration_identity[
                "selection_manifest_sha256"
            ],

        "calibration_id": calibration_id,

        "calibration_manifest_sha256":
            calibration_manifest_sha,

        "weekly_normalization_id":
            weekly_identity["normalization_id"],

        "monthly_normalization_id":
            monthly_identity["actual_normalization_id"],

        "steo_normalization_id":
            monthly_identity["steo_normalization_id"],

        "recipe_fingerprint":
            recipe.fingerprint(),
    }

    evaluation_id, destination = publish_tables(
        DESTINATION,
        identity,
        recipe,
        tables,
    )

    print("\n===== INTERVAL EVALUATION STATUS =====")

    counts = Counter(
        (
            row["frequency"],
            row["interval_evaluation_status"],
        )
        for row in metrics
    )

    for (frequency, status), count in sorted(
        counts.items()
    ):

        print(
            f"{frequency:8s} | "
            f"{status:40s} | "
            f"{count:3d}"
        )

    print("\n===== INDEPENDENT EVALUATION SUMMARY =====")

    print(
        "Weekly evaluated forecasts:",
        f"{len(weekly_results):,}",
    )

    print(
        "Monthly evaluated forecasts:",
        f"{len(monthly_results):,}",
    )

    print(f"Evaluated model cohorts: {len(metrics)}")

    print(f"Evaluation ID: {evaluation_id}")

    print(f"Output: {destination}")

    print("\n===== INDEPENDENT EVALUATION COMPLETE =====")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Evaluate locked fuel price forecasts and "
            "frozen prediction intervals on held-out data"
        )
    )

    parser.add_argument(
        "--calibration-id",
        required=True,
    )

    args = parser.parse_args()

    evaluate(args.calibration_id)


if __name__ == "__main__":
    main()
