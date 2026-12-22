import argparse
import json
import math
import re
import tempfile

from datetime import date, datetime
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

from acquire_fuel_prices import (
    CONTRACT_VERSION as ACQUISITION_VERSION,
    DESTINATION as RAW_SNAPSHOTS,
    MONTHLY_DESTINATION as MONTHLY_RAW_SNAPSHOTS,
    ENDPOINT,
    validate_observation,
    verify_existing_snapshot,
    write_json,
)

from analytical_model import (
    MODEL_VERSION,
    get_schema,
    validate_table,
)

from indicator_dimension import (
    add_indicator,
    indicator_id,
)

from normalize_market_indicators import measurement_flags

from reference_dimensions import (
    add_geography,
    geography_id,
    normalize_eia,
)

from source_catalog import (
    build_source,
    checksum,
    fingerprint,
)


ROOT = Path(__file__).resolve().parents[1]

DESTINATION = ROOT / "processed" / "fuel-prices"

MONTHLY_DESTINATION = (
    ROOT / "processed" / "fuel-prices-monthly"
)

CONTRACT_VERSION = "1.0.0"

STATE_NAMES = {
    "SCO": ("Colorado", "CO"),
    "SFL": ("Florida", "FL"),
    "SMA": ("Massachusetts", "MA"),
    "SMN": ("Minnesota", "MN"),
    "SNY": ("New York", "NY"),
    "SOH": ("Ohio", "OH"),
    "STX": ("Texas", "TX"),
    "SWA": ("Washington", "WA"),
}

CITY_NAMES = {
    "Y05LA": "Los Angeles",
    "Y05SF": "San Francisco",
    "Y35NY": "New York City",
    "Y44HO": "Houston",
    "Y48SE": "Seattle",
    "YBOS": "Boston",
    "YCLE": "Cleveland",
    "YDEN": "Denver",
    "YMIA": "Miami",
    "YORD": "Chicago",
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def load_snapshot(snapshot_id, *, frequency="weekly"):

    require(
        frequency in {"weekly", "monthly"},
        "Unsupported normalization frequency",
    )

    require(
        re.fullmatch(r"[0-9a-f]{64}", snapshot_id),
        "Invalid snapshot identifier",
    )

    raw_root = (
        MONTHLY_RAW_SNAPSHOTS
        if frequency == "monthly"
        else RAW_SNAPSHOTS
    )

    snapshot = raw_root / snapshot_id

    manifest = json.loads(
        (snapshot / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    identity = manifest["identity"]

    require(
        identity["contract_version"] == ACQUISITION_VERSION,
        "Unsupported acquisition contract version",
    )

    require(
        identity["source"] == "EIA"
        and identity["endpoint"] == ENDPOINT
        and identity["frequency"] == frequency,
        "Unsupported fuel source identity",
    )

    verify_existing_snapshot(snapshot, identity)

    return snapshot, manifest


def build_source_release(snapshot, manifest):

    acquired_at = datetime.fromisoformat(
        manifest["acquired_at"]
    )

    raw_relative = snapshot.relative_to(ROOT / "raw")

    artifacts = manifest["identity"]["artifacts"]

    selection = {
        "source_name": "EIA",
        "dataset_name": (
            manifest["identity"]["frequency"].capitalize()
            + " Retail Gasoline and Diesel Prices"
        ),
        "source_version": None,
        "source_uri": ENDPOINT,
        "acquisition": acquired_at.strftime(
            "%Y%m%dT%H%M%SZ"
        ),
        "manifest": str(
            raw_relative / "manifest.json"
        ),
        "files": [
            str(raw_relative / artifact["file"])
            for artifact in artifacts
        ],
        "expected_checksums": {
            artifact["file"]: artifact["sha256"]
            for artifact in artifacts
        },
    }

    record, _ = build_source(
        "eia_fuel_prices",
        selection,
    )

    record["acquired_at"] = acquired_at

    return record


def build_geographies():

    registry = {}

    national_id = add_geography(
        registry,
        system="COUNTRY",
        code="US",
        name="United States",
        geography_type="country",
        country_code="US",
    )

    # Preserve the established EIA regional identities.

    normalize_eia(registry, national_id)

    for code, (name, state) in STATE_NAMES.items():

        add_geography(
            registry,
            system="EIA_REGION",
            code=code,
            name=name,
            geography_type="fuel_price_state",
            country_code="US",
            state_code=state,
            parent_id=national_id,
        )

    # Do not infer metropolitan survey boundaries.

    for code, name in CITY_NAMES.items():

        add_geography(
            registry,
            system="EIA_REGION",
            code=code,
            name=name,
            geography_type="fuel_price_metro",
            country_code="US",
            parent_id=national_id,
        )

    return registry, national_id


def normalize_observations(
    snapshot,
    manifest,
    source,
    geographies,
    national_id,
):

    identity = manifest["identity"]

    frequency = identity["frequency"]

    require(
        frequency in {"weekly", "monthly"},
        "Unsupported source observation frequency",
    )

    start = date.fromisoformat(
        identity["requested_start"]
    )

    end = date.fromisoformat(
        identity["requested_end"]
    )

    indicators = {}
    records = []

    previous_key = None

    for artifact in identity["artifacts"]:

        path = snapshot / artifact["file"]

        page = json.loads(
            path.read_text(encoding="utf-8")
        )

        require(
            page["offset"] == len(records),
            "Unexpected source page offset",
        )

        require(
            page["total"] == identity["observations"],
            "Unexpected source observation total",
        )

        require(
            len(page["data"]) == artifact["observations"],
            "Unexpected source page size",
        )

        for row_number, row in enumerate(
            page["data"],
            start=1,
        ):

            period, series, missing = (
                validate_observation(
                    row,
                    start,
                    end,
                    frequency=frequency,
                )
            )

            observation_key = (period, series)

            require(
                previous_key is None
                or observation_key > previous_key,
                "Duplicate or unordered observation",
            )

            previous_key = observation_key

            area = row["duoarea"]

            region_id = (
                national_id
                if area == "NUS"
                else geography_id("EIA_REGION", area)
            )

            require(
                region_id in geographies,
                "Unregistered fuel geography",
            )

            product = row["product"]

            description = (
                "Official on-highway diesel retail price "
                "for the reported geographic region."
                if product == "EPD2D"
                else
                "Official regular gasoline retail price "
                "for the reported geographic region."
            )

            name = str(
                row["series-description"]
            ).strip()

            require(
                bool(name),
                "Missing fuel series description",
            )

            add_indicator(
                indicators,
                source="EIA",
                series_id=series,
                name=name,
                description=description,
                measurement_type="fuel_price",
                unit="usd_per_gallon",
                frequency=frequency,
                seasonally_adjusted=False,
                aggregation_rule="nonadditive",
            )

            value = (
                None
                if missing
                else float(row["value"])
            )

            require(
                value is None
                or (
                    math.isfinite(value)
                    and value > 0
                ),
                "Invalid normalized fuel price",
            )

            records.append({
                "observation_date": period,
                "frequency": frequency,
                "geography_id": region_id,
                "indicator_id": indicator_id(
                    "EIA",
                    series,
                    frequency,
                ),
                "price_usd_per_gallon": value,
                "source_release_id":
                    source["source_release_id"],
                "source_file": str(
                    path.relative_to(ROOT)
                ),
                "source_partition": "data",
                "source_rows": [row_number],
                "quality_flags": measurement_flags(
                    value,
                    "FUEL_PRICE",
                    zero_is_valid=False,
                ),
            })

    require(
        len(records) == identity["observations"],
        "Normalized observation count mismatch",
    )

    missing_prices = sum(
        record["price_usd_per_gallon"] is None
        for record in records
    )

    require(
        missing_prices == manifest["missing_prices"],
        "Missing fuel price count mismatch",
    )

    require(
        len(indicators) == manifest["observed_series"],
        "Normalized indicator count mismatch",
    )

    return indicators, records


def make_table(name, records):

    table = pa.Table.from_pylist(
        records,
        schema=get_schema(name),
    )

    validate_table(name, table)

    return table


def validate_release(directory, identity, tables):

    manifest = json.loads(
        (directory / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    require(
        manifest["identity"] == identity,
        "Normalization identity mismatch",
    )

    require(
        manifest["normalization_id"]
        == fingerprint(identity),
        "Normalization identifier mismatch",
    )

    artifacts = {
        artifact["table"]: artifact
        for artifact in manifest["artifacts"]
    }

    require(
        len(manifest["artifacts"]) == len(tables)
        and set(artifacts) == set(tables),
        "Normalization table inventory mismatch",
    )

    expected_files = {
        f"{name}.parquet"
        for name in tables
    } | {"manifest.json"}

    require(
        {path.name for path in directory.iterdir()}
        == expected_files,
        "Normalization file inventory mismatch",
    )

    for name, expected in tables.items():

        artifact = artifacts[name]

        require(
            artifact["file"] == f"{name}.parquet",
            "Normalization artifact name mismatch",
        )

        path = directory / artifact["file"]

        require(
            path.stat().st_size == artifact["bytes"],
            "Normalization artifact size mismatch",
        )

        require(
            checksum(path) == artifact["sha256"],
            "Normalization artifact checksum mismatch",
        )

        restored = pq.read_table(path)

        validate_table(name, restored)

        require(
            restored.num_rows == artifact["records"],
            "Normalization artifact record count mismatch",
        )

        require(
            restored.equals(expected),
            f"Normalization table mismatch: {name}",
        )


def normalize(snapshot_id, *, frequency="weekly"):

    snapshot, manifest = load_snapshot(
        snapshot_id,
        frequency=frequency,
    )

    source = build_source_release(
        snapshot,
        manifest,
    )

    geographies, national_id = build_geographies()

    indicators, observations = normalize_observations(
        snapshot,
        manifest,
        source,
        geographies,
        national_id,
    )

    source["coverage_start"] = min(
        row["observation_date"]
        for row in observations
    )

    source["coverage_end"] = max(
        row["observation_date"]
        for row in observations
    )

    tables = {
        "dim_source_release": make_table(
            "dim_source_release",
            [source],
        ),
        "dim_geography": make_table(
            "dim_geography",
            [
                geographies[key]
                for key in sorted(geographies)
            ],
        ),
        "dim_indicator": make_table(
            "dim_indicator",
            [
                indicators[key]
                for key in sorted(indicators)
            ],
        ),
        "fact_fuel_price": make_table(
            "fact_fuel_price",
            observations,
        ),
    }

    identity = {
        "contract_version": CONTRACT_VERSION,
        "analytical_model_version": MODEL_VERSION,
        "source_snapshot_id": snapshot_id,
        "source_manifest_sha256": checksum(
            snapshot / "manifest.json"
        ),
    }

    normalization_id = fingerprint(identity)

    output = (
        MONTHLY_DESTINATION
        if frequency == "monthly"
        else DESTINATION
    )

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = output / normalization_id

    if destination.exists():

        validate_release(
            destination,
            identity,
            tables,
        )

        print("\nIdentical normalization already exists.")

    else:

        with tempfile.TemporaryDirectory(
            prefix=".fuel-normalization-",
            dir=output,
        ) as temporary:

            staging = Path(temporary) / "release"
            staging.mkdir()

            artifacts = []

            for name, table in tables.items():

                path = staging / f"{name}.parquet"

                pq.write_table(
                    table,
                    path,
                    compression="zstd",
                )

                artifacts.append({
                    "table": name,
                    "file": path.name,
                    "bytes": path.stat().st_size,
                    "sha256": checksum(path),
                    "records": table.num_rows,
                })

            release_manifest = {
                "normalization_id": normalization_id,
                "identity": identity,
                "source_release_id":
                    source["source_release_id"],
                "artifacts": artifacts,
            }

            write_json(
                staging / "manifest.json",
                release_manifest,
            )

            validate_release(
                staging,
                identity,
                tables,
            )

            staging.rename(destination)

            print("\nImmutable normalized release created.")

    print("\n===== FUEL NORMALIZATION SUMMARY =====")

    for name, table in tables.items():

        print(
            f"{name:25s} {table.num_rows:>10,}"
        )

    print(
        "Missing prices:",
        tables["fact_fuel_price"]
        ["price_usd_per_gallon"].null_count,
    )

    print(f"Normalization ID: {normalization_id}")
    print(f"Output: {destination}")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Normalize an immutable EIA fuel price snapshot"
        ),
    )

    parser.add_argument(
        "--snapshot-id",
        required=True,
    )

    parser.add_argument(
        "--frequency",
        choices=["weekly", "monthly"],
        default="weekly",
        help="Reporting frequency; defaults to weekly.",
    )

    args = parser.parse_args()

    normalize(
        args.snapshot_id,
        frequency=args.frequency,
    )


if __name__ == "__main__":
    main()
