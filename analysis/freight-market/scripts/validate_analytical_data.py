import argparse
import json
import math
from collections import Counter, defaultdict
from pathlib import Path

import pyarrow as pa
import pyarrow.compute as pc
import pyarrow.parquet as pq

from analytical_model import (
    MODEL_VERSION,
    get_schema,
    validate_table,
)

from source_catalog import checksum


ROOT = Path(__file__).resolve().parents[1]

BATCH_SIZE = 100_000


DIMENSIONS = {
    "dim_source_release": (
        "catalog",
        "source_release_id",
        8,
    ),
    "dim_geography": (
        "reference",
        "geography_id",
        799,
    ),
    "dim_commodity": (
        "reference",
        "commodity_id",
        733,
    ),
    "dim_indicator": (
        "indicator",
        "indicator_id",
        37,
    ),
}


FACTS = [
    (
        "usda",
        "fact_agricultural_volume",
        "fact_agricultural_volume",
        1_080_515,
    ),
    (
        "usda",
        "fact_agricultural_rate",
        "fact_agricultural_rate",
        44_156,
    ),
    (
        "faf",
        "fact_freight_flow_faf5",
        "fact_freight_flow",
        4_268_820,
    ),
    (
        "faf",
        "fact_freight_flow_faf6",
        "fact_freight_flow",
        732_981,
    ),
    (
        "market_indicators",
        "fact_border_crossing",
        "fact_border_crossing",
        40_769,
    ),
    (
        "market_indicators",
        "fact_fuel_price",
        "fact_fuel_price",
        4_906,
    ),
    (
        "market_indicators",
        "fact_transportation_indicator",
        "fact_transportation_indicator",
        840,
    ),
    (
        "market_indicators",
        "fact_trucking_price_index",
        "fact_trucking_price_index",
        415,
    ),
]


EXPECTED_FAF_WEIGHTS = {
    ("5.7.1", 2020): 12_436_962.132,
    ("5.7.1", 2021): 12_728_501.684,
    ("5.7.1", 2022): 12_667_943.305,
    ("5.7.1", 2023): 12_741_506.919,
    ("5.7.1", 2024): 12_843_949.218,
    ("6.0", 2022): 12_201_360.887,
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def validate_sources(catalog):

    print("\n===== SOURCE ARTIFACT INTEGRITY =====")

    verified = {}

    release_files = defaultdict(set)

    for source in catalog["sources"]:

        release_id = source["source_release_id"]

        for artifact in source["artifacts"]:

            relative_path = artifact["path"]

            path = ROOT / relative_path

            require(
                path.is_file(),
                f"Missing source artifact: {path}",
            )

            require(
                path.stat().st_size == artifact["bytes"],
                f"Source size mismatch: {path}",
            )

            if relative_path not in verified:

                verified[relative_path] = checksum(path)

            require(
                verified[relative_path]
                == artifact["sha256"],
                f"Source checksum mismatch: {path}",
            )

            if artifact["role"] == "data":

                release_files[release_id].add(
                    relative_path
                )

        print(
            f"PASS | {source['source_key']}"
        )

    print(
        f"\nVerified source artifacts: "
        f"{len(verified):,}"
    )

    return release_files


def validate_dimensions(catalog_id):

    print("\n===== ANALYTICAL DIMENSIONS =====")

    dimensions = {}

    for name, definition in DIMENSIONS.items():

        directory, key, expected = definition

        path = (
            ROOT
            / "processed"
            / directory
            / catalog_id
            / f"{name}.parquet"
        )

        table = pq.read_table(path)

        validate_table(
            name,
            table,
        )

        require(
            table.num_rows == expected,
            f"Dimension count mismatch: {name}",
        )

        require(
            table[key].null_count == 0,
            f"Null dimension key: {name}",
        )

        unique = pc.unique(
            table[key]
        )

        require(
            len(unique) == table.num_rows,
            f"Duplicate dimension key: {name}",
        )

        dimensions[name] = {
            "table": table,
            "keys": unique,
        }

        print(
            f"PASS | {name:25s} "
            f"{table.num_rows:>10,}"
        )

    geography = dimensions[
        "dim_geography"
    ]["table"]

    geography_keys = dimensions[
        "dim_geography"
    ]["keys"]

    validate_reference(
        geography["parent_geography_id"],
        geography_keys,
        "geographic parent",
    )

    print("PASS | Geographic parent references")

    return dimensions


def validate_reference(values, allowed, name):

    unknown = pc.and_(
        pc.is_valid(values),
        pc.invert(
            pc.is_in(
                values,
                value_set=allowed,
            )
        ),
    )

    require(
        not pc.any(unknown).as_py(),
        f"Unresolved reference: {name}",
    )


def validate_lineage(table, release_files):

    release_values = table[
        "source_release_id"
    ]

    file_values = table[
        "source_file"
    ]

    for release_id in pc.unique(
        release_values
    ).to_pylist():

        require(
            release_id in release_files,
            f"Unknown lineage release: {release_id}",
        )

        selected = pc.filter(
            file_values,
            pc.equal(
                release_values,
                release_id,
            ),
        )

        observed_files = set(
            pc.unique(selected).to_pylist()
        )

        require(
            observed_files.issubset(
                release_files[release_id]
            ),
            f"Invalid source-file relationship: "
            f"{release_id} | {observed_files}",
        )

    rows = table["source_rows"]

    require(
        rows.null_count == 0,
        "Missing source row lineage",
    )

    lengths = pc.list_value_length(
        rows
    )

    require(
        not pc.any(
            pc.less_equal(lengths, 0)
        ).as_py(),
        "Empty source row lineage",
    )

    flattened = pc.list_flatten(rows)

    require(
        flattened.null_count == 0,
        "Null source row ordinal",
    )

    require(
        not pc.any(
            pc.less_equal(flattened, 0)
        ).as_py(),
        "Invalid source row ordinal",
    )

    partitions = table[
        "source_partition"
    ]

    require(
        partitions.null_count == 0,
        "Null source partition",
    )

    require(
        not pc.any(
            pc.equal(
                pc.utf8_trim_whitespace(partitions),
                "",
            )
        ).as_py(),
        "Empty source partition",
    )


def collect_quality_flags(table, counts):

    flags = table["quality_flags"]

    require(
        flags.null_count == 0,
        "Null quality flag collection",
    )

    flattened = pc.list_flatten(
        flags
    )

    require(
        flattened.null_count == 0,
        "Null quality flag",
    )

    for item in pc.value_counts(
        flattened
    ).to_pylist():

        counts[item["values"]] += (
            item["counts"]
        )


def collect_faf_weights(
    table,
    annual_weights,
):

    aggregated = table.group_by(
        [
            "faf_version",
            "year",
        ]
    ).aggregate([
        (
            "weight_thousand_short_tons",
            "sum",
        )
    ])

    for row in aggregated.to_pylist():

        key = (
            row["faf_version"],
            row["year"],
        )

        annual_weights[key] += row[
            "weight_thousand_short_tons_sum"
        ]


def validate_fact(
    catalog_id,
    definition,
    dimensions,
    release_files,
    annual_weights,
):

    directory, filename, name, expected = (
        definition
    )

    path = (
        ROOT
        / "processed"
        / "facts"
        / catalog_id
        / directory
        / f"{filename}.parquet"
    )

    print(f"\n===== {filename.upper()} =====")

    parquet = pq.ParquetFile(path)

    schema = get_schema(name)

    require(
        parquet.schema_arrow.equals(schema),
        f"Persisted schema mismatch: {filename}",
    )

    require(
        parquet.metadata.num_rows == expected,
        f"Persisted record count mismatch: {filename}",
    )

    geography_ids = dimensions[
        "dim_geography"
    ]["keys"]

    commodity_ids = dimensions[
        "dim_commodity"
    ]["keys"]

    indicator_ids = dimensions[
        "dim_indicator"
    ]["keys"]

    release_ids = dimensions[
        "dim_source_release"
    ]["keys"]

    counts = Counter()

    observed = 0

    reference_fields = set()

    for batch in parquet.iter_batches(
        batch_size=BATCH_SIZE
    ):

        table = pa.Table.from_batches(
            [batch]
        )

        validate_table(
            name,
            table,
        )

        for field in table.column_names:

            if field.endswith("geography_id"):

                allowed = geography_ids

            elif field.endswith("commodity_id"):

                allowed = commodity_ids

            elif field.endswith("indicator_id"):

                allowed = indicator_ids

            elif field == "source_release_id":

                allowed = release_ids

            else:
                continue

            validate_reference(
                table[field],
                allowed,
                field,
            )

            reference_fields.add(field)

        validate_lineage(
            table,
            release_files,
        )

        collect_quality_flags(
            table,
            counts,
        )

        if name == "fact_freight_flow":

            collect_faf_weights(
                table,
                annual_weights,
            )

        observed += table.num_rows

    require(
        observed == expected,
        f"Read-back count mismatch: {filename}",
    )

    print(
        f"Expected records:  {expected:>12,}"
    )

    print(
        f"Validated records: {observed:>12,}"
    )

    print("Schema validation: PASS")
    print("Reference validation: PASS")
    print("Lineage validation: PASS")

    print("\nValidated reference fields:")

    for field in sorted(reference_fields):
        print(f"  {field}")

    print("\nQuality flags:")

    if not counts:
        print("  None")

    for flag, count in sorted(counts.items()):

        print(
            f"  {flag:45s} {count:>12,}"
        )

    return {
        "table": name,
        "file": path.relative_to(ROOT).as_posix(),
        "records": observed,
        "reference_fields": sorted(reference_fields),
        "quality_flags": dict(counts),
        "bytes": path.stat().st_size,
        "sha256": checksum(path),
        "status": "PASS",
    }


def reconcile_faf(annual_weights):

    print("\n===== FAF RECONCILIATION =====")

    require(
        set(annual_weights)
        == set(EXPECTED_FAF_WEIGHTS),
        "Unexpected FAF version/year combinations",
    )

    result = []

    for key, expected in sorted(
        EXPECTED_FAF_WEIGHTS.items()
    ):

        version, year = key

        actual = annual_weights[key]

        require(
            math.isclose(
                actual,
                expected,
                rel_tol=0,
                abs_tol=0.01,
            ),
            f"Persisted FAF weight mismatch: "
            f"{version} | {year}",
        )

        print(
            f"PASS | FAF {version:6s} | "
            f"{year} | {actual:>18,.3f}"
        )

        result.append({
            "faf_version": version,
            "year": year,
            "weight_thousand_short_tons": actual,
            "status": "PASS",
        })

    return result


def main():

    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    args = parser.parse_args()

    catalog_id = args.catalog_id

    catalog = json.loads(
        (
            ROOT
            / "processed"
            / "catalog"
            / catalog_id
            / "source_catalog.json"
        ).read_text()
    )

    require(
        catalog["catalog_id"] == catalog_id,
        "Catalog identifier mismatch",
    )

    require(
        catalog["model_version"] == MODEL_VERSION,
        "Analytical model version mismatch",
    )

    print(
        "===== CHARRON ANALYTICAL INTEGRITY VALIDATION ====="
    )

    print(f"Catalog: {catalog_id}")
    print(f"Model version: {MODEL_VERSION}")

    release_files = validate_sources(
        catalog
    )

    dimensions = validate_dimensions(
        catalog_id
    )

    require(
        set(release_files)
        == set(
            dimensions[
                "dim_source_release"
            ]["keys"].to_pylist()
        ),
        "Catalog and release dimension mismatch",
    )

    annual_weights = defaultdict(float)

    results = []

    for definition in FACTS:

        results.append(
            validate_fact(
                catalog_id,
                definition,
                dimensions,
                release_files,
                annual_weights,
            )
        )

    faf_reconciliation = reconcile_faf(
        annual_weights
    )

    total_records = sum(
        item["records"]
        for item in results
    )

    require(
        total_records == 6_173_402,
        "Total analytical record count mismatch",
    )

    output = (
        ROOT
        / "results"
        / "validation"
        / catalog_id
    )

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    validation = {
        "catalog_id": catalog_id,
        "model_version": MODEL_VERSION,
        "status": "PASS",
        "dimension_counts": {
            name: definition["table"].num_rows
            for name, definition in dimensions.items()
        },
        "fact_files": results,
        "faf_reconciliation": faf_reconciliation,
        "total_fact_records": total_records,
    }

    destination = (
        output / "analytical_validation.json"
    )

    temporary = destination.with_suffix(
        ".json.part"
    )

    temporary.write_text(
        json.dumps(validation, indent=2),
        encoding="utf-8",
    )

    temporary.replace(destination)

    print("\n===== FINAL VALIDATION SUMMARY =====")

    print(
        f"Dimension tables: {len(dimensions)}"
    )

    print(
        f"Logical fact tables: "
        f"{len(set(item['table'] for item in results))}"
    )

    print(
        f"Physical fact files: {len(results)}"
    )

    print(
        f"Validated fact records: {total_records:,}"
    )

    print(f"Validation report: {destination}")

    print("\n===== ANALYTICAL INTEGRITY: PASS =====")


if __name__ == "__main__":
    main()
