import hashlib
import json
import tempfile

from datetime import datetime, timezone
from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq

from analytical_model import (
    MODEL_VERSION,
    get_schema,
    validate_table,
)


ROOT = Path(__file__).resolve().parents[1]
RAW = ROOT / "raw"
PROCESSED = ROOT / "processed"


USDA_RELEASE = "usda/20261221T031228Z"

BORDER_RELEASE = (
    "bts/border-crossings/20261221T032732Z"
)

TRANSPORTATION_RELEASE = (
    "bts/monthly-transportation/20261221T033348Z"
)

BLS_RELEASE = (
    "bls/trucking-ppi/20261221T033927Z"
)


SOURCE_SELECTION = {
    "usda_volumes": {
        "source_name": "USDA",
        "dataset_name": "Refrigerated Truck Volumes",
        "source_uri": (
            "https://agtransport.usda.gov/resource/rfpn-7etz"
        ),
        "source_version": None,
        "acquisition": "20261221T031228Z",
        "manifest": f"{USDA_RELEASE}/manifest.json",
        "files": [
            f"{USDA_RELEASE}/volumes_{year}.csv"
            for year in range(2020, 2027)
        ],
    },

    "usda_rates": {
        "source_name": "USDA",
        "dataset_name": (
            "Refrigerated Truck Rates and Availability"
        ),
        "source_uri": (
            "https://agtransport.usda.gov/resource/acar-e3r8"
        ),
        "source_version": None,
        "acquisition": "20261221T031228Z",
        "manifest": f"{USDA_RELEASE}/manifest.json",
        "files": [
            f"{USDA_RELEASE}/rates_availability_{year}.csv"
            for year in range(2020, 2027)
        ],
    },

    "faf5": {
        "source_name": "BTS",
        "dataset_name": "Freight Analysis Framework",
        "source_version": "5.7.1",
        "source_uri": (
            "https://faf.ornl.gov/faf5/data/download_files/"
            "FAF5.7.1_2018-2024.zip"
        ),
        "acquisition": None,
        "manifest": None,
        "files": [
            "faf/FAF5.7.1_2018-2024.zip",
        ],
        "expected_checksums": {
            "FAF5.7.1_2018-2024.zip": (
                "803036bb693a81fdf3e2c4a6d561feb71"
                "b102470c1602e9b35e3094e79485b71"
            ),
        },
    },

    "faf6": {
        "source_name": "BTS",
        "dataset_name": "Freight Analysis Framework",
        "source_version": "6.0",
        "source_uri": (
            "https://faf.ornl.gov/faf6/data/Download_Files/"
            "ZIP/FAF6.0.zip"
        ),
        "acquisition": None,
        "manifest": None,
        "files": [
            "faf/FAF6.0.zip",
        ],
        "expected_checksums": {
            "FAF6.0.zip": (
                "5322ca3ac1b1fd07d522bc00382a90c472"
                "61f80a3af52a4f6bcfbc7a6a503e29"
            ),
        },
    },

    "bts_border": {
        "source_name": "BTS",
        "dataset_name": "Border Crossing Entry Data",
        "source_version": None,
        "source_uri": (
            "https://data.bts.gov/resource/keg4-3bc2"
        ),
        "acquisition": "20261221T032732Z",
        "manifest": f"{BORDER_RELEASE}/manifest.json",
        "files": [
            f"{BORDER_RELEASE}/border_crossings.csv",
        ],
    },

    "bts_transportation": {
        "source_name": "BTS",
        "dataset_name": "Monthly Transportation Statistics",
        "source_version": None,
        "source_uri": (
            "https://data.bts.gov/resource/crem-w557"
        ),
        "acquisition": "20261221T033348Z",
        "manifest": (
            f"{TRANSPORTATION_RELEASE}/manifest.json"
        ),
        "files": [
            (
                f"{TRANSPORTATION_RELEASE}/"
                "monthly_transportation.csv"
            ),
        ],
        "metadata": [
            f"{TRANSPORTATION_RELEASE}/metadata.json",
        ],
    },

    "eia_diesel": {
        "source_name": "EIA",
        "dataset_name": "On-Highway Diesel Fuel Prices",
        "source_version": None,
        "source_uri": (
            "https://www.eia.gov/petroleum/gasdiesel/"
            "xls/psw18vwall.xls"
        ),
        "acquisition": None,
        "manifest": None,
        "files": [
            "eia/diesel/diesel_history.xls",
        ],
        "expected_checksums": {
            "diesel_history.xls": (
                "7a8a3c0a7689e754de8656b268526bcc10"
                "c6efc1418792f34d196aab3a446d81"
            ),
        },
    },

    "bls_trucking_ppi": {
        "source_name": "BLS",
        "dataset_name": "Trucking Producer Price Indices",
        "source_version": None,
        "source_uri": (
            "https://api.bls.gov/publicAPI/v1/"
            "timeseries/data/"
        ),
        "acquisition": "20261221T033927Z",
        "manifest": f"{BLS_RELEASE}/manifest.json",
        "files": [
            f"{BLS_RELEASE}/trucking_ppi.json",
        ],
    },
}


def checksum(path):

    digest = hashlib.sha256()

    with path.open("rb") as handle:

        for block in iter(
            lambda: handle.read(1024 * 1024),
            b"",
        ):

            digest.update(block)

    return digest.hexdigest()


def fingerprint(value):

    encoded = json.dumps(
        value,
        sort_keys=True,
        separators=(",", ":"),
    ).encode("utf-8")

    return hashlib.sha256(encoded).hexdigest()


def inspect_file(relative_path, role):

    path = RAW / relative_path

    if not path.is_file():

        raise FileNotFoundError(path)

    if path.stat().st_size == 0:

        raise RuntimeError(f"Empty file: {path}")

    return {
        "path": str(path.relative_to(ROOT)),
        "role": role,
        "bytes": path.stat().st_size,
        "sha256": checksum(path),
    }


def acquired_at(selection):

    timestamp = selection["acquisition"]

    if timestamp is None:

        return None

    return datetime.strptime(
        timestamp,
        "%Y%m%dT%H%M%SZ",
    ).replace(tzinfo=timezone.utc)


def validate_existing_manifest(selection, artifacts):

    manifest_path = selection.get("manifest")

    if not manifest_path:
        return

    manifest = json.loads(
        (RAW / manifest_path).read_text(
            encoding="utf-8"
        )
    )

    data_files = [
        artifact
        for artifact in artifacts
        if artifact["role"] == "data"
    ]

    # Existing USDA manifest records file sizes
    # and record counts, but not checksums.

    if "datasets" in manifest:

        entries = {
            item["file"]: item
            for item in manifest["datasets"]
        }

        for artifact in data_files:

            name = Path(artifact["path"]).name

            if name not in entries:

                raise RuntimeError(
                    f"File absent from USDA manifest: {name}"
                )

            expected_bytes = entries[name]["bytes"]

            if artifact["bytes"] != expected_bytes:

                raise RuntimeError(
                    f"Manifest size mismatch: {name}"
                )

    # Existing BTS and BLS acquisition manifests
    # contain the checksum of their data artifact.

    if "sha256" in manifest:

        if len(data_files) != 1:

            raise RuntimeError(
                "Ambiguous manifest checksum"
            )

        if (
            data_files[0]["sha256"]
            != manifest["sha256"]
        ):

            raise RuntimeError(
                "Acquisition checksum mismatch"
            )


def build_source(key, selection):

    print(f"\n===== {key.upper()} =====")

    artifacts = []

    expected_checksums = selection.get(
        "expected_checksums",
        {},
    )

    for relative_path in selection["files"]:

        artifact = inspect_file(
            relative_path,
            "data",
        )

        name = Path(relative_path).name

        expected = expected_checksums.get(name)

        if expected and artifact["sha256"] != expected:

            raise RuntimeError(
                f"Known checksum mismatch: {name}"
            )

        artifacts.append(artifact)

        print(
            f"{name:40s} "
            f"{artifact['bytes']:>12,} bytes"
        )

    for relative_path in selection.get(
        "metadata", []
    ):

        artifacts.append(
            inspect_file(relative_path, "metadata")
        )

    if selection.get("manifest"):

        artifacts.append(
            inspect_file(
                selection["manifest"],
                "manifest",
            )
        )

    validate_existing_manifest(
        selection,
        artifacts,
    )

    artifact_hash = fingerprint(artifacts)

    release_id = f"{key}:{artifact_hash}"

    observed_acquisition = acquired_at(selection)

    manifest_path = selection.get("manifest")

    dimension_record = {
        "source_release_id": release_id,
        "source_name": selection["source_name"],
        "dataset_name": selection["dataset_name"],
        "source_version": selection["source_version"],
        "source_uri": selection["source_uri"],
        "acquired_at": observed_acquisition,
        "coverage_start": None,
        "coverage_end": None,
        "artifact_fingerprint": artifact_hash,
        "manifest_path": (
            f"raw/{manifest_path}"
            if manifest_path
            else None
        ),
    }

    catalog_entry = {
        "source_key": key,
        **dimension_record,
        "acquired_at": (
            observed_acquisition.isoformat()
            if observed_acquisition
            else None
        ),
        "artifacts": artifacts,
    }

    print(f"Fingerprint: {artifact_hash}")
    print("Source validation passed")

    return dimension_record, catalog_entry


def main():

    print("===== CHARRON SOURCE RELEASE CATALOG =====")
    print(f"Analytical model: {MODEL_VERSION}")

    dimension_records = []
    catalog_entries = []

    for key, selection in SOURCE_SELECTION.items():

        record, entry = build_source(
            key,
            selection,
        )

        dimension_records.append(record)
        catalog_entries.append(entry)

    catalog = {
        "model_version": MODEL_VERSION,
        "analytical_start_year": 2020,
        "sources": catalog_entries,
    }

    catalog_id = fingerprint(catalog)

    catalog["catalog_id"] = catalog_id

    table = pa.Table.from_pylist(
        dimension_records,
        schema=get_schema("dim_source_release"),
    )

    validate_table(
        "dim_source_release",
        table,
    )

    if len(
        set(table["source_release_id"].to_pylist())
    ) != table.num_rows:

        raise RuntimeError(
            "Duplicate source release identifiers"
        )

    parent = PROCESSED / "catalog"

    parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = parent / catalog_id

    catalog_text = json.dumps(
        catalog,
        indent=2,
        sort_keys=True,
    )

    if destination.exists():

        saved_catalog = (
            destination / "source_catalog.json"
        ).read_text(encoding="utf-8")

        if saved_catalog != catalog_text:

            raise RuntimeError(
                "Existing catalog content mismatch"
            )

        existing = pq.read_table(
            destination / "dim_source_release.parquet"
        )

        validate_table(
            "dim_source_release",
            existing,
        )

        if not existing.equals(table):

            raise RuntimeError(
                "Existing dimension content mismatch"
            )

        print("\nIdentical catalog already exists.")

    else:

        with tempfile.TemporaryDirectory(
            prefix=".catalog-",
            dir=parent,
        ) as temporary:

            staging = Path(temporary) / "release"

            staging.mkdir()

            pq.write_table(
                table,
                staging / "dim_source_release.parquet",
                compression="zstd",
            )

            (
                staging / "source_catalog.json"
            ).write_text(
                catalog_text,
                encoding="utf-8",
            )

            restored = pq.read_table(
                staging / "dim_source_release.parquet"
            )

            validate_table(
                "dim_source_release",
                restored,
            )

            if not restored.equals(table):

                raise RuntimeError(
                    "Parquet round-trip mismatch"
                )

            staging.rename(destination)

    artifacts = [
        artifact
        for entry in catalog_entries
        for artifact in entry["artifacts"]
    ]

    unique_paths = {
        artifact["path"]: artifact
        for artifact in artifacts
    }

    total_bytes = sum(
        artifact["bytes"]
        for artifact in unique_paths.values()
    )

    print("\n===== CATALOG SUMMARY =====")

    print(f"Logical source datasets: {table.num_rows}")
    print(f"Unique artifacts: {len(unique_paths)}")
    print(f"Total source bytes: {total_bytes:,}")
    print(f"Catalog ID: {catalog_id}")
    print(f"Output: {destination}")

    print("\n===== SOURCE CATALOG COMPLETE =====")


if __name__ == "__main__":
    main()
