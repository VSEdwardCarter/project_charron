import argparse
import hashlib
import io
import json
import tempfile
import zipfile

from pathlib import Path

import pandas as pd
import pyarrow as pa
import pyarrow.parquet as pq

from openpyxl import load_workbook

from analytical_model import (
    MODEL_VERSION,
    get_schema,
    validate_table,
)

from source_catalog import checksum


ROOT = Path(__file__).resolve().parents[1]
PROCESSED = ROOT / "processed"


def canonical_code(*parts):

    return json.dumps(
        parts,
        ensure_ascii=False,
        separators=(",", ":"),
    )


def stable_id(namespace, version, code):

    identity = canonical_code(
        namespace,
        version,
        code,
    )

    digest = hashlib.sha256(
        identity.encode("utf-8")
    ).hexdigest()

    return f"{namespace}:{digest}"


def geography_id(system, code, version=None):

    return stable_id(
        system,
        version,
        code,
    )


def commodity_id(system, code, version=None):

    return stable_id(
        system,
        version,
        code,
    )


def clean_text(value):

    if pd.isna(value):

        raise ValueError("Missing required reference label")

    result = str(value).strip()

    if not result:

        raise ValueError("Empty reference label")

    return result


def register(registry, identifier, record):

    existing = registry.get(identifier)

    if existing is not None and existing != record:

        raise RuntimeError(
            f"Conflicting reference identity: {identifier}\n"
            f"Existing: {existing}\n"
            f"Incoming: {record}"
        )

    registry[identifier] = record

    return identifier


def add_geography(
    registry,
    system,
    code,
    name,
    geography_type,
    version=None,
    country_code=None,
    state_code=None,
    parent_id=None,
    latitude=None,
    longitude=None,
):

    identifier = geography_id(
        system,
        code,
        version,
    )

    return register(
        registry,
        identifier,
        {
            "geography_id": identifier,
            "geography_system": system,
            "geography_system_version": version,
            "source_code": code,
            "name": name,
            "geography_type": geography_type,
            "country_code": country_code,
            "state_code": state_code,
            "parent_geography_id": parent_id,
            "latitude": latitude,
            "longitude": longitude,
        },
    )


def add_commodity(
    registry,
    system,
    code,
    name,
    version=None,
):

    identifier = commodity_id(
        system,
        code,
        version,
    )

    return register(
        registry,
        identifier,
        {
            "commodity_id": identifier,
            "classification_system": system,
            "classification_version": version,
            "source_code": code,
            "name": name,
            "parent_commodity_id": None,
            "description": None,
        },
    )


def get_source_files(catalog, source_key):

    matching = [
        source
        for source in catalog["sources"]
        if source["source_key"] == source_key
    ]

    if len(matching) != 1:

        raise RuntimeError(
            f"Expected one catalog source: {source_key}"
        )

    files = []

    for artifact in matching[0]["artifacts"]:

        if artifact["role"] != "data":
            continue

        path = ROOT / artifact["path"]

        if checksum(path) != artifact["sha256"]:

            raise RuntimeError(
                f"Source artifact changed: {path}"
            )

        files.append(path)

    return files


def volume_district_code(region, origin, district):

    return canonical_code(
        "district",
        region,
        origin,
        district,
    )


def rate_origin_code(region, origin):

    return canonical_code(
        "origin",
        region,
        origin,
    )


def rate_destination_code(destination):

    return canonical_code(
        "destination",
        destination,
    )


def normalize_usda(
    catalog,
    geography,
    commodities,
):

    for source_key, system in [
        ("usda_volumes", "USDA_VOLUME"),
        ("usda_rates", "USDA_RATE"),
    ]:

        print(f"Processing {source_key}")

        columns = [
            "region",
            "origin",
            "commodity",
        ]

        if source_key == "usda_volumes":
            columns.append("district")
        else:
            columns.append("destination")

        for path in get_source_files(
            catalog,
            source_key,
        ):

            reference = pd.read_csv(
                path,
                usecols=columns,
                dtype=str,
                keep_default_na=False,
            ).drop_duplicates()

            for row in reference.itertuples(index=False):

                region = clean_text(row.region)
                origin = clean_text(row.origin)
                commodity = clean_text(row.commodity)

                region_id = add_geography(
                    geography,
                    system,
                    canonical_code("region", region),
                    region,
                    "agricultural_region",
                )

                origin_id = add_geography(
                    geography,
                    system,
                    canonical_code("origin", region, origin),
                    origin,
                    "agricultural_origin",
                    parent_id=region_id,
                )

                if source_key == "usda_volumes":

                    district = clean_text(row.district)

                    add_geography(
                        geography,
                        system,
                        volume_district_code(
                            region,
                            origin,
                            district,
                        ),
                        district,
                        "agricultural_district",
                        parent_id=origin_id,
                    )

                else:

                    destination = clean_text(
                        row.destination
                    )

                    add_geography(
                        geography,
                        system,
                        rate_destination_code(
                            destination
                        ),
                        destination,
                        "destination_market",
                    )

                add_commodity(
                    commodities,
                    system,
                    commodity,
                    commodity,
                )


def numeric_code(value, width):

    number = int(value)

    if number < 0 or float(value) != number:

        raise ValueError(
            f"Invalid numeric reference code: {value}"
        )

    return str(number).zfill(width)


def metadata_labels(workbook, sheet_name, width):

    sheet = workbook[sheet_name]

    rows = sheet.iter_rows(values_only=True)

    header = next(rows)

    if str(header[0]).strip() != "Numeric Label":

        raise RuntimeError(
            f"Unexpected metadata header: {sheet_name}"
        )

    for row in rows:

        if row[0] is None:

            continue

        code = numeric_code(
            row[0],
            width,
        )

        name = clean_text(row[1])

        yield code, name


def normalize_faf(
    catalog,
    geography,
    commodities,
    national_id,
):

    for source_key, version in [
        ("faf5", "5.7.1"),
        ("faf6", "6.0"),
    ]:

        print(f"Processing {source_key}")

        paths = get_source_files(
            catalog,
            source_key,
        )

        if len(paths) != 1:

            raise RuntimeError(
                f"Unexpected archive count: {source_key}"
            )

        with zipfile.ZipFile(paths[0]) as archive:

            members = [
                name
                for name in archive.namelist()
                if name.lower().endswith(".xlsx")
            ]

            if len(members) != 1:

                raise RuntimeError(
                    "Expected one FAF metadata workbook"
                )

            workbook = load_workbook(
                io.BytesIO(
                    archive.read(members[0])
                ),
                read_only=True,
                data_only=True,
            )

            try:

                states = {}

                for code, name in metadata_labels(
                    workbook,
                    "State",
                    2,
                ):

                    states[code] = add_geography(
                        geography,
                        "US_STATE_FIPS",
                        code,
                        name,
                        "state",
                        country_code="US",
                        parent_id=national_id,
                    )

                for code, name in metadata_labels(
                    workbook,
                    "FAF Zone (Domestic)",
                    3,
                ):

                    add_geography(
                        geography,
                        "FAF_DOMESTIC",
                        code,
                        name,
                        "freight_zone",
                        version=version,
                        country_code="US",
                        parent_id=states.get(code[:2]),
                    )

                for code, name in metadata_labels(
                    workbook,
                    "FAF Zone (Foreign)",
                    3,
                ):

                    country = {
                        "801": "CA",
                        "802": "MX",
                    }.get(code)

                    add_geography(
                        geography,
                        "FAF_FOREIGN",
                        code,
                        name,
                        "foreign_freight_region",
                        version=version,
                        country_code=country,
                    )

                for code, name in metadata_labels(
                    workbook,
                    "Commodity (SCTG2)",
                    2,
                ):

                    add_commodity(
                        commodities,
                        "FAF_SCTG2",
                        code,
                        name,
                        version=version,
                    )

            finally:

                workbook.close()


def single_coordinate(values):

    valid = {
        float(value)
        for value in values
        if pd.notna(value)
    }

    if len(valid) != 1:

        return None

    return next(iter(valid))


def normalize_border(
    catalog,
    geography,
    national_id,
    issues,
):

    print("Processing bts_border")

    for path in get_source_files(
        catalog,
        "bts_border",
    ):

        df = pd.read_csv(
            path,
            dtype={
                "port_code": str,
                "port_name": str,
                "state": str,
                "border": str,
            },
        )

        df["date"] = pd.to_datetime(df["date"])

        for (border, code), group in df.groupby(
            ["border", "port_code"],
            dropna=False,
        ):

            border = clean_text(border)
            code = clean_text(code)

            names = sorted(
                group["port_name"]
                .dropna()
                .unique()
                .tolist()
            )

            states = sorted(
                group["state"]
                .dropna()
                .unique()
                .tolist()
            )

            if not names:

                raise RuntimeError(
                    f"Port missing name: {code}"
                )

            latest = group.sort_values(
                ["date", "port_name"]
            ).iloc[-1]

            name = clean_text(latest["port_name"])

            parent_id = national_id

            if len(states) == 1:

                parent_id = add_geography(
                    geography,
                    "BTS_BORDER",
                    canonical_code("state", states[0]),
                    states[0],
                    "state",
                    country_code="US",
                    parent_id=national_id,
                )

            latitude = single_coordinate(
                group["latitude"]
            )

            longitude = single_coordinate(
                group["longitude"]
            )

            # Do not construct a coordinate pair from
            # observations with conflicting positions.

            if latitude is None or longitude is None:

                latitude = None
                longitude = None

            if (
                len(names) > 1
                or len(states) > 1
                or latitude is None
            ):

                issues.append({
                    "source": "bts_border",
                    "port_code": code,
                    "border": border,
                    "observed_names": names,
                    "observed_states": states,
                    "coordinate_omitted": latitude is None,
                })

            add_geography(
                geography,
                "BTS_BORDER",
                canonical_code(
                    "port",
                    border,
                    code,
                ),
                name,
                "land_port_of_entry",
                country_code="US",
                parent_id=parent_id,
                latitude=latitude,
                longitude=longitude,
            )


EIA_REGIONS = [
    ("R10", "East Coast", None),
    ("R1X", "New England", "R10"),
    ("R1Y", "Central Atlantic", "R10"),
    ("R1Z", "Lower Atlantic", "R10"),
    ("R20", "Midwest", None),
    ("R30", "Gulf Coast", None),
    ("R40", "Rocky Mountain", None),
    ("R50", "West Coast", None),
    ("SCA", "California", "R50"),
    ("R5XCA", "West Coast excluding California", "R50"),
]


def normalize_eia(geography, national_id):

    print("Processing EIA geographic references")

    for code, name, parent in EIA_REGIONS:

        parent_id = (
            geography_id("EIA_REGION", parent)
            if parent
            else national_id
        )

        add_geography(
            geography,
            "EIA_REGION",
            code,
            name,
            "fuel_price_region",
            country_code="US",
            state_code=(
                "CA" if code == "SCA" else None
            ),
            parent_id=parent_id,
        )


def validate_relationships(geography):

    for identifier, record in geography.items():

        parent = record["parent_geography_id"]

        if parent is not None and parent not in geography:

            raise RuntimeError(
                f"Missing geographic parent: {identifier}"
            )

        visited = {identifier}

        while parent is not None:

            if parent in visited:

                raise RuntimeError(
                    f"Geographic parent cycle: {identifier}"
                )

            visited.add(parent)

            parent = geography[parent][
                "parent_geography_id"
            ]


def build_table(name, records):

    table = pa.Table.from_pylist(
        [
            records[key]
            for key in sorted(records)
        ],
        schema=get_schema(name),
    )

    validate_table(name, table)

    return table


def main():

    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    args = parser.parse_args()

    catalog_path = (
        PROCESSED
        / "catalog"
        / args.catalog_id
        / "source_catalog.json"
    )

    catalog = json.loads(
        catalog_path.read_text(encoding="utf-8")
    )

    if catalog["catalog_id"] != args.catalog_id:

        raise RuntimeError("Incorrect catalog identity")

    if catalog["model_version"] != MODEL_VERSION:

        raise RuntimeError(
            "Analytical model version mismatch"
        )

    geography = {}
    commodities = {}
    issues = []

    national_id = add_geography(
        geography,
        "COUNTRY",
        "US",
        "United States",
        "country",
        country_code="US",
    )

    normalize_usda(
        catalog,
        geography,
        commodities,
    )

    normalize_faf(
        catalog,
        geography,
        commodities,
        national_id,
    )

    normalize_border(
        catalog,
        geography,
        national_id,
        issues,
    )

    normalize_eia(
        geography,
        national_id,
    )

    validate_relationships(geography)

    tables = {
        "dim_geography": build_table(
            "dim_geography",
            geography,
        ),
        "dim_commodity": build_table(
            "dim_commodity",
            commodities,
        ),
    }

    parent = PROCESSED / "reference"

    parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = parent / args.catalog_id

    if destination.exists():

        for name, table in tables.items():

            existing = pq.read_table(
                destination / f"{name}.parquet"
            )

            validate_table(name, existing)

            if not existing.equals(table):

                raise RuntimeError(
                    f"Existing dimension differs: {name}"
                )

        saved_issues = json.loads(
            (
                destination / "reference_issues.json"
            ).read_text(encoding="utf-8")
        )

        if saved_issues != issues:

            raise RuntimeError(
                "Existing reference issue report differs"
            )

        print("Identical reference release already exists.")

    else:

        with tempfile.TemporaryDirectory(
            prefix=".reference-",
            dir=parent,
        ) as temporary:

            staging = Path(temporary) / "release"

            staging.mkdir()

            for name, table in tables.items():

                output = staging / f"{name}.parquet"

                pq.write_table(
                    table,
                    output,
                    compression="zstd",
                )

                restored = pq.read_table(output)

                validate_table(name, restored)

                if not restored.equals(table):

                    raise RuntimeError(
                        f"Round-trip failure: {name}"
                    )

            (
                staging / "reference_issues.json"
            ).write_text(
                json.dumps(issues, indent=2),
                encoding="utf-8",
            )

            staging.rename(destination)

    print("\n===== REFERENCE DIMENSION SUMMARY =====")

    geographic_df = tables[
        "dim_geography"
    ].to_pandas()

    commodity_df = tables[
        "dim_commodity"
    ].to_pandas()

    print("\nGeographic entities:")

    print(
        geographic_df.groupby(
            [
                "geography_system",
                "geography_type",
            ],
            dropna=False,
        ).size().to_string()
    )

    print("\nCommodity classifications:")

    print(
        commodity_df.groupby(
            "classification_system"
        ).size().to_string()
    )

    print(f"\nTotal geography: {len(geography):,}")
    print(f"Total commodities: {len(commodities):,}")
    print(f"Reference issues: {len(issues):,}")

    print(f"\nOutput: {destination}")

    print("\n===== REFERENCE DIMENSIONS COMPLETE =====")


if __name__ == "__main__":
    main()
