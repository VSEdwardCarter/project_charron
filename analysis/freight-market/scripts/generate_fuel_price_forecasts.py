import argparse
import json
import math
import re

from collections import defaultdict
from datetime import date, timedelta
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

from assess_fuel_forecasts import publish_tables
from assess_monthly_fuel_forecasts import read_vintage_history

from calibrate_fuel_forecasts import load_locked_selection

from evaluate_fuel_forecasts import (
    DESTINATION as EVALUATION_DESTINATION,
)

from fuel_forecast_models import (
    forecast_candidates as weekly_candidates,
)

from fuel_forecast_recipe import DEFAULT_RECIPE

from monthly_fuel_forecast_models import (
    forecast_candidates as monthly_candidates,
)

from monthly_fuel_forecast_recipe import (
    DEFAULT_MONTHLY_RECIPE,
    shift_month,
)

from normalize_steo_forecasts import (
    DESTINATION as STEO_DESTINATION,
    load_snapshot,
)

from source_catalog import (
    checksum,
    fingerprint,
)

from validate_fuel_intelligence import (
    read_release,
    validate_relationships,
    validate_lineage,
    validate_continuity,
)


ROOT = Path(__file__).resolve().parents[1]

DESTINATION = (
    ROOT
    / "results"
    / "fuel-forecast"
    / "operational"
)

CONTRACT_VERSION = "1.0.0"

NATIONAL_SERIES = {
    "EMD_EPD2D_PTE_NUS_DPG",
    "EMM_EPMR_PTE_NUS_DPG",
}


FORECAST_SCHEMA = pa.schema([
    pa.field("frequency", pa.string(), nullable=False),
    pa.field("source_series_id", pa.string(), nullable=False),
    pa.field("indicator_id", pa.string(), nullable=False),
    pa.field("geography_id", pa.string(), nullable=False),
    pa.field("fuel_type", pa.string(), nullable=False),

    pa.field("as_of_date", pa.date32(), nullable=False),
    pa.field("origin_date", pa.date32(), nullable=False),
    pa.field("last_historical_date", pa.date32(), nullable=False),
    pa.field("target_date", pa.date32(), nullable=False),

    pa.field("horizon", pa.int32(), nullable=False),
    pa.field("model_id", pa.string(), nullable=False),

    pa.field("reference_price_usd_per_gallon", pa.float64(),
             nullable=False),

    pa.field("forecast_usd_per_gallon", pa.float64(),
             nullable=False),

    pa.field("price_change_usd_per_gallon", pa.float64(),
             nullable=False),

    pa.field("price_change_pct", pa.float64(),
             nullable=False),

    pa.field("historical_evaluation_observations", pa.int64(),
             nullable=False),

    pa.field("historical_mae_usd_per_gallon", pa.float64(),
             nullable=False),

    pa.field("historical_rmse_usd_per_gallon", pa.float64(),
             nullable=False),

    pa.field("historical_bias_usd_per_gallon", pa.float64(),
             nullable=False),

    pa.field("historical_improvement_over_naive_pct",
             pa.float64(), nullable=True),

    pa.field("point_forecast_status", pa.string(),
             nullable=False),

    pa.field("interval_evaluation_status", pa.string(),
             nullable=False),

    pa.field("prediction_interval_available", pa.bool_(),
             nullable=False),

    pa.field("normalization_id", pa.string(), nullable=False),
    pa.field("evaluation_id", pa.string(), nullable=False),
    pa.field("selection_id", pa.string(), nullable=False),

    pa.field("source_publication_date", pa.date32(),
             nullable=True),
])


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def validate_identifier(value):

    require(
        re.fullmatch(r"[0-9a-f]{64}", value) is not None,
        f"Invalid release identifier: {value}",
    )


class OperationalRecipe:

    def snapshot(self):

        return {
            "contract_version": CONTRACT_VERSION,
            "weekly_recipe_fingerprint":
                DEFAULT_RECIPE.fingerprint(),
            "monthly_recipe_fingerprint":
                DEFAULT_MONTHLY_RECIPE.fingerprint(),
            "model_selection":
                "immutable_development_selection",
            "historical_performance":
                "independent_evaluation",
            "weekly_origin":
                "latest_complete_observation_period",
            "monthly_origin":
                "latest_eligible_steo_publication_vintage",
            "missing_selected_forecast":
                "reject_publication",
            "prediction_intervals":
                "not_published",
            "geographic_coverage":
                "all_available_eia_weekly_series",
            "monthly_geographic_coverage":
                "national",
        }

    def fingerprint(self):

        return fingerprint(self.snapshot())


def read_verified_artifact(
    directory,
    manifest,
    filename,
):

    matches = [
        artifact
        for artifact in manifest["artifacts"]
        if artifact["file"] == filename
    ]

    require(
        len(matches) == 1,
        f"Invalid artifact inventory: {filename}",
    )

    artifact = matches[0]

    path = directory / filename

    require(
        path.is_file(),
        f"Missing artifact: {path}",
    )

    require(
        path.stat().st_size == artifact["bytes"],
        f"Artifact size mismatch: {filename}",
    )

    require(
        checksum(path) == artifact["sha256"],
        f"Artifact checksum mismatch: {filename}",
    )

    table = pq.read_table(path)

    require(
        table.num_rows == artifact["records"],
        f"Artifact record count mismatch: {filename}",
    )

    return table


def load_evaluation(evaluation_id):

    validate_identifier(evaluation_id)

    directory = (
        EVALUATION_DESTINATION / evaluation_id
    )

    manifest_path = directory / "manifest.json"

    manifest = json.loads(
        manifest_path.read_text(encoding="utf-8")
    )

    identity = manifest["identity"]

    require(
        manifest["assessment_id"] == evaluation_id
        and fingerprint(identity) == evaluation_id,
        "Evaluation identity mismatch",
    )

    require(
        identity["partition"] == "evaluation",
        "Independent evaluation release required",
    )

    require(
        fingerprint(manifest["recipe"])
        == identity["recipe_fingerprint"],
        "Evaluation recipe fingerprint mismatch",
    )

    require(
        manifest["recipe"]["weekly_recipe_fingerprint"]
        == DEFAULT_RECIPE.fingerprint(),
        "Weekly forecasting recipe mismatch",
    )

    require(
        manifest["recipe"]["monthly_recipe_fingerprint"]
        == DEFAULT_MONTHLY_RECIPE.fingerprint(),
        "Monthly forecasting recipe mismatch",
    )

    selection_id = identity["selection_id"]

    (
        selections,
        _weekly_identity,
        _monthly_identity,
        selection_manifest_sha,
    ) = load_locked_selection(selection_id)

    require(
        selection_manifest_sha
        == identity["selection_manifest_sha256"],
        "Locked model selection manifest mismatch",
    )

    table = read_verified_artifact(
        directory,
        manifest,
        "evaluation_metrics.parquet",
    )

    metrics = {}

    for row in table.to_pylist():

        key = (
            row["frequency"],
            row["source_series_id"],
            row["horizon"],
        )

        require(
            key not in metrics,
            "Duplicate evaluation cohort",
        )

        require(
            key in selections,
            "Evaluation cohort has no locked model",
        )

        selected = selections[key]

        require(
            row["model_id"]
            == selected["selected_model_id"],
            "Evaluated model differs from locked selection",
        )

        require(
            row["evaluation_observations"] > 0,
            "Missing independent evaluation observations",
        )

        metrics[key] = row

    require(
        set(metrics) == set(selections),
        "Incomplete evaluated model inventory",
    )

    return (
        identity,
        metrics,
        checksum(manifest_path),
    )


def load_weekly_history(normalization_id, as_of):

    validate_identifier(normalization_id)

    manifest, tables = read_release(
        normalization_id,
        frequency="weekly",
    )

    sources, indicators = validate_relationships(
        tables
    )

    periods, _missing = validate_lineage(
        manifest,
        tables,
        sources,
        indicators,
        frequency="weekly",
    )

    validate_continuity(
        periods,
        True,
        frequency="weekly",
    )

    histories = defaultdict(dict)
    metadata = {}

    for row in tables["fact_fuel_price"]:

        period = row["observation_date"]

        if period > as_of:

            continue

        indicator = indicators[
            row["indicator_id"]
        ]

        series = indicator["source_series_id"]

        require(
            period not in histories[series],
            f"Duplicate weekly observation: {series}",
        )

        histories[series][period] = (
            row["price_usd_per_gallon"]
        )

        reference = (
            row["indicator_id"],
            row["geography_id"],
        )

        if series in metadata:

            require(
                metadata[series] == reference,
                f"Inconsistent weekly identity: {series}",
            )

        metadata[series] = reference

    require(
        bool(histories),
        "No eligible weekly observations",
    )

    origin = max(
        max(history)
        for history in histories.values()
    )

    require(
        (as_of - origin).days < 7,
        "Weekly observation release is stale",
    )

    for series, history in histories.items():

        require(
            origin in history
            and history[origin] is not None,
            f"Missing latest weekly price: {series}",
        )

        ordered = sorted(history)

        require(
            all(
                following - previous
                == timedelta(days=7)
                for previous, following in zip(
                    ordered,
                    ordered[1:],
                )
            ),
            f"Discontinuous weekly history: {series}",
        )

    return histories, metadata, origin


def load_monthly_vintage(
    normalization_id,
    as_of,
):

    validate_identifier(normalization_id)

    directory = (
        STEO_DESTINATION / normalization_id
    )

    manifest_path = directory / "manifest.json"

    manifest = json.loads(
        manifest_path.read_text(encoding="utf-8")
    )

    require(
        manifest["normalization_id"] == normalization_id
        and fingerprint(manifest["identity"])
        == normalization_id,
        "STEO normalization identity mismatch",
    )

    table = read_verified_artifact(
        directory,
        manifest,
        "fact_fuel_forecast.parquet",
    )

    eligible = [
        row
        for row in table.to_pylist()
        if row["publication_date"] <= as_of
    ]

    require(
        bool(eligible),
        "No eligible STEO publication vintage",
    )

    issue_month = max(
        row["issue_month"]
        for row in eligible
    )

    vintage = [
        row
        for row in eligible
        if row["issue_month"] == issue_month
    ]

    snapshot_ids = {
        row["source_snapshot_id"]
        for row in vintage
    }

    publication_dates = {
        row["publication_date"]
        for row in vintage
    }

    require(
        len(snapshot_ids) == 1
        and len(publication_dates) == 1,
        "Inconsistent STEO publication vintage",
    )

    snapshot_id = next(iter(snapshot_ids))
    publication_date = next(iter(publication_dates))

    snapshot, source_manifest = load_snapshot(
        snapshot_id
    )

    artifacts = [
        artifact
        for artifact in source_manifest["identity"]["artifacts"]
        if artifact["issue_month"]
        == issue_month.isoformat()
    ]

    require(
        len(artifacts) == 1,
        "STEO source workbook is unavailable",
    )

    artifact = artifacts[0]

    last_historical, histories = read_vintage_history(
        snapshot / artifact["file"],
        artifact,
    )

    published = defaultdict(dict)

    for row in vintage:

        series = row["observation_series_id"]
        target = row["target_month"]

        require(
            series in NATIONAL_SERIES,
            "Unexpected STEO fuel series",
        )

        require(
            target not in published[series],
            "Duplicate published STEO forecast",
        )

        published[series][target] = (
            row["forecast_usd_per_gallon"]
        )

    require(
        set(histories) == NATIONAL_SERIES
        and set(published) == NATIONAL_SERIES,
        "Incomplete national fuel forecast inventory",
    )

    return (
        issue_month,
        last_historical,
        publication_date,
        histories,
        published,
        checksum(manifest_path),
    )


def forecast_record(
    *,
    metric,
    as_of,
    origin,
    last_historical,
    target,
    reference,
    forecast,
    normalization_id,
    evaluation_id,
    selection_id,
    publication_date=None,
):

    require(
        forecast is not None
        and math.isfinite(forecast)
        and forecast > 0,
        "Selected forecast is unavailable or invalid",
    )

    require(
        reference is not None
        and math.isfinite(reference)
        and reference > 0,
        "Invalid historical reference price",
    )

    series = metric["source_series_id"]

    fuel_type = (
        "diesel"
        if "_EPD2D_" in series
        else "regular_gasoline"
    )

    change = forecast - reference

    return {
        "frequency": metric["frequency"],
        "source_series_id": series,
        "indicator_id": metric["indicator_id"],
        "geography_id": metric["geography_id"],
        "fuel_type": fuel_type,

        "as_of_date": as_of,
        "origin_date": origin,
        "last_historical_date": last_historical,
        "target_date": target,

        "horizon": metric["horizon"],
        "model_id": metric["model_id"],

        "reference_price_usd_per_gallon": reference,
        "forecast_usd_per_gallon": forecast,
        "price_change_usd_per_gallon": change,
        "price_change_pct": 100 * change / reference,

        "historical_evaluation_observations":
            metric["evaluation_observations"],

        "historical_mae_usd_per_gallon":
            metric["mae"],

        "historical_rmse_usd_per_gallon":
            metric["rmse"],

        "historical_bias_usd_per_gallon":
            metric["bias"],

        "historical_improvement_over_naive_pct":
            metric["improvement_over_naive_pct"],

        "point_forecast_status":
            "planning_estimate",

        "interval_evaluation_status":
            metric["interval_evaluation_status"],

        "prediction_interval_available": False,

        "normalization_id": normalization_id,
        "evaluation_id": evaluation_id,
        "selection_id": selection_id,

        "source_publication_date":
            publication_date,
    }


def generate(
    evaluation_id,
    weekly_normalization_id,
    steo_normalization_id,
    as_of,
):

    (
        evaluation,
        metrics,
        evaluation_manifest_sha,
    ) = load_evaluation(evaluation_id)

    selection_id = evaluation["selection_id"]

    histories, metadata, origin = load_weekly_history(
        weekly_normalization_id,
        as_of,
    )

    expected_weekly_series = {
        series
        for frequency, series, _horizon in metrics
        if frequency == "weekly"
    }

    require(
        set(histories) == expected_weekly_series,
        "Weekly series differ from evaluated inventory",
    )

    records = []

    print("\n===== OPERATIONAL WEEKLY FORECASTS =====")

    for series in sorted(histories):

        history = histories[series]

        candidates = weekly_candidates([
            history[period]
            for period in sorted(history)
        ])

        for horizon in DEFAULT_RECIPE.horizons_weeks:

            metric = metrics[
                ("weekly", series, horizon)
            ]

            require(
                metadata[series] == (
                    metric["indicator_id"],
                    metric["geography_id"],
                ),
                f"Evaluated weekly identity mismatch: {series}",
            )

            target = origin + timedelta(weeks=horizon)

            require(
                target > as_of,
                "Weekly forecast target is not in the future",
            )

            records.append(
                forecast_record(
                    metric=metric,
                    as_of=as_of,
                    origin=origin,
                    last_historical=origin,
                    target=target,
                    reference=history[origin],
                    forecast=candidates[horizon][
                        metric["model_id"]
                    ],
                    normalization_id=weekly_normalization_id,
                    evaluation_id=evaluation_id,
                    selection_id=selection_id,
                )
            )

        print(f"PASS: {series}")

    weekly_count = len(records)

    (
        issue_month,
        last_historical,
        publication_date,
        monthly_histories,
        published,
        steo_manifest_sha,
    ) = load_monthly_vintage(
        steo_normalization_id,
        as_of,
    )

    print("\n===== OPERATIONAL MONTHLY FORECASTS =====")

    for series in sorted(NATIONAL_SERIES):

        history = monthly_histories[series]

        candidates = monthly_candidates(
            history,
            issue_month,
            last_historical,
            published[series],
        )

        require(
            candidates is not None,
            f"Incomplete monthly history: {series}",
        )

        for horizon in DEFAULT_MONTHLY_RECIPE.horizons_months:

            metric = metrics[
                ("monthly", series, horizon)
            ]

            target = shift_month(
                issue_month,
                horizon,
            )

            require(
                target >= as_of.replace(day=1),
                "Monthly forecast target has expired",
            )

            records.append(
                forecast_record(
                    metric=metric,
                    as_of=as_of,
                    origin=issue_month,
                    last_historical=last_historical,
                    target=target,
                    reference=history[last_historical],
                    forecast=candidates[horizon][
                        metric["model_id"]
                    ],
                    normalization_id=steo_normalization_id,
                    evaluation_id=evaluation_id,
                    selection_id=selection_id,
                    publication_date=publication_date,
                )
            )

        print(f"PASS: {series}")

    keys = {
        (
            row["frequency"],
            row["source_series_id"],
            row["horizon"],
        )
        for row in records
    }

    require(
        len(keys) == len(records)
        and keys == set(metrics),
        "Operational forecast inventory mismatch",
    )

    table = pa.Table.from_pylist(
        records,
        schema=FORECAST_SCHEMA,
    )

    table.validate(full=True)

    recipe = OperationalRecipe()

    weekly_manifest = (
        ROOT
        / "processed"
        / "fuel-prices"
        / weekly_normalization_id
        / "manifest.json"
    )

    identity = {
        "contract_version": CONTRACT_VERSION,
        "partition": "operational",
        "as_of_date": as_of.isoformat(),

        "evaluation_id": evaluation_id,
        "evaluation_manifest_sha256":
            evaluation_manifest_sha,

        "selection_id": selection_id,
        "selection_manifest_sha256":
            evaluation["selection_manifest_sha256"],

        "weekly_normalization_id":
            weekly_normalization_id,

        "weekly_manifest_sha256":
            checksum(weekly_manifest),

        "steo_normalization_id":
            steo_normalization_id,

        "steo_manifest_sha256":
            steo_manifest_sha,

        "weekly_origin": origin.isoformat(),
        "monthly_issue_month": issue_month.isoformat(),

        "recipe_fingerprint": recipe.fingerprint(),
    }

    operational_id, destination = publish_tables(
        DESTINATION,
        identity,
        recipe,
        {
            "operational_forecasts": table,
        },
    )

    print("\n===== NATIONAL FUEL FORECASTS =====")

    for row in records:

        if row["source_series_id"] not in NATIONAL_SERIES:

            continue

        print(
            f"{row['fuel_type']:20s} | "
            f"{row['frequency']:7s} | "
            f"{row['target_date']} | "
            f"${row['forecast_usd_per_gallon']:.3f}/gal | "
            f"{row['model_id']}"
        )

    print("\n===== OPERATIONAL FORECAST SUMMARY =====")

    print(f"As of: {as_of}")
    print(f"Latest weekly observation: {origin}")
    print(f"Latest STEO issue: {issue_month}")
    print(f"STEO publication date: {publication_date}")
    print(f"Weekly forecasts: {weekly_count:,}")
    print(f"Monthly forecasts: {len(records) - weekly_count:,}")
    print(f"Total forecasts: {len(records):,}")
    print("Prediction intervals: Not published")
    print(f"Operational ID: {operational_id}")
    print(f"Output: {destination}")

    print("\n===== OPERATIONAL FORECAST COMPLETE =====")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Generate immutable operational fuel price forecasts"
        ),
    )

    parser.add_argument(
        "--evaluation-id",
        required=True,
    )

    parser.add_argument(
        "--weekly-normalization-id",
        required=True,
    )

    parser.add_argument(
        "--steo-normalization-id",
        required=True,
    )

    parser.add_argument(
        "--as-of",
        type=date.fromisoformat,
        required=True,
    )

    args = parser.parse_args()

    generate(
        args.evaluation_id,
        args.weekly_normalization_id,
        args.steo_normalization_id,
        args.as_of,
    )


if __name__ == "__main__":

    main()
