import argparse
import json
import math
import re
import tempfile

from collections import Counter, defaultdict
from datetime import timedelta
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

from acquire_fuel_prices import write_json

from fuel_forecast_models import forecast_candidates

from fuel_forecast_recipe import (
    DEFAULT_RECIPE,
    METHODOLOGY_VERSION,
)

from normalize_fuel_prices import (
    DESTINATION as NORMALIZED_RELEASES,
)

from source_catalog import checksum, fingerprint

from validate_fuel_intelligence import (
    read_release,
    validate_relationships,
    validate_lineage,
    validate_continuity,
)


ROOT = Path(__file__).resolve().parents[1]

DESTINATION = ROOT / "results" / "fuel-forecast" / "development"

ASSESSMENT_CONTRACT_VERSION = "1.0.0"

PARTITION = "development"


SERIES_FIELDS = [
    ("source_series_id", pa.string()),
    ("indicator_id", pa.string()),
    ("geography_id", pa.string()),
    ("horizon_weeks", pa.int32()),
]

ERROR_SCHEMA = pa.schema(
    SERIES_FIELDS + [
        ("model_id", pa.string()),
        ("origin_date", pa.date32()),
        ("target_date", pa.date32()),
        ("actual_price", pa.float64()),
        ("forecast_price", pa.float64()),
        ("error", pa.float64()),
    ]
)

METRIC_SCHEMA = pa.schema(
    SERIES_FIELDS + [
        ("model_id", pa.string()),
        ("observations", pa.int64()),
        ("mae", pa.float64()),
        ("rmse", pa.float64()),
        ("bias", pa.float64()),
        ("improvement_over_naive_pct", pa.float64()),
        ("rank", pa.int32()),
    ]
)

COVERAGE_SCHEMA = pa.schema(
    SERIES_FIELDS + [
        ("candidate_origins", pa.int64()),
        ("eligible_origins", pa.int64()),
        ("excluded_insufficient_history", pa.int64()),
        ("excluded_missing_origin", pa.int64()),
        ("excluded_missing_actual", pa.int64()),
        ("excluded_unavailable_forecast", pa.int64()),
    ]
)


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def load_observations(
    normalization_id,
    recipe,
    *,
    partition=PARTITION,
):

    require(
        partition in {
            "development",
            "calibration",
            "evaluation",
        },
        "Unsupported weekly backtesting partition",
    )

    _, cutoff = recipe.periods()[partition]

    require(
        re.fullmatch(r"[0-9a-f]{64}", normalization_id),
        "Invalid normalization identifier",
    )

    manifest, tables = read_release(normalization_id)

    sources, indicators = validate_relationships(tables)

    periods, _ = validate_lineage(
        manifest,
        tables,
        sources,
        indicators,
    )

    validate_continuity(periods, True)

    series = defaultdict(list)

    for row in tables["fact_fuel_price"]:

        if row["observation_date"] > cutoff:

            continue

        indicator = indicators[row["indicator_id"]]

        source_series_id = indicator["source_series_id"]

        series[source_series_id].append(row)

    require(
        set(series) == set(periods),
        "Incomplete forecasting series inventory",
    )

    return series


def backtest_series(
    series_id,
    records,
    recipe,
    *,
    partition=PARTITION,
):

    require(
        partition in {
            "development",
            "calibration",
            "evaluation",
        },
        "Unsupported weekly backtesting partition",
    )

    records = sorted(
        records,
        key=lambda row: row["observation_date"],
    )

    indicator_ids = {
        row["indicator_id"]
        for row in records
    }

    geography_ids = {
        row["geography_id"]
        for row in records
    }

    require(
        len(indicator_ids) == 1
        and len(geography_ids) == 1,
        f"Inconsistent series identity: {series_id}",
    )

    dates = [
        row["observation_date"]
        for row in records
    ]

    values = [
        row["price_usd_per_gallon"]
        for row in records
    ]

    for index in range(1, len(dates)):

        require(
            dates[index] - dates[index - 1]
            == timedelta(days=7),
            f"Noncontiguous series: {series_id}",
        )

    expected_models = {
        model["model_id"]
        for model in recipe.models()
    }

    coverage = {}

    for horizon in recipe.horizons_weeks:

        coverage[horizon] = {
            "source_series_id": series_id,
            "indicator_id": records[0]["indicator_id"],
            "geography_id": records[0]["geography_id"],
            "horizon_weeks": horizon,
            "candidate_origins": 0,
            "eligible_origins": 0,
            "excluded_insufficient_history": 0,
            "excluded_missing_origin": 0,
            "excluded_missing_actual": 0,
            "excluded_unavailable_forecast": 0,
        }

    errors = []

    start, end = recipe.periods()[partition]

    for index, origin in enumerate(dates):

        if not start <= origin <= end:

            continue

        eligible_horizons = []

        for horizon in recipe.horizons_weeks:

            target = origin + timedelta(weeks=horizon)

            if target > end:

                continue

            summary = coverage[horizon]

            summary["candidate_origins"] += 1

            if index + 1 < recipe.minimum_history_weeks:

                summary["excluded_insufficient_history"] += 1

                continue

            if values[index] is None:

                summary["excluded_missing_origin"] += 1

                continue

            target_index = index + horizon

            if (
                target_index >= len(dates)
                or dates[target_index] != target
                or values[target_index] is None
            ):

                summary["excluded_missing_actual"] += 1

                continue

            eligible_horizons.append(horizon)

        if not eligible_horizons:

            continue

        # The model receives historical values only.
        # Actual target prices are never model inputs.

        history = values[:index + 1]

        forecasts = forecast_candidates(
            history,
            horizons=eligible_horizons,
            recipe=recipe,
        )

        for horizon in eligible_horizons:

            summary = coverage[horizon]

            candidates = forecasts[horizon]

            require(
                set(candidates) == expected_models,
                "Unexpected forecast candidate inventory",
            )

            # Compare every model on the same observations.

            if any(
                prediction is None
                for prediction in candidates.values()
            ):

                summary["excluded_unavailable_forecast"] += 1

                continue

            target_index = index + horizon

            actual = float(values[target_index])

            summary["eligible_origins"] += 1

            for model_id, prediction in sorted(
                candidates.items()
            ):

                prediction = float(prediction)

                errors.append({
                    "source_series_id": series_id,
                    "indicator_id": records[0]["indicator_id"],
                    "geography_id": records[0]["geography_id"],
                    "horizon_weeks": horizon,
                    "model_id": model_id,
                    "origin_date": origin,
                    "target_date": dates[target_index],
                    "actual_price": actual,
                    "forecast_price": prediction,
                    "error": prediction - actual,
                })

    for summary in coverage.values():

        excluded = sum(
            value
            for key, value in summary.items()
            if key.startswith("excluded_")
        )

        require(
            summary["candidate_origins"]
            == summary["eligible_origins"] + excluded,
            "Unreconciled forecast origin accounting",
        )

        require(
            summary["eligible_origins"] > 0,
            f"No eligible forecasts: {series_id}",
        )

    return errors, list(coverage.values())


def calculate_metrics(
    errors,
    coverage,
    *,
    horizon_field="horizon_weeks",
):

    require(
        horizon_field in {
            "horizon_weeks",
            "horizon_months",
        },
        "Unsupported performance metric horizon field",
    )

    groups = defaultdict(list)

    for row in errors:

        key = (
            row["source_series_id"],
            row["indicator_id"],
            row["geography_id"],
            row[horizon_field],
            row["model_id"],
        )

        groups[key].append(row["error"])

    summaries = defaultdict(list)

    for key, values in groups.items():

        series_id, indicator, geography, horizon, model = key

        count = len(values)

        metrics = {
            "source_series_id": series_id,
            "indicator_id": indicator,
            "geography_id": geography,
            horizon_field: horizon,
            "model_id": model,
            "observations": count,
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

        summaries[(series_id, horizon)].append(metrics)

    coverage_lookup = {
        (
            row["source_series_id"],
            row[horizon_field],
        ): row["eligible_origins"]
        for row in coverage
    }

    result = []

    for key, candidates in sorted(summaries.items()):

        expected_count = coverage_lookup[key]

        require(
            all(
                candidate["observations"] == expected_count
                for candidate in candidates
            ),
            "Unequal model comparison cohorts",
        )

        naive = [
            candidate
            for candidate in candidates
            if candidate["model_id"] == "naive"
        ]

        require(
            len(naive) == 1,
            "Missing naive forecasting benchmark",
        )

        naive_mae = naive[0]["mae"]

        ranked = sorted(
            candidates,
            key=lambda candidate: (
                candidate["mae"],
                candidate["rmse"],
                candidate["model_id"],
            ),
        )

        for rank, candidate in enumerate(
            ranked,
            start=1,
        ):

            candidate["rank"] = rank

            candidate["improvement_over_naive_pct"] = (
                100.0 * (
                    naive_mae - candidate["mae"]
                ) / naive_mae
                if naive_mae > 0
                else None
            )

            result.append(candidate)

    return result


def validate_output(directory, identity, tables):

    manifest = json.loads(
        (directory / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    require(
        manifest["identity"] == identity,
        "Assessment identity mismatch",
    )

    require(
        manifest["assessment_id"] == fingerprint(identity),
        "Assessment identifier mismatch",
    )

    require(
        fingerprint(manifest["recipe"])
        == identity["recipe_fingerprint"],
        "Assessment recipe mismatch",
    )

    artifacts = {
        artifact["file"]: artifact
        for artifact in manifest["artifacts"]
    }

    require(
        len(manifest["artifacts"]) == len(tables)
        and set(artifacts) == set(tables),
        "Assessment artifact inventory mismatch",
    )

    require(
        {path.name for path in directory.iterdir()}
        == set(tables) | {"manifest.json"},
        "Assessment file inventory mismatch",
    )

    for name, expected in tables.items():

        path = directory / name

        artifact = artifacts[name]

        require(
            path.stat().st_size == artifact["bytes"],
            f"Assessment size mismatch: {name}",
        )

        require(
            checksum(path) == artifact["sha256"],
            f"Assessment checksum mismatch: {name}",
        )

        restored = pq.read_table(path)

        require(
            restored.num_rows == artifact["records"]
            and restored.equals(expected),
            f"Assessment record mismatch: {name}",
        )


def publish(
    normalization_id,
    recipe,
    errors,
    metrics,
    coverage,
):

    tables = {
        "forecast_errors.parquet": pa.Table.from_pylist(
            errors,
            schema=ERROR_SCHEMA,
        ),
        "forecast_metrics.parquet": pa.Table.from_pylist(
            metrics,
            schema=METRIC_SCHEMA,
        ),
        "forecast_coverage.parquet": pa.Table.from_pylist(
            coverage,
            schema=COVERAGE_SCHEMA,
        ),
    }

    for table in tables.values():

        table.validate(full=True)

    identity = {
        "assessment_contract_version":
            ASSESSMENT_CONTRACT_VERSION,
        "methodology_version": METHODOLOGY_VERSION,
        "normalization_id": normalization_id,
        "normalization_manifest_sha256": checksum(
            NORMALIZED_RELEASES
            / normalization_id
            / "manifest.json"
        ),
        "recipe_fingerprint": recipe.fingerprint(),
        "partition": PARTITION,
    }

    return publish_tables(
        DESTINATION,
        identity,
        recipe,
        tables,
    )


def publish_tables(output, identity, recipe, tables):

    for table in tables.values():

        table.validate(full=True)

    require(
        identity["recipe_fingerprint"]
        == recipe.fingerprint(),
        "Publication recipe identity mismatch",
    )

    assessment_id = fingerprint(identity)

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = output / assessment_id

    if destination.exists():

        validate_output(
            destination,
            identity,
            tables,
        )

        print("\nIdentical forecast assessment already exists.")

    else:

        with tempfile.TemporaryDirectory(
            prefix=".forecast-assessment-",
            dir=output,
        ) as temporary:

            staging = Path(temporary) / "assessment"
            staging.mkdir()

            artifacts = []

            for name, table in tables.items():

                path = staging / name

                pq.write_table(
                    table,
                    path,
                    compression="zstd",
                )

                artifacts.append({
                    "file": name,
                    "records": table.num_rows,
                    "bytes": path.stat().st_size,
                    "sha256": checksum(path),
                })

            write_json(
                staging / "manifest.json",
                {
                    "assessment_id": assessment_id,
                    "identity": identity,
                    "recipe": recipe.snapshot(),
                    "artifacts": artifacts,
                },
            )

            validate_output(
                staging,
                identity,
                tables,
            )

            staging.rename(destination)

            print("\nImmutable forecast assessment created.")

    return assessment_id, destination


def assess(normalization_id):

    recipe = DEFAULT_RECIPE

    series = load_observations(
        normalization_id,
        recipe,
    )

    errors = []
    coverage = []

    print("\n===== DEVELOPMENT FORECAST BACKTEST =====")

    for series_id, records in sorted(series.items()):

        series_errors, series_coverage = backtest_series(
            series_id,
            records,
            recipe,
        )

        errors.extend(series_errors)
        coverage.extend(series_coverage)

        print(
            f"PASS: {series_id:35s} "
            f"{len(series_errors):>8,} forecasts",
            flush=True,
        )

    metrics = calculate_metrics(errors, coverage)

    expected_cohorts = (
        len(series)
        * len(recipe.horizons_weeks)
    )

    require(
        len(coverage) == expected_cohorts,
        "Incomplete assessment coverage",
    )

    require(
        len(metrics)
        == expected_cohorts * len(recipe.models()),
        "Incomplete assessment metrics",
    )

    require(
        len(errors)
        == sum(
            row["eligible_origins"]
            for row in coverage
        ) * len(recipe.models()),
        "Incomplete forecast comparison records",
    )

    assessment_id, destination = publish(
        normalization_id,
        recipe,
        errors,
        metrics,
        coverage,
    )

    print("\n===== DEVELOPMENT MODEL RANKINGS =====")

    for horizon in recipe.horizons_weeks:

        winners = Counter(
            row["model_id"]
            for row in metrics
            if row["horizon_weeks"] == horizon
            and row["rank"] == 1
        )

        print(f"\nHorizon: {horizon} weeks")

        for model, count in winners.most_common():

            print(f"{model:35s} {count:>3d}")

    print("\n===== FORECAST ASSESSMENT SUMMARY =====")

    print(f"Series: {len(series)}")
    print(f"Models: {len(recipe.models())}")
    print(f"Horizons: {len(recipe.horizons_weeks)}")
    print(f"Forecast errors: {len(errors):,}")
    print(f"Performance metrics: {len(metrics):,}")
    print(f"Coverage records: {len(coverage):,}")
    print(f"Assessment ID: {assessment_id}")
    print(f"Output: {destination}")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Assess fuel forecasting models using "
            "development-period rolling origins"
        ),
    )

    parser.add_argument(
        "--normalization-id",
        required=True,
    )

    args = parser.parse_args()

    assess(args.normalization_id)


if __name__ == "__main__":
    main()
