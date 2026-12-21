import argparse
import json
import tempfile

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
    volume_district_code,
    rate_origin_code,
    rate_destination_code,
    get_source_files,
)

from source_catalog import checksum


ROOT = Path(__file__).resolve().parents[1]
PROCESSED = ROOT / "processed"


@lru_cache(maxsize=None)
def volume_geography(region, origin, district):

    return geography_id(
        "USDA_VOLUME",
        volume_district_code(
            region,
            origin,
            district,
        ),
    )


@lru_cache(maxsize=None)
def rate_origin_geography(region, origin):

    return geography_id(
        "USDA_RATE",
        rate_origin_code(region, origin),
    )


@lru_cache(maxsize=None)
def rate_destination_geography(destination):

    return geography_id(
        "USDA_RATE",
        rate_destination_code(destination),
    )


@lru_cache(maxsize=None)
def commodity_reference(system, commodity):

    return commodity_id(system, commodity)


def parse_dates(values):

    dates = pd.to_datetime(
        values,
        format="mixed",
        errors="raise",
    )

    if dates.isna().any():

        raise RuntimeError("Missing observation dates")

    return dates


def numeric(values):

    result = pd.to_numeric(
        values,
        errors="coerce",
    )

    invalid = values.notna() & result.isna()

    if invalid.any():

        raise RuntimeError(
            f"Non-numeric source values: "
            f"{values.loc[invalid].head().tolist()}"
        )

    finite_values = result.dropna().to_numpy(
        dtype=float
    )

    if not np.isfinite(finite_values).all():

        raise RuntimeError(
            "Non-finite numeric observations"
        )

    return result


def add_flags(flags, condition, label):

    mask = np.asarray(
        condition.fillna(False),
        dtype=bool,
    )

    for index in np.flatnonzero(mask):

        flags[index].append(label)


def validate_references(values, allowed, field):

    missing = set(values) - allowed

    if missing:

        raise RuntimeError(
            f"Unresolved {field}: "
            f"{list(missing)[:10]}"
        )


def source_entry(catalog, source_key):

    matches = [
        source
        for source in catalog["sources"]
        if source["source_key"] == source_key
    ]

    if len(matches) != 1:

        raise RuntimeError(
            f"Invalid source selection: {source_key}"
        )

    return matches[0]


def source_counts(source):

    manifest = json.loads(
        (
            ROOT / source["manifest_path"]
        ).read_text(encoding="utf-8")
    )

    return {
        entry["file"]: entry["records"]
        for entry in manifest["datasets"]
    }


def lineage(path, release_id, count, flags):

    return {
        "source_release_id": [release_id] * count,
        "source_file": [
            str(path.relative_to(ROOT))
        ] * count,
        "source_partition": ["csv"] * count,

        # One-based data-record ordinal.
        # The CSV header is excluded.

        "source_rows": [
            [index]
            for index in range(1, count + 1)
        ],
        "quality_flags": flags,
    }


def normalize_volume(
    df,
    path,
    release_id,
    geography_ids,
    commodity_ids,
):

    count = len(df)

    flags = [
        [] for _ in range(count)
    ]

    dates = parse_dates(df["date"])

    week_ending = parse_dates(
        df["tuesday_week_ending"]
    )

    values = numeric(df["tenkunits"])

    if not dates.dt.year.between(
        2020, 2026
    ).all():

        raise RuntimeError(
            "Volume observation outside assessment period"
        )

    origin_ids = [
        volume_geography(
            str(region).strip(),
            str(origin).strip(),
            str(district).strip(),
        )
        for region, origin, district in zip(
            df["region"],
            df["origin"],
            df["district"],
        )
    ]

    commodities = [
        commodity_reference(
            "USDA_VOLUME",
            str(commodity).strip(),
        )
        for commodity in df["commodity"]
    ]

    validate_references(
        origin_ids,
        geography_ids,
        "volume geography",
    )

    validate_references(
        commodities,
        commodity_ids,
        "volume commodity",
    )

    add_flags(
        flags,
        values.isna(),
        "MISSING_VOLUME",
    )

    add_flags(
        flags,
        values < 0,
        "NEGATIVE_VOLUME_POSSIBLE_CORRECTION",
    )

    add_flags(
        flags,
        values == 0,
        "REPORTED_ZERO_VOLUME",
    )

    add_flags(
        flags,
        week_ending.dt.dayofweek != 1,
        "UNEXPECTED_WEEK_ENDING_DAY",
    )

    add_flags(
        flags,
        dates.dt.year != df["year"],
        "SOURCE_REPORTING_YEAR_DIFFERS",
    )

    marketing_seasons = pd.to_numeric(
        df["season"],
        errors="raise",
    )

    invalid_seasons = (
        marketing_seasons.isna()
        | ~marketing_seasons.between(1, 9999)
        | marketing_seasons.mod(1).ne(0)
    )

    if invalid_seasons.any():

        raise RuntimeError(
            f"Invalid source marketing seasons: "
            f"{int(invalid_seasons.sum()):,}"
        )

    marketing_seasons = marketing_seasons.astype("int32")

    duplicate_keys = df.duplicated(
        subset=[
            "date",
            "region",
            "origin",
            "district",
            "commodity",
            "mode",
            "season",
        ],
        keep=False,
    )

    add_flags(
        flags,
        duplicate_keys,
        "REPEATED_BUSINESS_KEY",
    )

    data = {
        "observation_date": dates.dt.date,
        "week_ending_date": week_ending.dt.date,
        "origin_geography_id": origin_ids,
        "commodity_id": commodities,
        "transportation_mode": df["mode"],
        "source_marketing_season": marketing_seasons,
        "source_volume_tenkunits": values,
        **lineage(
            path,
            release_id,
            count,
            flags,
        ),
    }

    table = pa.Table.from_pydict(
        data,
        schema=get_schema(
            "fact_agricultural_volume"
        ),
    )

    summary = {
        "records": count,
        "valid_volume": int(values.notna().sum()),
        "missing_volume": int(values.isna().sum()),
        "negative_volume": int((values < 0).sum()),
        "zero_volume": int((values == 0).sum()),
        "first_date": str(dates.min().date()),
        "last_date": str(dates.max().date()),
    }

    return table, flags, summary


def normalize_rate(
    df,
    path,
    release_id,
    geography_ids,
    commodity_ids,
):

    count = len(df)

    flags = [
        [] for _ in range(count)
    ]

    dates = parse_dates(df["date"])

    if not dates.dt.year.between(
        2020, 2026
    ).all():

        raise RuntimeError(
            "Rate observation outside assessment period"
        )

    origin_ids = [
        rate_origin_geography(
            str(region).strip(),
            str(origin).strip(),
        )
        for region, origin in zip(
            df["region"],
            df["origin"],
        )
    ]

    destination_ids = [
        rate_destination_geography(
            str(destination).strip()
        )
        for destination in df["destination"]
    ]

    commodities = [
        commodity_reference(
            "USDA_RATE",
            str(commodity).strip(),
        )
        for commodity in df["commodity"]
    ]

    validate_references(
        origin_ids,
        geography_ids,
        "rate origin",
    )

    validate_references(
        destination_ids,
        geography_ids,
        "rate destination",
    )

    validate_references(
        commodities,
        commodity_ids,
        "rate commodity",
    )

    distance = numeric(df["distance"])
    low = numeric(df["weeklow"])
    high = numeric(df["weekhigh"])
    midpoint = numeric(df["midpoint"])
    rpm = numeric(df["rpm"])

    availability = numeric(
        df["availability"]
    ).astype("Int32")

    measurements = {
        "DISTANCE": distance,
        "RATE_LOW": low,
        "RATE_HIGH": high,
        "RATE_MIDPOINT": midpoint,
        "RATE_PER_MILE": rpm,
        "AVAILABILITY": availability,
    }

    for name, values in measurements.items():

        add_flags(
            flags,
            values.isna(),
            f"MISSING_{name}",
        )

    for name, values in [
        ("DISTANCE", distance),
        ("RATE_LOW", low),
        ("RATE_HIGH", high),
        ("RATE_MIDPOINT", midpoint),
        ("RATE_PER_MILE", rpm),
    ]:

        add_flags(
            flags,
            values <= 0,
            f"NONPOSITIVE_{name}",
        )

    add_flags(
        flags,
        ~availability.between(1, 5)
        & availability.notna(),
        "AVAILABILITY_OUTSIDE_SOURCE_SCALE",
    )

    add_flags(
        flags,
        low > high,
        "RATE_LOW_EXCEEDS_HIGH",
    )

    add_flags(
        flags,
        (midpoint < low) | (midpoint > high),
        "MIDPOINT_OUTSIDE_RATE_RANGE",
    )

    add_flags(
        flags,
        dates.dt.dayofweek != 1,
        "UNEXPECTED_WEEK_ENDING_DAY",
    )

    add_flags(
        flags,
        dates.dt.year != df["year"],
        "SOURCE_REPORTING_YEAR_DIFFERS",
    )

    duplicate_keys = df.duplicated(
        subset=[
            "date",
            "region",
            "origin",
            "destination",
            "commodity",
        ],
        keep=False,
    )

    add_flags(
        flags,
        duplicate_keys,
        "REPEATED_BUSINESS_KEY",
    )

    data = {
        "week_ending_date": dates.dt.date,
        "origin_geography_id": origin_ids,
        "destination_geography_id": destination_ids,
        "commodity_id": commodities,
        "transportation_mode": ["TRUCK"] * count,
        "distance_miles": distance,
        "rate_low_usd": low,
        "rate_high_usd": high,
        "rate_midpoint_usd": midpoint,
        "rate_per_mile_usd": rpm,
        "availability_rating": availability,
        **lineage(
            path,
            release_id,
            count,
            flags,
        ),
    }

    table = pa.Table.from_pydict(
        data,
        schema=get_schema(
            "fact_agricultural_rate"
        ),
    )

    summary = {
        "records": count,
        "valid_rpm": int(rpm.notna().sum()),
        "missing_rpm": int(rpm.isna().sum()),
        "missing_distance": int(distance.isna().sum()),
        "missing_midpoint": int(midpoint.isna().sum()),
        "missing_availability": int(
            availability.isna().sum()
        ),
        "first_date": str(dates.min().date()),
        "last_date": str(dates.max().date()),
    }

    return table, flags, summary


def process_source(
    catalog,
    source_key,
    table_name,
    normalize,
    output,
    geography_ids,
    commodity_ids,
):

    source = source_entry(
        catalog,
        source_key,
    )

    expected = source_counts(source)

    files = get_source_files(
        catalog,
        source_key,
    )

    release_id = source["source_release_id"]

    total_records = 0

    summaries = []
    flag_counts = Counter()

    with pq.ParquetWriter(
        output,
        get_schema(table_name),
        compression="zstd",
    ) as writer:

        for path in files:

            print(
                f"Normalizing {path.name}",
                flush=True,
            )

            df = pd.read_csv(
                path,
                low_memory=False,
            )

            if len(df) != expected[path.name]:

                raise RuntimeError(
                    f"Raw record count mismatch: {path.name}"
                )

            table, flags, summary = normalize(
                df,
                path,
                release_id,
                geography_ids,
                commodity_ids,
            )

            records = validate_table(
                table_name,
                table,
            )

            if records != len(df):

                raise RuntimeError(
                    "Normalization was not lossless"
                )

            writer.write_table(table)

            total_records += records

            flag_counts.update(
                flag
                for row_flags in flags
                for flag in row_flags
            )

            summaries.append({
                "source_file": path.name,
                **summary,
            })

            print(
                f"  Validated and written: {records:,}",
                flush=True,
            )

    expected_total = sum(
        expected[path.name]
        for path in files
    )

    parquet = pq.ParquetFile(output)

    if parquet.metadata.num_rows != expected_total:

        raise RuntimeError(
            "Parquet record reconciliation failed"
        )

    if total_records != expected_total:

        raise RuntimeError(
            "Total record reconciliation failed"
        )

    if not parquet.schema_arrow.equals(
        get_schema(table_name)
    ):

        raise RuntimeError(
            "Persisted Parquet schema mismatch"
        )

    return {
        "table": table_name,
        "file": output.name,
        "source_release_id": release_id,
        "expected_records": expected_total,
        "normalized_records": total_records,
        "rejected_records": 0,
        "quality_flags": dict(sorted(flag_counts.items())),
        "partitions": summaries,
        "bytes": output.stat().st_size,
        "sha256": checksum(output),
    }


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

    if (
        catalog["catalog_id"] != args.catalog_id
        or catalog["model_version"] != MODEL_VERSION
    ):

        raise RuntimeError(
            "Catalog identity or model version mismatch"
        )

    references = (
        PROCESSED
        / "reference"
        / args.catalog_id
    )

    geography = pq.read_table(
        references / "dim_geography.parquet"
    )

    commodities = pq.read_table(
        references / "dim_commodity.parquet"
    )

    validate_table(
        "dim_geography",
        geography,
    )

    validate_table(
        "dim_commodity",
        commodities,
    )

    geography_ids = set(
        geography["geography_id"].to_pylist()
    )

    commodity_ids = set(
        commodities["commodity_id"].to_pylist()
    )

    parent = (
        PROCESSED
        / "facts"
        / args.catalog_id
    )

    parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = parent / "usda"

    if destination.exists():

        raise RuntimeError(
            f"USDA normalized release already exists: "
            f"{destination}"
        )

    print("===== USDA FREIGHT NORMALIZATION =====")

    with tempfile.TemporaryDirectory(
        prefix=".usda-",
        dir=parent,
    ) as temporary:

        staging = Path(temporary) / "release"

        staging.mkdir()

        results = []

        for source_key, table_name, normalize in [
            (
                "usda_volumes",
                "fact_agricultural_volume",
                normalize_volume,
            ),
            (
                "usda_rates",
                "fact_agricultural_rate",
                normalize_rate,
            ),
        ]:

            print(f"\n===== {table_name.upper()} =====")

            results.append(
                process_source(
                    catalog,
                    source_key,
                    table_name,
                    normalize,
                    staging / f"{table_name}.parquet",
                    geography_ids,
                    commodity_ids,
                )
            )

        manifest = {
            "catalog_id": args.catalog_id,
            "model_version": MODEL_VERSION,
            "tables": results,
        }

        (
            staging / "manifest.json"
        ).write_text(
            json.dumps(manifest, indent=2),
            encoding="utf-8",
        )

        staging.rename(destination)

    print("\n===== NORMALIZATION SUMMARY =====")

    for result in results:

        print(f"\nTable: {result['table']}")

        print(
            f"Expected records: "
            f"{result['expected_records']:,}"
        )

        print(
            f"Normalized records: "
            f"{result['normalized_records']:,}"
        )

        print(
            f"Rejected records: "
            f"{result['rejected_records']:,}"
        )

        print("\nQuality flags:")

        for label, count in result["quality_flags"].items():

            print(f"  {label:40s} {count:>10,}")

        print(
            f"Parquet size: {result['bytes']:,} bytes"
        )

    print(f"\nOutput: {destination}")

    print("\n===== USDA NORMALIZATION COMPLETE =====")


if __name__ == "__main__":
    main()
