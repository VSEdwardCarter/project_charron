import argparse
import json
import math
import re
import tempfile

from collections import Counter
from datetime import date
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

from acquire_steo_forecasts import (
    CONTRACT_VERSION as ACQUISITION_VERSION,
    OUTPUT as RAW_SNAPSHOTS,
    validate_snapshot,
    write_json,
)

from source_catalog import (
    checksum,
    fingerprint,
)

from steo_fuel_workbook import (
    CONTRACT_VERSION as WORKBOOK_VERSION,
    read_workbook,
)


ROOT = Path(__file__).resolve().parents[1]

DESTINATION = ROOT / "processed" / "steo-fuel"

CONTRACT_VERSION = "1.0.0"

TABLE_NAME = "fact_fuel_forecast"

SCHEMA = pa.schema([
    pa.field("issue_month", pa.date32(), nullable=False),
    pa.field("publication_date", pa.date32(), nullable=False),
    pa.field("target_month", pa.date32(), nullable=False),
    pa.field("horizon_months", pa.int32(), nullable=False),

    pa.field("forecast_type", pa.string(), nullable=False),
    pa.field("fuel_type", pa.string(), nullable=False),
    pa.field("geographic_scope", pa.string(), nullable=False),

    pa.field("source_name", pa.string(), nullable=False),
    pa.field("source_series_id", pa.string(), nullable=False),
    pa.field("observation_series_id", pa.string(), nullable=False),

    pa.field("source_price_value", pa.float64()),
    pa.field("source_price_unit", pa.string(), nullable=False),

    pa.field("forecast_usd_per_gallon", pa.float64()),
    pa.field("currency", pa.string(), nullable=False),
    pa.field("taxes_included", pa.bool_(), nullable=False),

    pa.field("source_release_id", pa.string(), nullable=False),
    pa.field("source_snapshot_id", pa.string(), nullable=False),
    pa.field("source_file", pa.string(), nullable=False),
    pa.field("source_uri", pa.string(), nullable=False),
    pa.field("source_sha256", pa.string(), nullable=False),
    pa.field("source_sheet", pa.string(), nullable=False),
    pa.field("source_cell", pa.string(), nullable=False),

    pa.field("quality_flags", pa.list_(pa.string()), nullable=False),
])


def require(condition, message):

    if not condition:

        raise RuntimeError(message)


def load_snapshot(snapshot_id):

    require(
        re.fullmatch(r"[0-9a-f]{64}", snapshot_id),
        "Invalid STEO snapshot identifier",
    )

    snapshot = RAW_SNAPSHOTS / snapshot_id

    manifest = json.loads(
        (snapshot / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    identity = manifest["identity"]

    require(
        manifest["snapshot_id"] == snapshot_id
        and fingerprint(identity) == snapshot_id,
        "STEO snapshot identity mismatch",
    )

    require(
        identity["contract_version"] == ACQUISITION_VERSION,
        "Unsupported STEO acquisition contract",
    )

    require(
        identity["source_name"] == "EIA"
        and identity["dataset_name"]
        == "Short-Term Energy Outlook Fuel Forecasts",
        "Unexpected STEO source identity",
    )

    validate_snapshot(
        snapshot,
        identity,
    )

    return snapshot, manifest


def month_difference(start, end):

    return (
        (end.year - start.year) * 12
        + end.month
        - start.month
    )


def normalize_workbook(snapshot, snapshot_id, artifact):

    path = snapshot / artifact["file"]

    workbook = read_workbook(path)

    require(
        workbook["contract_version"] == WORKBOOK_VERSION,
        "Workbook contract version mismatch",
    )

    require(
        workbook["issue_month"] == artifact["issue_month"],
        f"Workbook issue month mismatch: {path.name}",
    )

    require(
        workbook["last_historical_month"]
        == artifact["last_historical_month"],
        f"Workbook historical boundary mismatch: {path.name}",
    )

    issue = date.fromisoformat(
        workbook["issue_month"]
    )

    publication = date.fromisoformat(
        artifact["release_date"]
    )

    require(
        issue.day == 1
        and publication.replace(day=1) == issue,
        "Invalid STEO publication month",
    )

    source_release_id = "eia_steo:" + fingerprint({
        "source_uri": artifact["source_uri"],
        "publication_date": artifact["release_date"],
        "sha256": artifact["sha256"],
    })

    forecasts = workbook["forecasts"]

    require(
        len(forecasts) == artifact["forecast_records"],
        f"Forecast count mismatch: {path.name}",
    )

    counts = Counter(
        row["forecast_type"]
        for row in forecasts
    )

    require(
        counts["nowcast"] == artifact["nowcast_records"]
        and counts["future_month"]
        == artifact["future_month_records"],
        f"Forecast classification mismatch: {path.name}",
    )

    require(
        sum(
            row["forecast_usd_per_gallon"] is None
            for row in forecasts
        ) == artifact["missing_forecasts"],
        f"Missing forecast count mismatch: {path.name}",
    )

    records = []

    for row in forecasts:

        target = date.fromisoformat(
            row["target_month"]
        )

        horizon = month_difference(
            issue,
            target,
        )

        require(
            target.day == 1 and horizon >= 0,
            "Invalid STEO forecast horizon",
        )

        expected_type = (
            "nowcast"
            if horizon == 0
            else "future_month"
        )

        require(
            row["forecast_type"] == expected_type,
            "Inconsistent STEO forecast classification",
        )

        require(
            row["geographic_scope"] == "US",
            "Unexpected STEO geographic scope",
        )

        records.append({
            "issue_month": issue,
            "publication_date": publication,
            "target_month": target,
            "horizon_months": horizon,

            "forecast_type": row["forecast_type"],
            "fuel_type": row["fuel_type"],
            "geographic_scope": row["geographic_scope"],

            "source_name": "EIA",
            "source_series_id": row["source_series_id"],
            "observation_series_id":
                row["observation_series_id"],

            "source_price_value": row["source_price_value"],
            "source_price_unit": row["source_price_unit"],

            "forecast_usd_per_gallon":
                row["forecast_usd_per_gallon"],

            "currency": "USD",
            "taxes_included": True,

            "source_release_id": source_release_id,
            "source_snapshot_id": snapshot_id,
            "source_file": artifact["file"],
            "source_uri": artifact["source_uri"],
            "source_sha256": artifact["sha256"],
            "source_sheet": row["source_sheet"],
            "source_cell": row["source_cell"],

            "quality_flags": row["quality_flags"],
        })

    return records


def validate_forecasts(table):

    require(
        table.schema.equals(SCHEMA),
        "Unexpected normalized STEO schema",
    )

    table.validate(full=True)

    require(
        table.num_rows > 0,
        "Normalized STEO table is empty",
    )

    for field in SCHEMA:

        if not field.nullable:

            require(
                table[field.name].null_count == 0,
                f"Null required field: {field.name}",
            )

    keys = set()

    coverage = {}

    for row in table.to_pylist():

        key = (
            row["issue_month"],
            row["target_month"],
            row["fuel_type"],
        )

        require(
            key not in keys,
            f"Duplicate STEO forecast: {key}",
        )

        keys.add(key)

        coverage.setdefault(
            row["issue_month"],
            {},
        ).setdefault(
            row["horizon_months"],
            set(),
        ).add(row["fuel_type"])

        original = row["source_price_value"]

        forecast = row["forecast_usd_per_gallon"]

        unit = row["source_price_unit"]

        require(
            unit in {
                "cents_per_gallon",
                "usd_per_gallon",
            },
            "Unexpected source price unit",
        )

        if original is None:

            require(
                forecast is None
                and "MISSING_FUEL_FORECAST"
                in row["quality_flags"],
                "Invalid missing forecast representation",
            )

            continue

        expected = (
            original / 100
            if unit == "cents_per_gallon"
            else original
        )

        require(
            math.isfinite(original)
            and original > 0
            and forecast is not None
            and math.isfinite(forecast)
            and forecast > 0
            and math.isclose(
                forecast,
                expected,
                rel_tol=1e-12,
            ),
            "Invalid normalized STEO fuel price",
        )

        require(
            "MISSING_FUEL_FORECAST"
            not in row["quality_flags"],
            "Unexpected missing forecast flag",
        )

    for issue, horizons in coverage.items():

        require(
            set(horizons)
            == set(range(max(horizons) + 1)),
            f"Noncontiguous forecast horizons: {issue}",
        )

        for horizon, fuels in horizons.items():

            require(
                fuels == {"diesel", "regular_gasoline"},
                f"Incomplete fuel coverage: {issue}, {horizon}",
            )


def validate_release(directory, identity, expected):

    manifest = json.loads(
        (directory / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    require(
        manifest["identity"] == identity
        and manifest["normalization_id"]
        == fingerprint(identity),
        "STEO normalization identity mismatch",
    )

    require(
        len(manifest["artifacts"]) == 1,
        "Unexpected normalization artifact inventory",
    )

    artifact = manifest["artifacts"][0]

    filename = f"{TABLE_NAME}.parquet"

    require(
        artifact["file"] == filename
        and artifact["table"] == TABLE_NAME,
        "Unexpected normalization artifact name",
    )

    require(
        {path.name for path in directory.iterdir()}
        == {filename, "manifest.json"},
        "Unexpected normalization file inventory",
    )

    path = directory / filename

    require(
        path.stat().st_size == artifact["bytes"]
        and checksum(path) == artifact["sha256"],
        "Normalization artifact integrity mismatch",
    )

    restored = pq.read_table(path)

    validate_forecasts(restored)

    require(
        restored.num_rows == artifact["records"]
        and restored.equals(expected),
        "Persisted STEO forecast content mismatch",
    )


def normalize(snapshot_id):

    snapshot, manifest = load_snapshot(
        snapshot_id
    )

    records = []

    artifacts = manifest["identity"]["artifacts"]

    for artifact in sorted(
        artifacts,
        key=lambda item: item["issue_month"],
    ):

        workbook_records = normalize_workbook(
            snapshot,
            snapshot_id,
            artifact,
        )

        records.extend(workbook_records)

        print(
            f"PASS: {artifact['file']} | "
            f"{len(workbook_records)} forecasts"
        )

    records.sort(
        key=lambda row: (
            row["issue_month"],
            row["target_month"],
            row["fuel_type"],
        )
    )

    table = pa.Table.from_pylist(
        records,
        schema=SCHEMA,
    )

    validate_forecasts(table)

    require(
        table.num_rows == sum(
            artifact["forecast_records"]
            for artifact in artifacts
        ),
        "Source and normalized forecast count mismatch",
    )

    require(
        len(set(table["issue_month"].to_pylist()))
        == len(artifacts),
        "Source and normalized issue month count mismatch",
    )

    identity = {
        "contract_version": CONTRACT_VERSION,
        "workbook_contract_version": WORKBOOK_VERSION,
        "acquisition_contract_version": ACQUISITION_VERSION,
        "source_snapshot_id": snapshot_id,
        "source_manifest_sha256": checksum(
            snapshot / "manifest.json"
        ),
    }

    normalization_id = fingerprint(identity)

    DESTINATION.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = DESTINATION / normalization_id

    if destination.exists():

        validate_release(
            destination,
            identity,
            table,
        )

        print("\nIdentical normalization already exists.")

    else:

        with tempfile.TemporaryDirectory(
            prefix=".steo-normalization-",
            dir=DESTINATION,
        ) as temporary:

            staging = Path(temporary) / "release"

            staging.mkdir()

            path = staging / f"{TABLE_NAME}.parquet"

            pq.write_table(
                table,
                path,
                compression="zstd",
            )

            release_manifest = {
                "normalization_id": normalization_id,
                "identity": identity,
                "artifacts": [{
                    "table": TABLE_NAME,
                    "file": path.name,
                    "bytes": path.stat().st_size,
                    "sha256": checksum(path),
                    "records": table.num_rows,
                }],
            }

            write_json(
                staging / "manifest.json",
                release_manifest,
            )

            validate_release(
                staging,
                identity,
                table,
            )

            staging.rename(destination)

            print("\nImmutable STEO normalization created.")

    print("\n===== STEO NORMALIZATION SUMMARY =====")

    print(f"Table: {TABLE_NAME}")
    print(f"Forecast records: {table.num_rows:,}")

    print(
        "Monthly releases:",
        len(set(table["issue_month"].to_pylist())),
    )

    print(
        "Forecast types:",
        dict(Counter(
            table["forecast_type"].to_pylist()
        )),
    )

    print(
        "Fuel types:",
        dict(Counter(
            table["fuel_type"].to_pylist()
        )),
    )

    print(
        "Source units:",
        dict(Counter(
            table["source_price_unit"].to_pylist()
        )),
    )

    print(
        "Missing forecasts:",
        table["forecast_usd_per_gallon"].null_count,
    )

    print(
        "Maximum horizon:",
        max(table["horizon_months"].to_pylist()),
        "months",
    )

    print(f"Normalization ID: {normalization_id}")

    print(f"Output: {destination}")

    print("\n===== STEO NORMALIZATION COMPLETE =====")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Normalize immutable EIA STEO fuel forecasts"
        )
    )

    parser.add_argument(
        "--snapshot-id",
        required=True,
    )

    args = parser.parse_args()

    normalize(args.snapshot_id)


if __name__ == "__main__":
    main()
