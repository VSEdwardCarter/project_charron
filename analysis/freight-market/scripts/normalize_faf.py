import argparse
import json
import math
import tempfile
import zipfile
from collections import Counter
from functools import lru_cache
from pathlib import Path

import numpy as np
import pandas as pd
import pyarrow as pa
import pyarrow.parquet as pq

from analytical_model import (
    MODEL_VERSION,
    get_schema,
    validate_table,
)

from reference_dimensions import (
    geography_id,
    commodity_id,
    numeric_code,
    get_source_files,
)


ROOT = Path(__file__).resolve().parents[1]

TABLE_NAME = "fact_freight_flow"

CHUNK_SIZE = 100_000

SCHEMA = get_schema(TABLE_NAME)


DATASETS = {
    "faf5": {
        "version": "5.7.1",
        "years": list(range(2020, 2025)),
        "base_year": 2017,
        "distance_band": True,
        "current_value": True,
        "ton_miles": True,
        "expected_raw_rows": 2_494_901,
        "expected_truck_rows": 853_764,
        "expected_weights": {
            2020: 12_436_962.132,
            2021: 12_728_501.684,
            2022: 12_667_943.305,
            2023: 12_741_506.919,
            2024: 12_843_949.218,
        },
    },
    "faf6": {
        "version": "6.0",
        "years": [2022],
        "base_year": 2022,
        "distance_band": False,
        "current_value": False,
        "ton_miles": False,
        "expected_raw_rows": 1_921_887,
        "expected_truck_rows": 732_981,
        "expected_weights": {
            2022: 12_201_360.887,
        },
    },
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


@lru_cache(maxsize=None)
def resolve_geography(system, code, version):

    return geography_id(
        system,
        numeric_code(code, 3),
        version,
    )


@lru_cache(maxsize=None)
def resolve_commodity(code, version):

    return commodity_id(
        "FAF_SCTG2",
        numeric_code(code, 2),
        version,
    )


def geography_column(
    values,
    system,
    version,
    allowed,
    nullable=False,
):

    if not nullable:

        require(
            not values.isna().any(),
            f"Missing required geography: {system}",
        )

    mapped = values.map(
        lambda value: (
            None
            if pd.isna(value)
            else resolve_geography(
                system,
                value,
                version,
            )
        )
    )

    unknown = set(mapped.dropna()) - allowed

    require(
        not unknown,
        f"Unresolved geography identifiers: {unknown}",
    )

    return mapped


def commodity_column(
    values,
    version,
    allowed,
):

    require(
        not values.isna().any(),
        "Missing commodity classification",
    )

    mapped = values.map(
        lambda value: resolve_commodity(
            value,
            version,
        )
    )

    unknown = set(mapped.dropna()) - allowed

    require(
        not unknown,
        f"Unresolved commodity identifiers: {unknown}",
    )

    return mapped


def numeric_column(values):

    result = pd.to_numeric(
        values,
        errors="raise",
    )

    require(
        not np.isinf(
            result.to_numpy(dtype=float)
        ).any(),
        "Infinite numeric measurement",
    )

    return result


def integer_column(values):

    return numeric_column(values).astype("Int32")


def estimate_type(source_key, year):

    if source_key == "faf6":
        return "benchmark_estimate"

    if year == 2024:
        return "preliminary_annual_estimate"

    return "final_annual_estimate"


def required_columns(spec):

    columns = [
        "fr_orig",
        "dms_orig",
        "dms_dest",
        "fr_dest",
        "fr_inmode",
        "dms_mode",
        "fr_outmode",
        "sctg2",
        "trade_type",
    ]

    if spec["distance_band"]:
        columns.append("dist_band")

    for year in spec["years"]:

        columns.extend([
            f"tons_{year}",
            f"value_{year}",
        ])

        if spec["current_value"]:
            columns.append(f"current_value_{year}")

        if spec["ton_miles"]:
            columns.append(f"tmiles_{year}")

    return columns


def optional_measurement(frame, column):

    if column not in frame.columns:
        return [None] * len(frame)

    return numeric_column(frame[column])


def normalize_dataset(
    catalog,
    source_key,
    destination,
    allowed_geography,
    allowed_commodity,
):

    spec = DATASETS[source_key]

    version = spec["version"]

    source = next(
        item
        for item in catalog["sources"]
        if item["source_key"].lower() == source_key
    )

    archives = [
        path
        for path in get_source_files(
            catalog,
            source_key,
        )
        if path.suffix.lower() == ".zip"
    ]

    require(
        len(archives) == 1,
        f"Expected one archive for {source_key}",
    )

    archive = archives[0]

    raw_rows = 0
    truck_rows = 0
    normalized_rows = 0

    annual_weights = Counter()
    annual_trade_weights = Counter()
    annual_records = Counter()
    quality_counts = Counter()
    trade_counts = Counter()

    print(f"\n===== {source_key.upper()} =====")
    print(f"Archive: {archive.name}")
    print(f"Version: {version}")

    with zipfile.ZipFile(archive) as zipped:

        members = [
            name
            for name in zipped.namelist()
            if name.lower().endswith(".csv")
        ]

        require(
            len(members) == 1,
            f"Expected one CSV in {archive.name}",
        )

        member = members[0]

        with (
            zipped.open(member) as stream,
            pq.ParquetWriter(
                destination,
                SCHEMA,
                compression="zstd",
            ) as writer,
        ):

            reader = pd.read_csv(
                stream,
                usecols=required_columns(spec),
                chunksize=CHUNK_SIZE,
                low_memory=False,
            )

            for chunk in reader:

                truck_mask = (
                    chunk["dms_mode"] == 1
                ).to_numpy()

                row_numbers = (
                    raw_rows
                    + np.flatnonzero(truck_mask)
                    + 1
                )

                raw_rows += len(chunk)

                truck = (
                    chunk.loc[truck_mask]
                    .reset_index(drop=True)
                )

                count = len(truck)

                if count == 0:
                    continue

                truck_rows += count

                nulls = [None] * count

                trade = integer_column(
                    truck["trade_type"]
                )

                require(
                    trade.isin([1, 2, 3]).all(),
                    "Unexpected trade type",
                )

                trade_counts.update(
                    int(value) for value in trade
                )

                common = {
                    "faf_version": [version] * count,

                    "origin_geography_id":
                        geography_column(
                            truck["dms_orig"],
                            "FAF_DOMESTIC",
                            version,
                            allowed_geography,
                        ),

                    "destination_geography_id":
                        geography_column(
                            truck["dms_dest"],
                            "FAF_DOMESTIC",
                            version,
                            allowed_geography,
                        ),

                    "foreign_origin_geography_id":
                        geography_column(
                            truck["fr_orig"],
                            "FAF_FOREIGN",
                            version,
                            allowed_geography,
                            nullable=True,
                        ),

                    "foreign_destination_geography_id":
                        geography_column(
                            truck["fr_dest"],
                            "FAF_FOREIGN",
                            version,
                            allowed_geography,
                            nullable=True,
                        ),

                    "commodity_id":
                        commodity_column(
                            truck["sctg2"],
                            version,
                            allowed_commodity,
                        ),

                    "domestic_mode_code":
                        integer_column(
                            truck["dms_mode"]
                        ),

                    "foreign_inbound_mode_code":
                        integer_column(
                            truck["fr_inmode"]
                        ),

                    "foreign_outbound_mode_code":
                        integer_column(
                            truck["fr_outmode"]
                        ),

                    "trade_type_code": trade,

                    "distance_band_code": (
                        integer_column(
                            truck["dist_band"]
                        )
                        if spec["distance_band"]
                        else nulls
                    ),

                    "constant_value_base_year":
                        [spec["base_year"]] * count,

                    "source_release_id":
                        [source["source_release_id"]] * count,

                    "source_file":
                        [archive.relative_to(ROOT).as_posix()]
                        * count,

                    "source_partition":
                        [member] * count,

                    "source_rows": [
                        [int(number)]
                        for number in row_numbers
                    ],
                }

                for year in spec["years"]:

                    weights = numeric_column(
                        truck[f"tons_{year}"]
                    )

                    constant_values = numeric_column(
                        truck[f"value_{year}"]
                    )

                    flags = [
                        []
                        for _ in range(count)
                    ]

                    checks = {
                        "MISSING_WEIGHT":
                            weights.isna(),

                        "NEGATIVE_WEIGHT":
                            weights.lt(0),

                        "REPORTED_ZERO_WEIGHT":
                            weights.eq(0),

                        "MISSING_CONSTANT_VALUE":
                            constant_values.isna(),

                        "NEGATIVE_CONSTANT_VALUE":
                            constant_values.lt(0),
                    }

                    for flag, mask in checks.items():

                        positions = np.flatnonzero(
                            mask.fillna(False).to_numpy(
                                dtype=bool
                            )
                        )

                        quality_counts[flag] += len(
                            positions
                        )

                        for position in positions:
                            flags[position].append(flag)

                    data = {
                        **common,

                        "year": [year] * count,

                        "estimate_type": [
                            estimate_type(source_key, year)
                        ] * count,

                        "weight_thousand_short_tons":
                            weights,

                        "constant_value_million_usd":
                            constant_values,

                        "current_value_million_usd":
                            optional_measurement(
                                truck,
                                f"current_value_{year}",
                            ),

                        "million_ton_miles":
                            optional_measurement(
                                truck,
                                f"tmiles_{year}",
                            ),

                        "quality_flags": flags,
                    }

                    table = pa.Table.from_pydict(
                        data,
                        schema=SCHEMA,
                    )

                    validate_table(
                        TABLE_NAME,
                        table,
                    )

                    writer.write_table(table)

                    normalized_rows += table.num_rows

                    annual_records[year] += (
                        table.num_rows
                    )

                    annual_weights[year] += float(
                        weights.sum()
                    )

                    for trade_code in [1, 2, 3]:

                        subtotal = weights.loc[
                            trade == trade_code
                        ].sum()

                        annual_trade_weights[
                            year,
                            trade_code,
                        ] += float(subtotal)

                print(
                    f"Raw: {raw_rows:>10,} | "
                    f"Truck: {truck_rows:>10,} | "
                    f"Normalized: {normalized_rows:>10,}",
                    flush=True,
                )

    expected_normalized = (
        spec["expected_truck_rows"]
        * len(spec["years"])
    )

    require(
        raw_rows == spec["expected_raw_rows"],
        "Raw record count differs from assessed baseline",
    )

    require(
        truck_rows == spec["expected_truck_rows"],
        "Truck record count differs from assessed baseline",
    )

    require(
        normalized_rows == expected_normalized,
        "Normalized record count mismatch",
    )

    require(
        quality_counts["MISSING_WEIGHT"] == 0,
        "Unexpected missing freight weights",
    )

    require(
        quality_counts["NEGATIVE_WEIGHT"] == 0,
        "Unexpected negative freight weights",
    )

    persisted = pq.ParquetFile(destination)

    require(
        persisted.metadata.num_rows == normalized_rows,
        "Persisted Parquet record count mismatch",
    )

    require(
        persisted.schema_arrow.equals(SCHEMA),
        "Persisted Parquet schema mismatch",
    )

    print("\n===== ANNUAL WEIGHT RECONCILIATION =====")

    annual_summary = []

    for year in spec["years"]:

        total = annual_weights[year]

        expected = spec["expected_weights"][year]

        require(
            math.isclose(
                total,
                expected,
                rel_tol=0,
                abs_tol=0.01,
            ),
            f"Annual freight weight mismatch: {year}",
        )

        require(
            annual_records[year]
            == spec["expected_truck_rows"],
            f"Annual record count mismatch: {year}",
        )

        print(
            f"{year}: {total:,.3f} thousand tons | PASS"
        )

        annual_summary.append({
            "year": year,
            "estimate_type": estimate_type(
                source_key,
                year,
            ),
            "records": annual_records[year],
            "weight_thousand_short_tons": total,
            "domestic": annual_trade_weights[year, 1],
            "import": annual_trade_weights[year, 2],
            "export": annual_trade_weights[year, 3],
        })

    print("\n===== TRADE TYPE COVERAGE =====")

    for code, name in [
        (1, "Domestic"),
        (2, "Import"),
        (3, "Export"),
    ]:

        print(
            f"{name:12s} {trade_counts[code]:>12,}"
        )

    print("\n===== QUALITY FLAGS =====")

    for flag, count in sorted(
        quality_counts.items()
    ):

        print(f"{flag:40s} {count:>12,}")

    return {
        "source_key": source_key,
        "source_release_id": source["source_release_id"],
        "faf_version": version,
        "raw_records": raw_rows,
        "truck_records": truck_rows,
        "normalized_records": normalized_rows,
        "annual_summary": annual_summary,
        "quality_flags": dict(quality_counts),
        "file": destination.name,
        "bytes": destination.stat().st_size,
    }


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

    reference = (
        ROOT
        / "processed"
        / "reference"
        / catalog_id
    )

    geography = pq.read_table(
        reference / "dim_geography.parquet"
    )

    commodities = pq.read_table(
        reference / "dim_commodity.parquet"
    )

    allowed_geography = set(
        geography["geography_id"].to_pylist()
    )

    allowed_commodity = set(
        commodities["commodity_id"].to_pylist()
    )

    parent = (
        ROOT
        / "processed"
        / "facts"
        / catalog_id
    )

    parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    output = parent / "faf"

    require(
        not output.exists(),
        f"Output already exists: {output}",
    )

    manifest = {
        "catalog_id": catalog_id,
        "model_version": MODEL_VERSION,
        "domestic_mode_scope": "truck",
        "trade_types": [1, 2, 3],
        "datasets": [],
    }

    print("===== FAF FREIGHT NORMALIZATION =====")

    with tempfile.TemporaryDirectory(
        dir=parent
    ) as temporary:

        staging = Path(temporary) / "faf"

        staging.mkdir()

        for source_key in DATASETS:

            result = normalize_dataset(
                catalog,
                source_key,
                staging / (
                    f"fact_freight_flow_{source_key}.parquet"
                ),
                allowed_geography,
                allowed_commodity,
            )

            manifest["datasets"].append(result)

        manifest["total_normalized_records"] = sum(
            item["normalized_records"]
            for item in manifest["datasets"]
        )

        (
            staging / "manifest.json"
        ).write_text(
            json.dumps(manifest, indent=2),
            encoding="utf-8",
        )

        staging.rename(output)

    print("\n===== NORMALIZATION SUMMARY =====")

    for item in manifest["datasets"]:

        print(
            f'{item["source_key"]:10s} '
            f'{item["normalized_records"]:>12,} records '
            f'{item["bytes"]:>15,} bytes'
        )

    print(
        f'\nTotal records: '
        f'{manifest["total_normalized_records"]:,}'
    )

    print(f"Output: {output}")

    print("\n===== FAF NORMALIZATION COMPLETE =====")


if __name__ == "__main__":
    main()
