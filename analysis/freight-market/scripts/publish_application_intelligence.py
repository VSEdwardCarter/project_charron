import argparse
import hashlib
import json
import math
import re
import shutil
import tempfile

from collections import defaultdict

from build_freight_zone_balances import build_zone_balances
from statistics import median

from pathlib import Path

import pyarrow as pa
import pyarrow.parquet as pq


ROOT = Path(__file__).resolve().parents[1]

PUBLICATION_VERSION = "1.2.0"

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


def build_commodity_seasonality(
    products,
    recent_start,
    baseline_end,
):

    dataset = products.read(
        "agricultural_volume",
        "monthly_commodity_volume",
        unique_keys=[
            "year",
            "month",
            "region_id",
            "origin_geography_id",
            "commodity_id",
            "source_marketing_season",
        ],
    )

    records = [
        record
        for record in dataset["records"]
        if recent_start <= record["year"] <= baseline_end
    ]

    require(
        bool(records),
        "No recent commodity volume observations.",
    )

    # Aggregate within calendar year and month before
    # comparing the same month across different years.

    monthly = defaultdict(
        lambda: {
            "weights": [],
            "source_records": 0,
            "valid_records": 0,
        }
    )

    for record in records:

        value = record["reported_short_tons"]

        valid_records = record["valid_records"]

        geographies = [
            (
                "region",
                record["region_id"],
                record["region"],
            ),
            (
                "all_reported",
                None,
                "All reporting regions",
            ),
        ]

        for scope, region_id, region in geographies:

            key = (
                record["commodity_id"],
                record["commodity"],
                scope,
                region_id,
                region,
                record["year"],
                record["month"],
            )

            observation = monthly[key]

            observation["source_records"] += (
                record["records"]
            )

            observation["valid_records"] += valid_records

            if valid_records > 0:

                require(
                    value is not None
                    and math.isfinite(value),
                    "Valid commodity volume is missing.",
                )

                observation["weights"].append(value)

    profiles = defaultdict(
        lambda: {
            "annual_values": [],
            "observed_years": 0,
            "source_records": 0,
            "valid_records": 0,
        }
    )

    for key, observation in monthly.items():

        (
            commodity_id,
            commodity,
            scope,
            region_id,
            region,
            year,
            month,
        ) = key

        profile_key = (
            commodity_id,
            commodity,
            scope,
            region_id,
            region,
            month,
        )

        profile = profiles[profile_key]

        profile["observed_years"] += 1

        profile["source_records"] += (
            observation["source_records"]
        )

        profile["valid_records"] += (
            observation["valid_records"]
        )

        if observation["weights"]:

            profile["annual_values"].append(
                math.fsum(observation["weights"])
            )

    expected_years = (
        baseline_end - recent_start + 1
    )

    published = []

    for key, profile in sorted(
        profiles.items(),
        key=lambda item: str(item[0]),
    ):

        (
            commodity_id,
            commodity,
            scope,
            region_id,
            region,
            month,
        ) = key

        values = profile["annual_values"]

        valid_years = len(values)

        require(
            valid_years
            <= profile["observed_years"]
            <= expected_years,
            "Invalid commodity reporting coverage.",
        )

        published.append({
            "commodity_id": commodity_id,
            "commodity": commodity,
            "scope": scope,
            "region_id": region_id,
            "region": region,
            "month": month,
            "observed_years": profile["observed_years"],
            "valid_years": valid_years,
            "expected_years": expected_years,
            "median_reported_tons": (
                median(values)
                if values else None
            ),
            "minimum_reported_tons": (
                min(values)
                if values else None
            ),
            "maximum_reported_tons": (
                max(values)
                if values else None
            ),
            "source_records": profile["source_records"],
            "valid_records": profile["valid_records"],
            "baseline_start_year": recent_start,
            "baseline_end_year": baseline_end,
        })

    national = [
        record
        for record in published
        if record["scope"] == "all_reported"
    ]

    regional = [
        record
        for record in published
        if record["scope"] == "region"
    ]

    require(
        sum(
            record["source_records"]
            for record in national
        )
        == sum(record["records"] for record in records),
        "National commodity record reconciliation failed.",
    )

    require(
        sum(
            record["source_records"]
            for record in regional
        )
        == sum(record["records"] for record in records),
        "Regional commodity record reconciliation failed.",
    )

    dataset["records"] = published

    dataset["published_records"] = len(published)

    dataset["selected_source_records"] = len(records)

    dataset["filters"] = {
        "baseline_start_year": recent_start,
        "baseline_end_year": baseline_end,
    }

    dataset["interpretation"] = (
        "Commodity-specific median monthly reported "
        "short tons across observed calendar years. "
        "All-reporting-region totals are calculated "
        "before taking historical monthly medians."
    )

    dataset["limitations"] = [
        *dataset.get("limitations", []),
        "Absent monthly observations are not zero freight.",
        "Monthly medians use valid observed years only.",
        "Incomplete reporting remains visible through "
        "observed and valid year counts.",
        "National and regional scopes overlap and "
        "must not be summed together.",
        "All reporting regions include import regions.",
        "Negative source corrections are retained.",
        "Calendar-year seasonality is distinct from "
        "the source marketing-season designation.",
    ]

    print(
        f"PASS | Commodity seasonal profiles: "
        f"{len(published):,} records"
    )

    print(
        f"PASS | Represented commodities: "
        f"{len({row['commodity_id'] for row in published})}"
    )

    return dataset



def build_freight_zone_dataset(
    section,
    catalog_id,
    release_id,
):

    existing = section["datasets"]["state_commodity_balances"]

    years = {
        record["year"]
        for record in existing["records"]
    }

    if len(years) != 1:

        raise RuntimeError(
            "Expected one structural comparison year."
        )

    year = int(next(iter(years)))

    result = build_zone_balances(
        catalog_id,
        release_id,
        year,
    )

    frame = result["records"]

    fields = [
        "zone_code",
        "zone_name",
        "commodity_code",
        "commodity_name",
        "year",
        "faf_version",
        "outbound_tons",
        "inbound_tons",
        "within_zone_tons",
        "combined_tons",
        "net_outbound_tons",
        "imbalance_index",
        "outbound_tons_reported",
        "inbound_tons_reported",
        "within_zone_tons_reported",
    ]

    records = json.loads(
        frame[fields].to_json(
            orient="records",
            double_precision=15,
        )
    )

    zone_codes = {
        record["zone_code"]
        for record in records
    }

    geography_path = (
        Path(__file__).resolve().parents[3]
        / "apps/web/public/geography"
        / "faf5-zone-points.geojson"
    )

    geographic_reference = json.loads(
        geography_path.read_text(encoding="utf-8")
    )

    geographic_codes = {
        feature["properties"]["zone_code"]
        for feature in geographic_reference["features"]
    }

    if zone_codes != geographic_codes:

        raise RuntimeError(
            "Published freight zones do not match "
            "the geographic reference."
        )

    print("PASS | Published freight zone geography")

    print(
        f"PASS | Geographic freight observations: "
        f"{len(records):,}"
    )

    return {
        "assessment": "freight_zone_balances",
        "product": "freight_zone_balances",
        "assessment_version": "v1.0.0",
        "methodology_version": "1.0.0",
        "source_path": result["source_path"],
        "source_sha256": result["source_sha256"],
        "source_records": result["source_records"],
        "selected_source_records": (
            result["selected_source_records"]
        ),
        "published_records": len(records),
        "dependencies": result["dependencies"],
        "geographic_reference": {
            "file": "geography/faf5-zone-points.geojson",
            "source": geographic_reference["source"],
            "source_version": (
                geographic_reference["source_version"]
            ),
            "source_sha256": (
                geographic_reference["source_sha256"]
            ),
        },
        "filters": {
            "faf_version": result["faf_version"],
            "year": year,
            "trade_type_code": 1,
            "domestic_mode_code": 1,
        },
        "interpretation": (
            "Annual estimated domestic truck freight "
            "activity by FAF5 zone and commodity. "
            "Inbound and outbound measure interzone flows. "
            "Local freight measures within-zone flows."
        ),
        "limitations": [
            "Annual estimates, not live freight demand.",
            "Zone representative points are not shipment locations.",
            "Combined activity counts interzone freight at both endpoints.",
            "Within-zone freight is counted once within its zone.",
            "Unrepresented directions retain source presence indicators.",
            "Geographic smoothing does not establish street-level activity.",
            "Freight weight estimates do not establish available loads.",
        ],
        "records": records,
    }


def build_sections(release, catalog_id, release_id):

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

    sections["seasonal"]["datasets"][
        "commodity_seasonal_profiles"
    ] = build_commodity_seasonality(
        products,
        recent_start,
        baseline_end,
    )

    sections["directional"]["datasets"][
        "state_commodity_balances"
    ] = products.read(
        "structural_freight",
        "state_commodity_balances",
        filters={
            **structural_filters,
            "trade_type_code": 1,
        },
        unique_keys=[
            "state_code",
            "commodity_code",
        ],
        interpretation=(
            "Domestic state freight balances for "
            "individual FAF commodity classifications. "
            "Freight weight estimates do not establish "
            "currently available transportation capacity."
        ),
    )

    sections["directional"]["datasets"][
        "freight_zone_balances"
    ] = build_freight_zone_dataset(
        sections["directional"],
        catalog_id,
        release_id,
    )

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

        require(
            len(payload) <= 8 * 1024 * 1024,
            f"Application section exceeds API size limit: "
            f"{filename}",
        )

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
        source_products == 14,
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

    sections = build_sections(
        release,
        args.catalog_id,
        args.release_id,
    )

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
