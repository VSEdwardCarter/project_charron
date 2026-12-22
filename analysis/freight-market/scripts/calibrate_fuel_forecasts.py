import argparse
import json
import math
import re

from collections import Counter, defaultdict
from decimal import Decimal, ROUND_CEILING
from pathlib import Path

import pyarrow as pa

from assess_fuel_forecasts import (
    DESTINATION as WEEKLY_ASSESSMENTS,
    ERROR_SCHEMA as WEEKLY_ERROR_SCHEMA,
    COVERAGE_SCHEMA as WEEKLY_COVERAGE_SCHEMA,
    load_observations,
    backtest_series,
    publish_tables,
)

from assess_monthly_fuel_forecasts import (
    DESTINATION as MONTHLY_ASSESSMENTS,
    ERROR_SCHEMA as MONTHLY_ERROR_SCHEMA,
    COVERAGE_SCHEMA as MONTHLY_COVERAGE_SCHEMA,
    load_actuals,
    load_steo,
    backtest,
)

from fuel_forecast_recipe import (
    DEFAULT_RECIPE as WEEKLY_RECIPE,
)

from monthly_fuel_forecast_recipe import (
    DEFAULT_MONTHLY_RECIPE,
)

from normalize_fuel_prices import (
    DESTINATION as WEEKLY_RELEASES,
    MONTHLY_DESTINATION as MONTHLY_RELEASES,
)

from normalize_steo_forecasts import (
    DESTINATION as STEO_RELEASES,
)

from select_fuel_forecast_models import (
    DESTINATION as SELECTED_MODELS,
    load_assessment,
    select_models,
)

from source_catalog import checksum, fingerprint


ROOT = Path(__file__).resolve().parents[1]

DESTINATION = (
    ROOT
    / "results"
    / "fuel-forecast"
    / "calibration"
)

CONTRACT_VERSION = "1.0.0"

PARTITION = "calibration"


INTERVAL_SCHEMA = pa.schema([
    ("frequency", pa.string()),
    ("source_series_id", pa.string()),
    ("indicator_id", pa.string()),
    ("geography_id", pa.string()),
    ("horizon", pa.int32()),
    ("model_id", pa.string()),

    ("calibration_observations", pa.int64()),
    ("minimum_calibration_observations", pa.int64()),

    ("nominal_interval_coverage", pa.float64()),
    ("calibration_mae", pa.float64()),
    ("calibration_rmse", pa.float64()),
    ("calibration_bias", pa.float64()),

    ("quantile_rank", pa.int64()),
    ("absolute_error_radius", pa.float64()),
    ("empirical_calibration_coverage", pa.float64()),

    ("calibration_status", pa.string()),
    ("independent_validation_status", pa.string()),
])


def require(condition, message):

    if not condition:

        raise RuntimeError(message)


class CalibrationRecipe:

    def snapshot(self):

        return {
            "contract_version": CONTRACT_VERSION,

            "partition": PARTITION,

            "method":
                "finite_sample_adjusted_absolute_error_quantile",

            "quantile_definition":
                "ceil((n+1)*nominal_coverage)",

            "interval_construction": {
                "lower": "max(0, forecast-radius)",
                "upper": "forecast+radius",
            },

            "model_selection":
                "immutable_development_selection",

            "insufficient_calibration":
                "do_not_publish_prediction_interval",

            "weekly_recipe_fingerprint":
                WEEKLY_RECIPE.fingerprint(),

            "monthly_recipe_fingerprint":
                DEFAULT_MONTHLY_RECIPE.fingerprint(),

            "independent_evaluation_used": False,
        }

    def fingerprint(self):

        return fingerprint(
            self.snapshot()
        )


def load_locked_selection(selection_id):

    require(
        re.fullmatch(r"[0-9a-f]{64}", selection_id),
        "Invalid model selection identifier",
    )

    directory = SELECTED_MODELS / selection_id

    manifest = json.loads(
        (directory / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    identity = manifest["identity"]

    require(
        manifest["selection_id"] == selection_id
        and fingerprint(identity) == selection_id,
        "Model selection identity mismatch",
    )

    require(
        identity["contract_version"] == "1.0.0",
        "Unsupported model selection contract",
    )

    require(
        {path.name for path in directory.iterdir()}
        == {"manifest.json"},
        "Unexpected model selection inventory",
    )

    require(
        identity["selection_policy"] == {
            "partition": "development",
            "primary_metric": "mae",
            "tiebreakers": [
                "rmse",
                "model_id",
            ],
            "calibration_used": False,
            "evaluation_used": False,
        },
        "Unsupported model selection policy",
    )

    weekly = load_assessment(
        identity["weekly_assessment_id"],
        "weekly",
        WEEKLY_RECIPE,
    )

    monthly = load_assessment(
        identity["monthly_assessment_id"],
        "monthly",
        DEFAULT_MONTHLY_RECIPE,
    )

    require(
        weekly["assessment_manifest_sha256"]
        == identity["weekly_assessment_manifest_sha256"]
        and monthly["assessment_manifest_sha256"]
        == identity["monthly_assessment_manifest_sha256"],
        "Development assessment manifest mismatch",
    )

    reconstructed = select_models(
        weekly,
        "weekly",
        WEEKLY_RECIPE,
    )

    reconstructed.extend(
        select_models(
            monthly,
            "monthly",
            DEFAULT_MONTHLY_RECIPE,
        )
    )

    require(
        reconstructed == identity["selections"],
        "Locked model selection content mismatch",
    )

    selections = {
        (
            row["frequency"],
            row["source_series_id"],
            row["horizon"],
        ): row
        for row in reconstructed
    }

    require(
        len(selections) == len(reconstructed),
        "Duplicate locked model selection",
    )

    weekly_identity = json.loads(
        (
            WEEKLY_ASSESSMENTS
            / weekly["assessment_id"]
            / "manifest.json"
        ).read_text(encoding="utf-8")
    )["identity"]

    monthly_identity = json.loads(
        (
            MONTHLY_ASSESSMENTS
            / monthly["assessment_id"]
            / "manifest.json"
        ).read_text(encoding="utf-8")
    )["identity"]

    return (
        selections,
        weekly_identity,
        monthly_identity,
        checksum(directory / "manifest.json"),
    )


def validate_input_manifests(
    weekly_identity,
    monthly_identity,
):

    inputs = {
        "weekly": (
            WEEKLY_RELEASES,
            weekly_identity["normalization_id"],
            weekly_identity[
                "normalization_manifest_sha256"
            ],
        ),

        "monthly": (
            MONTHLY_RELEASES,
            monthly_identity[
                "actual_normalization_id"
            ],
            monthly_identity[
                "actual_manifest_sha256"
            ],
        ),

        "steo": (
            STEO_RELEASES,
            monthly_identity[
                "steo_normalization_id"
            ],
            monthly_identity[
                "steo_normalization_manifest_sha256"
            ],
        ),
    }

    for name, (
        directory,
        release_id,
        expected_sha,
    ) in inputs.items():

        require(
            checksum(
                directory
                / release_id
                / "manifest.json"
            ) == expected_sha,
            f"Calibration input manifest mismatch: {name}",
        )


def calibration_radius(
    errors,
    nominal_coverage,
    minimum_observations,
):

    values = sorted(
        abs(value)
        for value in errors
    )

    require(
        all(
            math.isfinite(value)
            for value in values
        ),
        "Non-finite calibration error",
    )

    require(
        0 < nominal_coverage < 1,
        "Invalid nominal coverage",
    )

    require(
        type(minimum_observations) is int
        and minimum_observations > 0,
        "Invalid minimum calibration sample size",
    )

    count = len(values)

    if count < minimum_observations:

        return (
            None,
            None,
            "insufficient_calibration_observations",
        )

    rank = int(
        (
            Decimal(count + 1)
            * Decimal(str(nominal_coverage))
        ).to_integral_value(
            rounding=ROUND_CEILING
        )
    )

    if rank > count:

        return (
            None,
            None,
            "insufficient_quantile_support",
        )

    return (
        values[rank - 1],
        rank,
        "calibrated_pending_evaluation",
    )


def collect_locked_errors(
    errors,
    coverage,
    selections,
    frequency,
    recipe,
    *,
    partition=PARTITION,
):

    require(
        partition in {"calibration", "evaluation"},
        "Unsupported locked-model assessment partition",
    )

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

    start, end = recipe.periods()[partition]

    expected = {
        key: row
        for key, row in selections.items()
        if key[0] == frequency
    }

    coverage_lookup = {}

    for row in coverage:

        key = (
            frequency,
            row["source_series_id"],
            row[horizon_field],
        )

        require(
            key not in coverage_lookup,
            "Duplicate calibration coverage",
        )

        require(
            key in expected,
            "Unexpected calibration coverage cohort",
        )

        coverage_lookup[key] = row

    require(
        set(coverage_lookup) == set(expected),
        "Incomplete locked calibration coverage",
    )

    retained = []

    unique = set()

    groups = defaultdict(list)

    for row in errors:

        key = (
            frequency,
            row["source_series_id"],
            row[horizon_field],
        )

        require(
            key in expected,
            "Unselected calibration cohort",
        )

        selection = expected[key]

        if (
            row["model_id"]
            != selection["selected_model_id"]
        ):

            continue

        require(
            row["indicator_id"] == selection["indicator_id"]
            and row["geography_id"]
            == selection["geography_id"],
            "Selected forecast identity mismatch",
        )

        require(
            start <= row[origin_field]
            < row[target_field] <= end,
            f"Forecast observation outside {partition} partition",
        )

        require(
            math.isclose(
                row["error"],
                row["forecast_price"] - row["actual_price"],
                rel_tol=1e-12,
                abs_tol=1e-12,
            ),
            "Calibration residual mismatch",
        )

        observation_key = (
            key,
            row[origin_field],
            row[target_field],
        )

        require(
            observation_key not in unique,
            "Duplicate locked calibration observation",
        )

        unique.add(observation_key)

        retained.append(row)

        groups[key].append(
            row["error"]
        )

    for key in expected:

        require(
            len(groups[key]) > 0
            and len(groups[key])
            == coverage_lookup[key]["eligible_origins"],
            "Locked forecast sample count mismatch",
        )

    return (
        retained,
        groups,
        coverage_lookup,
        expected,
    )


def retain_locked_errors(
    errors,
    coverage,
    selections,
    frequency,
    recipe,
):

    (
        retained,
        groups,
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

    intervals = []

    for key, selection in sorted(
        expected.items()
    ):

        values = groups[key]

        count = len(values)

        require(
            count > 0
            and count
            == coverage_lookup[key]["eligible_origins"],
            "Locked calibration sample count mismatch",
        )

        radius, rank, status = calibration_radius(
            values,
            recipe.nominal_interval_coverage,
            recipe.minimum_calibration_observations,
        )

        empirical_coverage = (
            sum(
                abs(value) <= radius
                for value in values
            ) / count
            if radius is not None
            else None
        )

        intervals.append({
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

            "calibration_observations": count,

            "minimum_calibration_observations":
                recipe.minimum_calibration_observations,

            "nominal_interval_coverage":
                recipe.nominal_interval_coverage,

            "calibration_mae": (
                math.fsum(
                    abs(value)
                    for value in values
                ) / count
            ),

            "calibration_rmse": math.sqrt(
                math.fsum(
                    value * value
                    for value in values
                ) / count
            ),

            "calibration_bias": (
                math.fsum(values) / count
            ),

            "quantile_rank": rank,

            "absolute_error_radius": radius,

            "empirical_calibration_coverage":
                empirical_coverage,

            "calibration_status": status,

            "independent_validation_status":
                "pending",
        })

    return retained, intervals


def calibrate(selection_id):

    (
        selections,
        weekly_identity,
        monthly_identity,
        selection_manifest_sha,
    ) = load_locked_selection(
        selection_id
    )

    validate_input_manifests(
        weekly_identity,
        monthly_identity,
    )

    weekly_recipe = WEEKLY_RECIPE

    monthly_recipe = DEFAULT_MONTHLY_RECIPE

    print("\n===== WEEKLY CALIBRATION BACKTEST =====")

    series = load_observations(
        weekly_identity["normalization_id"],
        weekly_recipe,
        partition=PARTITION,
    )

    weekly_errors = []
    weekly_coverage = []

    for series_id, records in sorted(
        series.items()
    ):

        errors, coverage = backtest_series(
            series_id,
            records,
            weekly_recipe,
            partition=PARTITION,
        )

        weekly_errors.extend(errors)
        weekly_coverage.extend(coverage)

        print(
            f"PASS: {series_id}"
        )

    weekly_retained, weekly_intervals = (
        retain_locked_errors(
            weekly_errors,
            weekly_coverage,
            selections,
            "weekly",
            weekly_recipe,
        )
    )

    print("\n===== MONTHLY CALIBRATION BACKTEST =====")

    actuals, metadata = load_actuals(
        monthly_identity["actual_normalization_id"],
        monthly_recipe,
        partition=PARTITION,
    )

    (
        snapshot,
        snapshot_id,
        artifacts,
        forecasts,
    ) = load_steo(
        monthly_identity["steo_normalization_id"],
        monthly_recipe,
        partition=PARTITION,
    )

    monthly_errors, monthly_coverage = backtest(
        actuals,
        metadata,
        snapshot,
        snapshot_id,
        artifacts,
        forecasts,
        monthly_recipe,
        partition=PARTITION,
    )

    monthly_retained, monthly_intervals = (
        retain_locked_errors(
            monthly_errors,
            monthly_coverage,
            selections,
            "monthly",
            monthly_recipe,
        )
    )

    intervals = (
        weekly_intervals
        + monthly_intervals
    )

    require(
        len(intervals) == len(selections),
        "Incomplete calibration model inventory",
    )

    tables = {
        "weekly_calibration_errors.parquet":
            pa.Table.from_pylist(
                weekly_retained,
                schema=WEEKLY_ERROR_SCHEMA,
            ),

        "monthly_calibration_errors.parquet":
            pa.Table.from_pylist(
                monthly_retained,
                schema=MONTHLY_ERROR_SCHEMA,
            ),

        "weekly_calibration_coverage.parquet":
            pa.Table.from_pylist(
                weekly_coverage,
                schema=WEEKLY_COVERAGE_SCHEMA,
            ),

        "monthly_calibration_coverage.parquet":
            pa.Table.from_pylist(
                monthly_coverage,
                schema=MONTHLY_COVERAGE_SCHEMA,
            ),

        "calibration_intervals.parquet":
            pa.Table.from_pylist(
                intervals,
                schema=INTERVAL_SCHEMA,
            ),
    }

    recipe = CalibrationRecipe()

    identity = {
        "contract_version": CONTRACT_VERSION,

        "partition": PARTITION,

        "selection_id": selection_id,

        "selection_manifest_sha256":
            selection_manifest_sha,

        "weekly_normalization_id":
            weekly_identity["normalization_id"],

        "weekly_manifest_sha256":
            weekly_identity[
                "normalization_manifest_sha256"
            ],

        "monthly_normalization_id":
            monthly_identity[
                "actual_normalization_id"
            ],

        "monthly_manifest_sha256":
            monthly_identity[
                "actual_manifest_sha256"
            ],

        "steo_normalization_id":
            monthly_identity[
                "steo_normalization_id"
            ],

        "steo_manifest_sha256":
            monthly_identity[
                "steo_normalization_manifest_sha256"
            ],

        "recipe_fingerprint":
            recipe.fingerprint(),
    }

    calibration_id, destination = publish_tables(
        DESTINATION,
        identity,
        recipe,
        tables,
    )

    print("\n===== CALIBRATION STATUS =====")

    counts = Counter(
        (
            row["frequency"],
            row["calibration_status"],
        )
        for row in intervals
    )

    for (frequency, status), count in sorted(
        counts.items()
    ):

        print(
            f"{frequency:8s} | "
            f"{status:40s} | "
            f"{count:3d}"
        )

    print("\n===== FUEL FORECAST CALIBRATION SUMMARY =====")

    print(
        "Weekly locked forecast errors:",
        f"{len(weekly_retained):,}",
    )

    print(
        "Monthly locked forecast errors:",
        f"{len(monthly_retained):,}",
    )

    print(f"Calibration records: {len(intervals)}")

    print(f"Calibration ID: {calibration_id}")

    print(f"Output: {destination}")

    print("\n===== FUEL FORECAST CALIBRATION COMPLETE =====")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Calibrate uncertainty for immutable, "
            "development-selected fuel forecasting models"
        )
    )

    parser.add_argument(
        "--selection-id",
        required=True,
    )

    args = parser.parse_args()

    calibrate(args.selection_id)


if __name__ == "__main__":
    main()
