import argparse
import json
import tempfile

from datetime import datetime, timezone
from pathlib import Path

import requests

from source_catalog import checksum, fingerprint

from steo_archive_index import (
    ARCHIVE_INDEX_URL,
    fetch_archive_index,
    parse_issue_month,
)

from steo_fuel_workbook import read_workbook


CONTRACT_VERSION = "1.0.0"

ROOT = Path(__file__).resolve().parents[1]

OUTPUT = ROOT / "raw" / "eia" / "steo-fuel"


def write_json(path, value):

    path.write_text(
        json.dumps(
            value,
            indent=2,
            sort_keys=True,
            allow_nan=False,
        ) + "\n",
        encoding="utf-8",
    )


def download_workbook(session, entry, destination):

    with session.get(
        entry["source_uri"],
        stream=True,
        timeout=(30, 180),
    ) as response:

        response.raise_for_status()

        with destination.open("wb") as handle:

            for block in response.iter_content(
                chunk_size=1024 * 1024
            ):

                if block:
                    handle.write(block)

    if destination.stat().st_size == 0:

        raise RuntimeError(
            f"Empty workbook: {destination.name}"
        )


def inspect_workbook(path, entry):

    result = read_workbook(path)

    if result["issue_month"] != entry["issue_month"]:

        raise RuntimeError(
            f"Workbook issue month mismatch: {path.name}"
        )

    forecasts = result["forecasts"]

    if not forecasts:

        raise RuntimeError(
            f"No fuel forecasts: {path.name}"
        )

    fuels = {
        record["fuel_type"]
        for record in forecasts
    }

    if fuels != {"diesel", "regular_gasoline"}:

        raise RuntimeError(
            f"Unexpected fuel coverage: {path.name}"
        )

    return {
        **entry,
        "file": path.name,
        "bytes": path.stat().st_size,
        "sha256": checksum(path),
        "last_historical_month": (
            result["last_historical_month"]
        ),
        "modeling_completion": (
            result["modeling_completion"]
        ),
        "forecast_records": len(forecasts),
        "nowcast_records": sum(
            row["forecast_type"] == "nowcast"
            for row in forecasts
        ),
        "future_month_records": sum(
            row["forecast_type"] == "future_month"
            for row in forecasts
        ),
        "missing_forecasts": sum(
            row["forecast_usd_per_gallon"] is None
            for row in forecasts
        ),
    }


def validate_snapshot(directory, expected_identity):

    manifest_path = directory / "manifest.json"

    manifest = json.loads(
        manifest_path.read_text(encoding="utf-8")
    )

    identity = manifest["identity"]

    snapshot_id = fingerprint(identity)

    if manifest["snapshot_id"] != snapshot_id:

        raise RuntimeError(
            "Snapshot identity mismatch"
        )

    if identity != expected_identity:

        raise RuntimeError(
            "Existing snapshot content mismatch"
        )

    expected_files = {
        "manifest.json"
    }

    for artifact in identity["artifacts"]:

        filename = artifact["file"]

        expected_files.add(filename)

        path = directory / filename

        if not path.is_file():

            raise RuntimeError(
                f"Missing workbook: {filename}"
            )

        if path.stat().st_size != artifact["bytes"]:

            raise RuntimeError(
                f"Workbook size mismatch: {filename}"
            )

        if checksum(path) != artifact["sha256"]:

            raise RuntimeError(
                f"Workbook checksum mismatch: {filename}"
            )

    actual_files = {
        path.name
        for path in directory.iterdir()
    }

    if actual_files != expected_files:

        raise RuntimeError(
            "Unexpected snapshot inventory"
        )


def acquire(start, end):

    if start > end:

        raise ValueError(
            "Start month must not follow end month"
        )

    OUTPUT.mkdir(
        parents=True,
        exist_ok=True,
    )

    with requests.Session() as session:

        entries = fetch_archive_index(
            session,
            start,
            end,
        )

        if not entries:

            raise RuntimeError(
                "No STEO releases identified"
            )

        entries = sorted(
            entries,
            key=lambda entry: entry["issue_month"],
        )

        filenames = [
            entry["filename"]
            for entry in entries
        ]

        if len(set(filenames)) != len(filenames):

            raise RuntimeError(
                "Duplicate archive filenames"
            )

        with tempfile.TemporaryDirectory(
            prefix=".steo-acquisition-",
            dir=OUTPUT,
        ) as temporary:

            staging = Path(temporary) / "snapshot"

            staging.mkdir()

            artifacts = []

            for index, entry in enumerate(
                entries,
                start=1,
            ):

                filename = entry["filename"]

                if Path(filename).name != filename:

                    raise RuntimeError(
                        "Invalid archive filename"
                    )

                destination = staging / filename

                download_workbook(
                    session,
                    entry,
                    destination,
                )

                artifact = inspect_workbook(
                    destination,
                    entry,
                )

                artifacts.append(artifact)

                print(
                    f"{index:03d}/{len(entries):03d} | "
                    f"{entry['issue_month']} | "
                    f"{filename} | "
                    f"{artifact['forecast_records']} forecasts",
                    flush=True,
                )

            identity = {
                "contract_version": CONTRACT_VERSION,
                "source_name": "EIA",
                "dataset_name": (
                    "Short-Term Energy Outlook Fuel Forecasts"
                ),
                "archive_index_uri": ARCHIVE_INDEX_URL,
                "start_month": start.isoformat(),
                "end_month": end.isoformat(),
                "artifacts": artifacts,
            }

            snapshot_id = fingerprint(identity)

            manifest = {
                "snapshot_id": snapshot_id,
                "acquired_at": datetime.now(
                    timezone.utc
                ).isoformat(),
                "identity": identity,
            }

            write_json(
                staging / "manifest.json",
                manifest,
            )

            validate_snapshot(
                staging,
                identity,
            )

            destination = OUTPUT / snapshot_id

            if destination.exists():

                validate_snapshot(
                    destination,
                    identity,
                )

                print(
                    "\nIdentical STEO snapshot already exists."
                )

            else:

                staging.rename(destination)

                print(
                    "\nImmutable STEO snapshot created."
                )

    print("\n===== STEO ACQUISITION SUMMARY =====")

    print(f"Snapshot ID: {snapshot_id}")
    print(f"Monthly releases: {len(artifacts):,}")

    for field, label in [
        ("forecast_records", "Forecast records"),
        ("nowcast_records", "Nowcast records"),
        ("future_month_records", "Future-month forecasts"),
        ("missing_forecasts", "Missing forecasts"),
        ("bytes", "Source bytes"),
    ]:

        total = sum(
            artifact[field]
            for artifact in artifacts
        )

        print(f"{label}: {total:,}")

    print(f"Output: {destination}")

    print("\n===== STEO ACQUISITION COMPLETE =====")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Acquire immutable EIA STEO fuel forecast vintages"
        )
    )

    parser.add_argument(
        "--start",
        required=True,
        type=parse_issue_month,
        help="First issue month (YYYY-MM)",
    )

    parser.add_argument(
        "--end",
        required=True,
        type=parse_issue_month,
        help="Last issue month (YYYY-MM)",
    )

    args = parser.parse_args()

    acquire(
        args.start,
        args.end,
    )


if __name__ == "__main__":
    main()
