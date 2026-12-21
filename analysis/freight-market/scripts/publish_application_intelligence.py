import argparse
import hashlib
import json
import math
import re
import shutil
import tempfile

from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq


ROOT = Path(__file__).resolve().parents[1]

PUBLICATION_VERSION = "1.0.0"

SECTION_FILES = {
    "seasonal": "seasonal.json",
    "directional": "directional.json",
    "market_pressure": "market-pressure.json",
    "gateways": "gateways.json",
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def canonical_json(value):

    return json.dumps(
        value,
        sort_keys=True,
        separators=(",", ":"),
        ensure_ascii=False,
        allow_nan=False,
    ).encode("utf-8")


def checksum(content):

    return hashlib.sha256(content).hexdigest()


def validate_identifier(value, name):

    require(
        re.fullmatch(r"[a-f0-9]{64}", value) is not None,
        f"Invalid {name}: {value}",
    )


def safe_path(relative):

    path = (ROOT / relative).resolve()

    require(
        path.is_relative_to(ROOT),
        f"Path outside analytical workspace: {relative}",
    )

    return path


def normalize_json(value):

    if isinstance(value, float):

        if math.isnan(value):
            return None

        require(
            math.isfinite(value),
            "Infinite analytical measurement encountered.",
        )

        return value

    if isinstance(value, dict):

        return {
            key: normalize_json(item)
            for key, item in value.items()
        }

    if isinstance(value, list):

        return [
            normalize_json(item)
            for item in value
        ]

    return value


def load_release(catalog_id, release_id):

    validate_identifier(catalog_id, "catalog ID")
    validate_identifier(release_id, "release ID")

    path = (
        ROOT
        / "results"
        / "releases"
        / catalog_id
        / f"{release_id}.json"
    )

    release = json.loads(
        path.read_text(encoding="utf-8")
    )

    require(
        release["catalog_id"] == catalog_id,
        "Release catalog mismatch.",
    )

    require(
        release["release_id"] == release_id,
        "Release identity mismatch.",
    )

    identity = dict(release)

    identity.pop("release_id")

    require(
        checksum(canonical_json(identity)) == release_id,
        "Release content checksum mismatch.",
    )

    require(
        release["summary"]["analytical_products"] == 79,
        "Unexpected analytical release inventory.",
    )

    require(
        "recipe" in release,
        "A recipe-aware intelligence release is required.",
    )

    return release


class ReleaseProducts:

    def __init__(self, release):

        self.release = release

        self.files = {
            item["path"]: item
            for item in release["files"]
        }

        self.assessments = {
            item["assessment"]: item
            for item in release["assessments"]
        }

        require(
            len(self.files) == len(release["files"]),
            "Duplicate registered release files.",
        )

        require(
            len(self.assessments)
            == len(release["assessments"]),
            "Duplicate assessment registrations.",
        )

    def read(
        self,
        assessment,
        product,
        filters=None,
        unique_keys=None,
        interpretation=None,
    ):

        metadata = self.assessments[assessment]

        matches = [
            path
            for path in metadata["products"]
            if Path(path).name == f"{product}.parquet"
        ]

        require(
            len(matches) == 1,
            f"Unexpected product registration: "
            f"{assessment}/{product}",
        )

        relative = matches[0]

        registered = self.files[relative]

        path = safe_path(relative)

        content = path.read_bytes()

        require(
            len(content) == registered["bytes"],
            f"Source product size mismatch: {relative}",
        )

        require(
            checksum(content) == registered["sha256"],
            f"Source product checksum mismatch: {relative}",
        )

        table = pq.read_table(
            pa.BufferReader(content)
        )

        require(
            table.num_rows == registered["records"],
            f"Source product row count mismatch: {relative}",
        )

        records = normalize_json(
            table.to_pylist()
        )

        filters = filters or {}

        for field in filters:

            require(
                field in table.column_names,
                f"Unknown filter field: {field}",
            )

        selected = [
            record
            for record in records
            if all(
                record[field] == expected
                for field, expected in filters.items()
            )
        ]

        require(
            bool(selected),
            f"No selected observations: {product}",
        )

        if unique_keys:

            for field in unique_keys:

                require(
                    field in table.column_names,
                    f"Unknown identity field: {field}",
                )

            identities = {
                tuple(
                    record[field]
                    for field in unique_keys
                )
                for record in selected
            }

            require(
                len(identities) == len(selected),
                f"Duplicate published observations: {product}",
            )

        print(
            f"PASS | {product:<38} "
            f"{len(selected):>7,} / "
            f"{table.num_rows:>7,} records"
        )

        return {
            "assessment": assessment,
            "product": product,
            "assessment_version": metadata["version"],
            "methodology_version": (
                metadata["methodology_version"]
            ),
            "source_path": relative,
            "source_sha256": registered["sha256"],
            "source_records": table.num_rows,
            "published_records": len(selected),
            "filters": filters,
            "interpretation": interpretation,
            "limitations": metadata.get(
                "limitations",
                [],
            ),
            "records": selected,
        }


def build_sections(release):

    products = ReleaseProducts(release)

    configuration = release["recipe"]["configuration"]

    recent_start = configuration["recent_start_year"]

    baseline_end = configuration["baseline_end_year"]

    structural_year = (
        configuration["structural_recent_end_year"]
    )

    structural_dataset = (
        configuration["structural_reference_dataset"]
    )

    structural_filters = {
        "dataset": structural_dataset,
        "year": structural_year,
    }

    sections = {
        "seasonal": {
            "title": "Seasonal Freight",
            "baseline_start_year": recent_start,
            "baseline_end_year": baseline_end,
            "datasets": {
                "regional_profiles": products.read(
                    "seasonal_reliability",
                    "recent_seasonal_profiles",
                    unique_keys=[
                        "region_id",
                        "month",
                    ],
                    interpretation=(
                        "Reported agricultural shipping "
                        "seasonality. Index 100 represents "
                        "the annual average daily volume."
                    ),
                ),
                "shipping_windows": products.read(
                    "seasonal_reliability",
                    "shipping_window_recurrence",
                    unique_keys=[
                        "region_id",
                        "month",
                        "threshold",
                    ],
                    interpretation=(
                        "Historical recurrence of seasonal "
                        "volume thresholds. Not a guarantee "
                        "of available shipments."
                    ),
                ),
                "regional_reliability": products.read(
                    "seasonal_reliability",
                    "regional_validation_summary",
                    unique_keys=["region_id"],
                    interpretation=(
                        "Retrospective seasonal consistency "
                        "rather than prospective forecast "
                        "accuracy."
                    ),
                ),
                "regional_market_evidence": products.read(
                    "agricultural_evidence",
                    "regional_agricultural_evidence",
                    unique_keys=["region_id"],
                    interpretation=(
                        "Matched refrigerated agricultural "
                        "freight rate and availability "
                        "evidence."
                    ),
                ),
            },
        },
        "directional": {
            "title": "Directional Freight",
            "dataset": structural_dataset,
            "reference_year": structural_year,
            "weight_unit": "short_tons",
            "datasets": {
                "state_balances": products.read(
                    "structural_freight",
                    "annual_state_balances",
                    filters=structural_filters,
                    unique_keys=["state_code"],
                    interpretation=(
                        "Annual structural inbound and "
                        "outbound freight weight estimates."
                    ),
                ),
                "corridor_balances": products.read(
                    "directional_freight",
                    "annual_corridor_balance",
                    filters={
                        **structural_filters,
                        "trade_type_code": 1,
                    },
                    unique_keys=[
                        "state_a_code",
                        "state_b_code",
                    ],
                    interpretation=(
                        "Domestic interstate directional "
                        "freight balance and commodity "
                        "overlap. These measurements do "
                        "not establish available backhaul."
                    ),
                ),
            },
        },
        "market_pressure": {
            "title": "Market Pressure",
            "baseline_start_year": recent_start,
            "baseline_end_year": baseline_end,
            "through_year": (
                configuration["market_through_year"]
            ),
            "through_month": (
                configuration["market_through_month"]
            ),
            "datasets": {
                "monthly_pressure": products.read(
                    "market_pressure",
                    "monthly_market_pressure",
                    unique_keys=[
                        "year",
                        "month",
                    ],
                    interpretation=(
                        "Matched year-over-year market "
                        "changes. Capacity changes are "
                        "percentage points. Diesel and "
                        "other indicator changes do not "
                        "represent absolute prices."
                    ),
                ),
            },
        },
        "gateways": {
            "title": "International Gateways",
            "structural_reference_year": structural_year,
            "baseline_start_year": recent_start,
            "baseline_end_year": baseline_end,
            "datasets": {
                "annual_gateway_totals": products.read(
                    "international_gateways",
                    "annual_gateway_totals",
                    filters=structural_filters,
                    unique_keys=[
                        "trade_type_code",
                        "gateway_geography_id",
                        "international_mode_code",
                    ],
                    interpretation=(
                        "Annual freight weight estimates "
                        "associated with FAF gateway zones, "
                        "not individual terminals."
                    ),
                ),
                "border_port_seasonality": products.read(
                    "cross_border",
                    "port_seasonal_profiles",
                    filters={
                        "baseline": "recent",
                        "baseline_start_year": recent_start,
                        "baseline_end_year": baseline_end,
                    },
                    unique_keys=[
                        "country",
                        "port_geography_id",
                        "month",
                    ],
                    interpretation=(
                        "Historical seasonality of inbound "
                        "truck crossing counts."
                    ),
                ),
                "border_country_comparison": products.read(
                    "cross_border",
                    "country_ytd_comparison",
                    unique_keys=["country"],
                    interpretation=(
                        "Matched year-to-date inbound "
                        "truck crossings. Actual source "
                        "reporting cutoff is retained."
                    ),
                ),
                "agricultural_gateway_evidence": products.read(
                    "cross_border_agriculture",
                    "gateway_seasonal_association",
                    filters={
                        "scenario": "supported",
                    },
                    unique_keys=["port_geography_id"],
                    interpretation=(
                        "Supported agricultural gateway "
                        "associations. Correlation does "
                        "not establish causation."
                    ),
                ),
            },
        },
    }

    return sections


def create_publication(release, sections):

    files = {}

    inventory = []

    source_products = 0

    published_records = 0

    for section, content in sections.items():

        datasets = content["datasets"]

        records = sum(
            dataset["published_records"]
            for dataset in datasets.values()
        )

        document = {
            "publication_version": PUBLICATION_VERSION,
            "release_id": release["release_id"],
            "catalog_id": release["catalog_id"],
            "section": section,
            **content,
        }

        filename = SECTION_FILES[section]

        payload = canonical_json(document)

        files[filename] = payload

        inventory.append({
            "section": section,
            "file": filename,
            "datasets": len(datasets),
            "records": records,
            "bytes": len(payload),
            "sha256": checksum(payload),
        })

        source_products += len(datasets)

        published_records += records

    require(
        source_products == 11,
        "Unexpected publication product count.",
    )

    manifest = {
        "publication_version": PUBLICATION_VERSION,
        "catalog_id": release["catalog_id"],
        "release_id": release["release_id"],
        "recipe_fingerprint": (
            release["recipe"]["fingerprint"]
        ),
        "configuration": (
            release["recipe"]["configuration"]
        ),
        "sections": inventory,
        "summary": {
            "sections": len(sections),
            "source_products": source_products,
            "published_records": published_records,
            "payload_bytes": sum(
                len(content)
                for content in files.values()
            ),
        },
        "limitations": [
            "Market intelligence is not a load board.",
            "Historical observations do not guarantee "
            "future commercial opportunities.",
            "Missing measurements remain null.",
            "Reporting periods differ among sources.",
            "Structural freight estimates do not measure "
            "currently available transportation capacity.",
            "Publication does not include live state or "
            "local diesel prices.",
        ],
    }

    publication_id = checksum(
        canonical_json(manifest)
    )

    manifest["publication_id"] = publication_id

    files["publication.json"] = canonical_json(
        manifest
    )

    return manifest, files


def verify_existing(destination, files):

    actual = {
        path.name
        for path in destination.iterdir()
    }

    require(
        actual == set(files),
        "Existing publication inventory differs.",
    )

    for filename, content in files.items():

        path = destination / filename

        require(
            path.is_file()
            and path.read_bytes() == content,
            f"Existing publication differs: {filename}",
        )


def publish(destination, files):

    if destination.exists():

        verify_existing(destination, files)

        return "EXISTING IDENTICAL PUBLICATION"

    destination.parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    staging = Path(
        tempfile.mkdtemp(
            prefix=".publication-",
            dir=destination.parent,
        )
    )

    try:

        for filename, content in files.items():

            path = staging / filename

            path.write_bytes(content)

        verify_existing(staging, files)

        staging.rename(destination)

    finally:

        if staging.exists():

            shutil.rmtree(staging)

    return "NEW APPLICATION PUBLICATION"


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Publish validated CHARRON freight intelligence "
            "for application consumption."
        )
    )

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    parser.add_argument(
        "--release-id",
        required=True,
    )

    parser.add_argument(
        "--validate-only",
        action="store_true",
    )

    args = parser.parse_args()

    print(
        "===== CHARRON APPLICATION "
        "INTELLIGENCE PUBLICATION ====="
    )

    print(
        f"Publication version: {PUBLICATION_VERSION}"
    )

    print(f"Catalog: {args.catalog_id}")

    print(f"Release: {args.release_id}")

    release = load_release(
        args.catalog_id,
        args.release_id,
    )

    print("PASS | Intelligence release identity")

    print("\n===== SELECT APPLICATION PRODUCTS =====")

    sections = build_sections(release)

    print("\n===== BUILD APPLICATION PUBLICATION =====")

    manifest, files = create_publication(
        release,
        sections,
    )

    publication_id = manifest["publication_id"]

    destination = (
        ROOT
        / "results"
        / "publications"
        / args.catalog_id
        / publication_id
    )

    print("\n===== PUBLICATION INVENTORY =====")

    for item in manifest["sections"]:

        print(
            f"{item['file']:<25} "
            f"{item['datasets']:>2} datasets "
            f"{item['records']:>7,} records "
            f"{item['bytes']:>10,} bytes"
        )

    print("\n===== PUBLICATION SUMMARY =====")

    for name, value in manifest["summary"].items():

        print(f"{name:<30} {value:>12,}")

    print(f"\nPublication ID: {publication_id}")

    if args.validate_only:

        print(
            "Validation-only mode: no files written."
        )

    else:

        status = publish(
            destination,
            files,
        )

        print(f"Publication status: {status}")

        print(f"Output: {destination}")

    print(
        "\n===== APPLICATION INTELLIGENCE "
        "PUBLICATION COMPLETE ====="
    )


if __name__ == "__main__":

    main()
