import argparse
import json
import re
import tempfile

from collections import defaultdict
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

from acquire_fuel_prices import (
    EXPECTED_SERIES,
    MONTHLY_SERIES,
    write_json,
)

from assess_fuel_forecasts import (
    DESTINATION as WEEKLY_ASSESSMENTS,
    METRIC_SCHEMA as WEEKLY_METRIC_SCHEMA,
    calculate_metrics,
    validate_output,
)

from assess_monthly_fuel_forecasts import (
    DESTINATION as MONTHLY_ASSESSMENTS,
    METRIC_SCHEMA as MONTHLY_METRIC_SCHEMA,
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
    / "selection"
)

CONTRACT_VERSION = "1.0.0"

EXPECTED_FILES = {
    "forecast_errors.parquet",
    "forecast_metrics.parquet",
    "forecast_coverage.parquet",
}


def require(condition, message):

    if not condition:

        raise RuntimeError(message)


def load_assessment(
    assessment_id,
    frequency,
    recipe,
):

    require(
        re.fullmatch(r"[0-9a-f]{64}", assessment_id),
        "Invalid assessment identifier",
    )

    require(
        frequency in {"weekly", "monthly"},
        "Unsupported assessment frequency",
    )

    parent = (
        WEEKLY_ASSESSMENTS
        if frequency == "weekly"
        else MONTHLY_ASSESSMENTS
    )

    directory = parent / assessment_id

    manifest = json.loads(
        (directory / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    identity = manifest["identity"]

    require(
        fingerprint(identity) == assessment_id
        and manifest["assessment_id"] == assessment_id,
        "Development assessment identity mismatch",
    )

    require(
        identity["partition"] == "development",
        "Model selection requires development assessment",
    )

    require(
        identity["recipe_fingerprint"] == recipe.fingerprint(),
        "Development recipe mismatch",
    )

    tables = {
        filename: pq.read_table(
            directory / filename
        )
        for filename in sorted(EXPECTED_FILES)
    }

    validate_output(
        directory,
        identity,
        tables,
    )

    errors = tables[
        "forecast_errors.parquet"
    ].to_pylist()

    coverage = tables[
        "forecast_coverage.parquet"
    ].to_pylist()

    metrics = tables[
        "forecast_metrics.parquet"
    ]

    horizon_field = (
        "horizon_weeks"
        if frequency == "weekly"
        else "horizon_months"
    )

    metric_schema = (
        WEEKLY_METRIC_SCHEMA
        if frequency == "weekly"
        else MONTHLY_METRIC_SCHEMA
    )

    recalculated = pa.Table.from_pylist(
        calculate_metrics(
            errors,
            coverage,
            horizon_field=horizon_field,
        ),
        schema=metric_schema,
    )

    require(
        recalculated.equals(metrics),
        "Recalculated development metrics mismatch",
    )

    return {
        "assessment_id": assessment_id,

        "assessment_manifest_sha256": checksum(
            directory / "manifest.json"
        ),

        "recipe_fingerprint": recipe.fingerprint(),

        "metrics": metrics.to_pylist(),

        "coverage": coverage,

        "errors": errors,
    }


def select_models(
    assessment,
    frequency,
    recipe,
):

    horizon_field = (
        "horizon_weeks"
        if frequency == "weekly"
        else "horizon_months"
    )

    horizons = (
        recipe.horizons_weeks
        if frequency == "weekly"
        else recipe.horizons_months
    )

    expected_series = (
        EXPECTED_SERIES
        if frequency == "weekly"
        else MONTHLY_SERIES
    )

    expected_models = {
        model["model_id"]
        for model in recipe.models()
    }

    groups = defaultdict(list)

    coverage = {}

    for row in assessment["coverage"]:

        key = (
            row["source_series_id"],
            row[horizon_field],
        )

        require(
            key not in coverage,
            "Duplicate model selection coverage",
        )

        coverage[key] = row["eligible_origins"]

    for row in assessment["metrics"]:

        key = (
            row["source_series_id"],
            row[horizon_field],
        )

        groups[key].append(row)

    expected_groups = {
        (series, horizon)
        for series in expected_series
        for horizon in horizons
    }

    require(
        set(groups) == set(coverage) == expected_groups,
        "Incomplete model selection inventory",
    )

    selections = []

    for key, candidates in sorted(groups.items()):

        series, horizon = key

        require(
            len(candidates) == len(expected_models)
            and {
                row["model_id"]
                for row in candidates
            } == expected_models,
            "Incomplete model comparison inventory",
        )

        require(
            coverage[key] > 0
            and all(
                row["observations"] == coverage[key]
                for row in candidates
            ),
            "Inconsistent model comparison cohort",
        )

        ranked = sorted(
            candidates,
            key=lambda row: (
                row["mae"],
                row["rmse"],
                row["model_id"],
            ),
        )

        require(
            all(
                row["rank"] == rank
                for rank, row in enumerate(
                    ranked,
                    start=1,
                )
            ),
            "Development model ranking mismatch",
        )

        winner = ranked[0]

        benchmark = next(
            row
            for row in candidates
            if row["model_id"] == "naive"
        )

        selections.append({
            "frequency": frequency,
            "source_series_id": series,
            "indicator_id": winner["indicator_id"],
            "geography_id": winner["geography_id"],
            "horizon": horizon,

            "selected_model_id":
                winner["model_id"],

            "development_observations":
                winner["observations"],

            "development_mae":
                winner["mae"],

            "development_rmse":
                winner["rmse"],

            "development_bias":
                winner["bias"],

            "naive_mae":
                benchmark["mae"],

            "improvement_over_naive_pct":
                winner["improvement_over_naive_pct"],

            "selection_metric": "mae",

            "development_assessment_id":
                assessment["assessment_id"],

            "recipe_fingerprint":
                assessment["recipe_fingerprint"],

            "operational_validation_status":
                "pending",
        })

    return selections


def publish_selection(identity):

    selection_id = fingerprint(identity)

    manifest = {
        "selection_id": selection_id,
        "identity": identity,
    }

    DESTINATION.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = DESTINATION / selection_id

    if destination.exists():

        existing = json.loads(
            (destination / "manifest.json").read_text(
                encoding="utf-8"
            )
        )

        require(
            existing == manifest,
            "Existing model selection content mismatch",
        )

        require(
            {path.name for path in destination.iterdir()}
            == {"manifest.json"},
            "Unexpected model selection inventory",
        )

        print("\nIdentical model selection already exists.")

    else:

        with tempfile.TemporaryDirectory(
            prefix=".model-selection-",
            dir=DESTINATION,
        ) as temporary:

            staging = Path(temporary) / "selection"

            staging.mkdir()

            write_json(
                staging / "manifest.json",
                manifest,
            )

            restored = json.loads(
                (staging / "manifest.json").read_text(
                    encoding="utf-8"
                )
            )

            require(
                restored == manifest
                and fingerprint(restored["identity"])
                == selection_id,
                "Persisted model selection mismatch",
            )

            staging.rename(destination)

            print("\nImmutable model selection created.")

    return selection_id, destination


def select(
    weekly_assessment_id,
    monthly_assessment_id,
):

    weekly = load_assessment(
        weekly_assessment_id,
        "weekly",
        WEEKLY_RECIPE,
    )

    monthly = load_assessment(
        monthly_assessment_id,
        "monthly",
        DEFAULT_MONTHLY_RECIPE,
    )

    selections = select_models(
        weekly,
        "weekly",
        WEEKLY_RECIPE,
    )

    selections.extend(
        select_models(
            monthly,
            "monthly",
            DEFAULT_MONTHLY_RECIPE,
        )
    )

    identity = {
        "contract_version": CONTRACT_VERSION,

        "selection_policy": {
            "partition": "development",
            "primary_metric": "mae",
            "tiebreakers": [
                "rmse",
                "model_id",
            ],
            "calibration_used": False,
            "evaluation_used": False,
        },

        "weekly_assessment_id":
            weekly["assessment_id"],

        "weekly_assessment_manifest_sha256":
            weekly["assessment_manifest_sha256"],

        "monthly_assessment_id":
            monthly["assessment_id"],

        "monthly_assessment_manifest_sha256":
            monthly["assessment_manifest_sha256"],

        "selections": selections,
    }

    selection_id, destination = publish_selection(
        identity
    )

    counts = defaultdict(int)

    for row in selections:

        counts[
            (
                row["frequency"],
                row["selected_model_id"],
            )
        ] += 1

    print("\n===== LOCKED MODEL SELECTIONS =====")

    for (frequency, model), count in sorted(
        counts.items()
    ):

        print(
            f"{frequency:8s} | "
            f"{model:30s} | "
            f"{count:3d}"
        )

    print("\n===== MODEL SELECTION SUMMARY =====")

    print(
        "Weekly selections:",
        sum(
            row["frequency"] == "weekly"
            for row in selections
        ),
    )

    print(
        "Monthly selections:",
        sum(
            row["frequency"] == "monthly"
            for row in selections
        ),
    )

    print(f"Total selections: {len(selections)}")

    print(f"Selection ID: {selection_id}")

    print(f"Output: {destination}")

    print("\n===== MODEL SELECTION COMPLETE =====")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Lock fuel forecasting models using only "
            "validated development assessments"
        )
    )

    parser.add_argument(
        "--weekly-assessment-id",
        required=True,
    )

    parser.add_argument(
        "--monthly-assessment-id",
        required=True,
    )

    args = parser.parse_args()

    select(
        args.weekly_assessment_id,
        args.monthly_assessment_id,
    )


if __name__ == "__main__":
    main()
