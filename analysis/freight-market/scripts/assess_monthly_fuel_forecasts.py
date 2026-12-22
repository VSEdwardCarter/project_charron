import argparse
import json
import re

from collections import defaultdict
from datetime import date
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

from openpyxl import load_workbook

from acquire_fuel_prices import MONTHLY_SERIES

from assess_fuel_forecasts import (
    calculate_metrics,
    publish_tables,
)

from monthly_fuel_forecast_models import forecast_candidates

from monthly_fuel_forecast_recipe import (
    DEFAULT_MONTHLY_RECIPE,
    METHODOLOGY_VERSION,
    month_difference,
    shift_month,
)

from normalize_fuel_prices import (
    MONTHLY_DESTINATION as ACTUAL_RELEASES,
)

from normalize_steo_forecasts import (
    CONTRACT_VERSION as STEO_CONTRACT_VERSION,
    DESTINATION as STEO_RELEASES,
    load_snapshot,
    normalize_workbook,
    validate_release,
)

from reference_dimensions import geography_id

from source_catalog import checksum, fingerprint

from steo_fuel_workbook import (
    CONTRACT_VERSION as WORKBOOK_VERSION,
    FUEL_SERIES,
    find_fuel_rows,
    normalize_price,
    parse_month,
    read_periods,
)

from validate_fuel_intelligence import (
    read_release,
    validate_continuity,
    validate_lineage,
    validate_relationships,
)


ROOT = Path(__file__).resolve().parents[1]

DESTINATION = (
    ROOT
    / "results"
    / "fuel-forecast"
    / "monthly"
    / "development"
)

ASSESSMENT_CONTRACT_VERSION = "1.0.0"

PARTITION = "development"


SERIES_FIELDS = [
    ("source_series_id", pa.string()),
    ("indicator_id", pa.string()),
    ("geography_id", pa.string()),
    ("horizon_months", pa.int32()),
]


ERROR_SCHEMA = pa.schema(
    SERIES_FIELDS + [
        ("model_id", pa.string()),
        ("issue_month", pa.date32()),
        ("publication_date", pa.date32()),
        ("target_month", pa.date32()),
        ("last_historical_month", pa.date32()),
        ("history_start_month", pa.date32()),
        ("statistical_lead_months", pa.int32()),
        ("steo_source_release_id", pa.string()),
        ("steo_source_file", pa.string()),
        ("steo_source_sha256", pa.string()),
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
        ("excluded_missing_actual", pa.int64()),
        ("excluded_unavailable_forecast", pa.int64()),
    ]
)


def require(condition, message):

    if not condition:

        raise RuntimeError(message)


def months_between(start, end):

    current = start

    while current <= end:

        yield current

        current = shift_month(current, 1)


def load_actuals(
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
        "Unsupported monthly backtesting partition",
    )

    manifest, tables = read_release(
        normalization_id,
        frequency="monthly",
    )

    sources, indicators = validate_relationships(
        tables
    )

    periods, _ = validate_lineage(
        manifest,
        tables,
        sources,
        indicators,
        frequency="monthly",
    )

    validate_continuity(
        periods,
        True,
        frequency="monthly",
    )

    start, end = recipe.periods()[partition]

    national_id = geography_id("COUNTRY", "US")

    actuals = defaultdict(dict)

    metadata = {}

    for row in tables["fact_fuel_price"]:

        period = row["observation_date"]

        if not start <= period <= end:

            continue

        require(
            row["geography_id"] == national_id,
            "Non-national monthly actual observation",
        )

        indicator = indicators[row["indicator_id"]]

        series = indicator["source_series_id"]

        require(
            series in MONTHLY_SERIES,
            "Unexpected monthly actual series",
        )

        require(
            period not in actuals[series],
            "Duplicate monthly actual observation",
        )

        actuals[series][period] = (
            row["price_usd_per_gallon"]
        )

        metadata[series] = {
            "source_series_id": series,
            "indicator_id": row["indicator_id"],
            "geography_id": row["geography_id"],
        }

    expected_months = set(
        months_between(start, end)
    )

    require(
        set(actuals) == set(MONTHLY_SERIES),
        "Incomplete monthly actual series inventory",
    )

    for series, records in actuals.items():

        require(
            set(records) == expected_months,
            f"Incomplete {partition} actuals: {series}",
        )

    return actuals, metadata


def load_steo(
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
        "Unsupported monthly backtesting partition",
    )

    require(
        re.fullmatch(r"[0-9a-f]{64}", normalization_id),
        "Invalid STEO normalization identifier",
    )

    directory = STEO_RELEASES / normalization_id

    manifest = json.loads(
        (directory / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    identity = manifest["identity"]

    require(
        fingerprint(identity) == normalization_id
        and manifest["normalization_id"]
        == normalization_id,
        "STEO normalization identity mismatch",
    )

    require(
        identity["contract_version"]
        == STEO_CONTRACT_VERSION
        and identity["workbook_contract_version"]
        == WORKBOOK_VERSION,
        "Unsupported STEO normalization contract",
    )

    snapshot_id = identity["source_snapshot_id"]

    snapshot, source_manifest = load_snapshot(
        snapshot_id
    )

    require(
        checksum(snapshot / "manifest.json")
        == identity["source_manifest_sha256"],
        "STEO source manifest checksum mismatch",
    )

    table = pq.read_table(
        directory / "fact_fuel_forecast.parquet"
    )

    validate_release(
        directory,
        identity,
        table,
    )

    start, end = recipe.periods()[partition]

    forecasts = defaultdict(list)

    for row in table.to_pylist():

        if start <= row["issue_month"] <= end:

            forecasts[row["issue_month"]].append(row)

    artifacts = {}

    for artifact in source_manifest["identity"]["artifacts"]:

        issue = date.fromisoformat(
            artifact["issue_month"]
        )

        if not start <= issue <= end:

            continue

        require(
            issue not in artifacts,
            f"Duplicate {partition} source vintage",
        )

        artifacts[issue] = artifact

    expected_issues = set(
        months_between(start, end)
    )

    require(
        set(forecasts)
        == set(artifacts)
        == expected_issues,
        f"Incomplete STEO {partition} vintage coverage",
    )

    return (
        snapshot,
        snapshot_id,
        artifacts,
        forecasts,
    )


def read_vintage_history(path, artifact):

    workbook = load_workbook(
        path,
        data_only=True,
    )

    try:

        dates = workbook["Dates"]

        prices = workbook["2tab"]

        last_historical = parse_month(
            dates["D7"].value
        )

        require(
            last_historical.isoformat()
            == artifact["last_historical_month"],
            "Historical vintage boundary mismatch",
        )

        periods = read_periods(
            dates,
            prices,
            last_historical,
        )

        historical = [
            entry
            for entry in periods
            if entry["historical"]
        ]

        require(
            bool(historical)
            and historical[-1]["period"] == last_historical,
            "Incomplete vintage historical coverage",
        )

        histories = {}

        for code, row_number in find_fuel_rows(
            prices
        ).items():

            canonical_code = code.removesuffix("_$")

            series = FUEL_SERIES[canonical_code][
                "observation_series_id"
            ]

            unit = (
                "usd_per_gallon"
                if code.endswith("_$")
                else "cents_per_gallon"
            )

            values = {}

            for entry in historical:

                _, _, value = normalize_price(
                    prices.cell(
                        row_number,
                        entry["column"],
                    ).value,
                    unit,
                )

                values[entry["period"]] = value

            require(
                series not in histories,
                "Duplicate historical fuel series",
            )

            histories[series] = values

        require(
            set(histories) == set(MONTHLY_SERIES),
            "Incomplete vintage fuel history",
        )

        return last_historical, histories

    finally:

        workbook.close()


def initialize_coverage(metadata, recipe):

    coverage = {}

    for series, fields in sorted(
        metadata.items()
    ):

        for horizon in recipe.horizons_months:

            coverage[(series, horizon)] = {
                **fields,
                "horizon_months": horizon,
                "candidate_origins": 0,
                "eligible_origins": 0,
                "excluded_insufficient_history": 0,
                "excluded_missing_actual": 0,
                "excluded_unavailable_forecast": 0,
            }

    return coverage


def backtest(
    actuals,
    metadata,
    snapshot,
    snapshot_id,
    artifacts,
    forecasts,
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
        "Unsupported monthly backtesting partition",
    )

    _, end = recipe.periods()[partition]

    coverage = initialize_coverage(
        metadata,
        recipe,
    )

    errors = []

    expected_models = {
        model["model_id"]
        for model in recipe.models()
    }

    for issue, artifact in sorted(
        artifacts.items()
    ):

        # Independently reconcile each development vintage
        # against its original immutable source workbook.

        reconstructed = normalize_workbook(
            snapshot,
            snapshot_id,
            artifact,
        )

        sort_key = lambda row: (
            row["target_month"],
            row["fuel_type"],
        )

        require(
            sorted(reconstructed, key=sort_key)
            == sorted(forecasts[issue], key=sort_key),
            f"STEO source lineage mismatch: {issue}",
        )

        last_historical, histories = read_vintage_history(
            snapshot / artifact["file"],
            artifact,
        )

        publication = date.fromisoformat(
            artifact["release_date"]
        )

        require(
            last_historical < issue <= publication,
            "Invalid forecast publication boundary",
        )

        eligible_horizons = [
            horizon
            for horizon in recipe.horizons_months
            if shift_month(issue, horizon) <= end
        ]

        if not eligible_horizons:

            continue

        published = defaultdict(dict)

        for row in forecasts[issue]:

            if row["forecast_type"] != "future_month":

                continue

            target = row["target_month"]

            if target > end:

                continue

            series = row["observation_series_id"]

            require(
                target not in published[series],
                "Duplicate published STEO forecast",
            )

            published[series][target] = row

        for series, fields in sorted(
            metadata.items()
        ):

            candidates = forecast_candidates(
                histories[series],
                issue,
                last_historical,
                {
                    target: row["forecast_usd_per_gallon"]
                    for target, row in published[series].items()
                },
                horizons=eligible_horizons,
                recipe=recipe,
            )

            for horizon in eligible_horizons:

                summary = coverage[(series, horizon)]

                summary["candidate_origins"] += 1

                target = shift_month(
                    issue,
                    horizon,
                )

                actual = actuals[series].get(target)

                if candidates is None:

                    summary[
                        "excluded_insufficient_history"
                    ] += 1

                    continue

                if actual is None:

                    summary[
                        "excluded_missing_actual"
                    ] += 1

                    continue

                predictions = candidates[horizon]

                require(
                    set(predictions) == expected_models,
                    "Incomplete monthly model inventory",
                )

                if any(
                    value is None
                    for value in predictions.values()
                ):

                    summary[
                        "excluded_unavailable_forecast"
                    ] += 1

                    continue

                steo = published[series][target]

                summary["eligible_origins"] += 1

                for model, prediction in sorted(
                    predictions.items()
                ):

                    errors.append({
                        **fields,
                        "horizon_months": horizon,
                        "model_id": model,
                        "issue_month": issue,
                        "publication_date": publication,
                        "target_month": target,
                        "last_historical_month":
                            last_historical,
                        "history_start_month": shift_month(
                            last_historical,
                            1 - recipe.history_months,
                        ),
                        "statistical_lead_months":
                            month_difference(
                                last_historical,
                                target,
                            ),
                        "steo_source_release_id":
                            steo["source_release_id"],
                        "steo_source_file":
                            steo["source_file"],
                        "steo_source_sha256":
                            steo["source_sha256"],
                        "actual_price": actual,
                        "forecast_price": prediction,
                        "error": prediction - actual,
                    })

        print(
            f"PASS: {issue} | "
            f"{len(eligible_horizons)} eligible target horizons"
        )

    expected_origins = recipe.expected_comparison_origins(
        partition
    )

    coverage_records = list(
        coverage.values()
    )

    for row in coverage_records:

        require(
            row["candidate_origins"]
            == expected_origins[row["horizon_months"]],
            "Unexpected candidate origin coverage",
        )

        accounted = (
            row["eligible_origins"]
            + row["excluded_insufficient_history"]
            + row["excluded_missing_actual"]
            + row["excluded_unavailable_forecast"]
        )

        require(
            accounted == row["candidate_origins"],
            "Unreconciled comparison coverage",
        )

        require(
            row["eligible_origins"] > 0,
            "No eligible monthly model comparisons",
        )

    expected_errors = sum(
        row["eligible_origins"]
        for row in coverage_records
    ) * len(expected_models)

    require(
        len(errors) == expected_errors,
        "Monthly forecast error count mismatch",
    )

    keys = {
        (
            row["source_series_id"],
            row["issue_month"],
            row["target_month"],
            row["model_id"],
        )
        for row in errors
    }

    require(
        len(keys) == len(errors),
        "Duplicate monthly forecast errors",
    )

    return errors, coverage_records


def assess(
    actual_normalization_id,
    steo_normalization_id,
):

    recipe = DEFAULT_MONTHLY_RECIPE

    actuals, metadata = load_actuals(
        actual_normalization_id,
        recipe,
    )

    (
        snapshot,
        snapshot_id,
        artifacts,
        forecasts,
    ) = load_steo(
        steo_normalization_id,
        recipe,
    )

    print("\n===== MONTHLY DEVELOPMENT FORECAST BACKTEST =====")

    errors, coverage = backtest(
        actuals,
        metadata,
        snapshot,
        snapshot_id,
        artifacts,
        forecasts,
        recipe,
    )

    metrics = calculate_metrics(
        errors,
        coverage,
        horizon_field="horizon_months",
    )

    require(
        len(metrics)
        == len(coverage) * len(recipe.models()),
        "Incomplete monthly performance metric inventory",
    )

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

    identity = {
        "assessment_contract_version":
            ASSESSMENT_CONTRACT_VERSION,

        "methodology_version":
            METHODOLOGY_VERSION,

        "actual_normalization_id":
            actual_normalization_id,

        "actual_manifest_sha256": checksum(
            ACTUAL_RELEASES
            / actual_normalization_id
            / "manifest.json"
        ),

        "steo_normalization_id":
            steo_normalization_id,

        "steo_normalization_manifest_sha256": checksum(
            STEO_RELEASES
            / steo_normalization_id
            / "manifest.json"
        ),

        "steo_snapshot_id": snapshot_id,

        "steo_source_manifest_sha256": checksum(
            snapshot / "manifest.json"
        ),

        "recipe_fingerprint":
            recipe.fingerprint(),

        "frequency": "monthly",

        "partition": PARTITION,
    }

    assessment_id, destination = publish_tables(
        DESTINATION,
        identity,
        recipe,
        tables,
    )

    print("\n===== MONTHLY DEVELOPMENT MODEL WINNERS =====")

    for row in metrics:

        if row["rank"] != 1:

            continue

        print(
            f"{row['source_series_id']:30s} | "
            f"{row['horizon_months']:2d} months | "
            f"{row['model_id']:30s} | "
            f"MAE: {row['mae']:.4f}"
        )

    print("\n===== MONTHLY FORECAST ASSESSMENT SUMMARY =====")

    print(f"Series: {len(metadata)}")
    print(f"Models: {len(recipe.models())}")
    print(f"Horizons: {len(recipe.horizons_months)}")
    print(f"Forecast errors: {len(errors):,}")
    print(f"Performance metrics: {len(metrics):,}")
    print(f"Coverage records: {len(coverage):,}")
    print(f"Assessment ID: {assessment_id}")
    print(f"Output: {destination}")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Assess monthly statistical and STEO fuel forecasts "
            "using development-period publication vintages"
        )
    )

    parser.add_argument(
        "--actual-normalization-id",
        required=True,
    )

    parser.add_argument(
        "--steo-normalization-id",
        required=True,
    )

    args = parser.parse_args()

    assess(
        args.actual_normalization_id,
        args.steo_normalization_id,
    )


if __name__ == "__main__":
    main()
