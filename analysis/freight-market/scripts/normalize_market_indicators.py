import argparse
import json
import math
import tempfile
from collections import Counter
from datetime import date
from pathlib import Path

import pandas as pd
import pyarrow as pa
import pyarrow.parquet as pq
import xlrd

from analytical_model import (
    MODEL_VERSION,
    get_schema,
    validate_table,
)

from reference_dimensions import (
    canonical_code,
    clean_text,
    geography_id,
    get_source_files,
)

from indicator_dimension import indicator_id


ROOT = Path(__file__).resolve().parents[1]

START_DATE = date(2020, 1, 1)

EXPECTED_RECORDS = {
    "fact_border_crossing": 40_769,
    "fact_fuel_price": 4_906,
    "fact_transportation_indicator": 840,
    "fact_trucking_price_index": 415,
}

BORDER_COUNTRIES = {
    "US-Canada Border": "CA",
    "US-Mexico Border": "MX",
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def source_entry(catalog, source_key):

    matches = [
        source
        for source in catalog["sources"]
        if source["source_key"] == source_key
    ]

    require(
        len(matches) == 1,
        f"Expected one source release: {source_key}",
    )

    return matches[0]


def source_file(catalog, source_key):

    files = get_source_files(
        catalog,
        source_key,
    )

    require(
        len(files) == 1,
        f"Expected one source artifact: {source_key}",
    )

    return files[0]


def lineage(
    source,
    path,
    partition,
    rows,
):

    return {
        "source_release_id":
            source["source_release_id"],

        "source_file":
            path.relative_to(ROOT).as_posix(),

        "source_partition":
            partition,

        "source_rows":
            [int(row) for row in rows],
    }


def numeric_value(value):

    if pd.isna(value):
        return None

    if isinstance(value, str):

        value = value.strip()

        if value in {
            "",
            "NA",
            "N/A",
            "NaN",
            "NULL",
            "-",
        }:
            return None

    result = float(value)

    require(
        math.isfinite(result),
        f"Nonfinite measurement: {value}",
    )

    return result


def integer_value(value):

    result = numeric_value(value)

    if result is None:
        return None

    require(
        result.is_integer(),
        f"Expected integer measurement: {value}",
    )

    return int(result)


def measurement_flags(
    value,
    name,
    zero_is_valid=True,
):

    flags = []

    if value is None:

        flags.append(f"MISSING_{name}")

    elif value < 0:

        flags.append(f"NEGATIVE_{name}")

    elif value == 0:

        if zero_is_valid:
            flags.append(f"REPORTED_ZERO_{name}")
        else:
            flags.append(f"NONPOSITIVE_{name}")

    return flags


def parse_date(value):

    result = pd.Timestamp(value)

    require(
        not pd.isna(result),
        f"Invalid date: {value}",
    )

    return result.date()


def validate_month_start(value):

    require(
        value.day == 1,
        f"Expected month-start date: {value}",
    )

    return value


def validate_unique(records, fields):

    observed = set()

    for record in records:

        key = tuple(
            record[field]
            for field in fields
        )

        require(
            key not in observed,
            f"Repeated analytical business key: {key}",
        )

        observed.add(key)


def normalize_border(catalog):

    source_key = "bts_border"

    source = source_entry(
        catalog,
        source_key,
    )

    path = source_file(
        catalog,
        source_key,
    )

    frame = pd.read_csv(
        path,
        dtype={
            "port_code": str,
            "port_name": str,
            "border": str,
            "measure": str,
        },
        low_memory=False,
    )

    records = []

    for row_number, row in enumerate(
        frame.itertuples(index=False),
        start=1,
    ):

        observation_date = validate_month_start(
            parse_date(row.date)
        )

        if observation_date < START_DATE:
            continue

        border = clean_text(row.border)

        require(
            border in BORDER_COUNTRIES,
            f"Unknown international border: {border}",
        )

        port_code = clean_text(row.port_code)

        port_id = geography_id(
            "BTS_BORDER",
            canonical_code(
                "port",
                border,
                port_code,
            ),
        )

        value = integer_value(row.value)

        flags = measurement_flags(
            value,
            "CROSSING_COUNT",
        )

        require(
            value is None or value >= 0,
            f"Negative crossing count: {row_number}",
        )

        measure = clean_text(row.measure)

        records.append({
            "month_start": observation_date,

            "port_geography_id": port_id,

            "border_country_code":
                BORDER_COUNTRIES[border],

            "crossing_measure": measure,

            "direction": "inbound",

            "crossing_count": value,

            **lineage(
                source,
                path,
                path.name,
                [row_number],
            ),

            "quality_flags": flags,
        })

    validate_unique(
        records,
        [
            "month_start",
            "port_geography_id",
            "border_country_code",
            "crossing_measure",
            "direction",
        ],
    )

    require(
        len(records) == len(frame),
        "Unexpected border crossing record loss",
    )

    print("\n===== BORDER COVERAGE =====")

    for country, count in sorted(
        Counter(
            record["border_country_code"]
            for record in records
        ).items()
    ):

        print(f"{country:12s} {count:>12,}")

    print("\n===== CROSSING MEASURES =====")

    for measure, count in sorted(
        Counter(
            record["crossing_measure"]
            for record in records
        ).items()
    ):

        print(f"{measure:35s} {count:>12,}")

    return records


def normalize_fuel(catalog, national_id):

    source_key = "eia_diesel"

    source = source_entry(
        catalog,
        source_key,
    )

    path = source_file(
        catalog,
        source_key,
    )

    workbook = xlrd.open_workbook(
        str(path)
    )

    records = []

    prefix = "EMD_EPD2D_PTE_"
    suffix = "_DPG"

    for sheet_name, frequency in [
        ("Data 1", "weekly"),
        ("Data 2", "monthly"),
    ]:

        sheet = workbook.sheet_by_name(
            sheet_name
        )

        identifiers = sheet.row_values(1)
        descriptions = sheet.row_values(2)

        require(
            identifiers[0] == "Sourcekey"
            and descriptions[0] == "Date",
            f"Unexpected EIA header: {sheet_name}",
        )

        require(
            len(identifiers[1:]) == 11,
            f"Unexpected EIA series count: {sheet_name}",
        )

        for row_index in range(
            3,
            sheet.nrows,
        ):

            date_cell = sheet.cell(
                row_index,
                0,
            )

            if date_cell.ctype in {
                xlrd.XL_CELL_EMPTY,
                xlrd.XL_CELL_BLANK,
            }:
                continue

            if date_cell.ctype in {
                xlrd.XL_CELL_DATE,
                xlrd.XL_CELL_NUMBER,
            }:

                observation_date = (
                    xlrd.xldate_as_datetime(
                        date_cell.value,
                        workbook.datemode,
                    ).date()
                )

            else:

                observation_date = parse_date(
                    date_cell.value
                )

            if observation_date < START_DATE:
                continue

            for column_index, series_id in enumerate(
                identifiers[1:],
                start=1,
            ):

                series_id = str(series_id).strip()

                require(
                    series_id.startswith(prefix)
                    and series_id.endswith(suffix),
                    f"Unexpected fuel series: {series_id}",
                )

                region = series_id[
                    len(prefix):-len(suffix)
                ]

                region_id = (
                    national_id
                    if region == "NUS"
                    else geography_id(
                        "EIA_REGION",
                        region,
                    )
                )

                value = numeric_value(
                    sheet.cell_value(
                        row_index,
                        column_index,
                    )
                )

                flags = measurement_flags(
                    value,
                    "FUEL_PRICE",
                    zero_is_valid=False,
                )

                require(
                    value is None or value > 0,
                    f"Nonpositive fuel price: {series_id}",
                )

                records.append({
                    "observation_date":
                        observation_date,

                    "frequency": frequency,

                    "geography_id": region_id,

                    "indicator_id": indicator_id(
                        "EIA",
                        series_id,
                        frequency,
                    ),

                    "price_usd_per_gallon": value,

                    **lineage(
                        source,
                        path,
                        sheet_name,
                        [row_index + 1],
                    ),

                    "quality_flags": flags,
                })

    validate_unique(
        records,
        [
            "observation_date",
            "frequency",
            "geography_id",
            "indicator_id",
        ],
    )

    print("\n===== FUEL PRICE FREQUENCIES =====")

    for frequency, count in sorted(
        Counter(
            record["frequency"]
            for record in records
        ).items()
    ):

        print(f"{frequency:12s} {count:>12,}")

    return records


def normalize_transportation(
    catalog,
    national_id,
    indicator_definitions,
):

    source_key = "bts_transportation"

    source = source_entry(
        catalog,
        source_key,
    )

    path = source_file(
        catalog,
        source_key,
    )

    selected = sorted(
        definition["source_series_id"]
        for definition in indicator_definitions
        if definition["source_name"] == "BTS"
        and definition["frequency"] == "monthly"
    )

    require(
        len(selected) == 10,
        "Unexpected BTS indicator count",
    )

    frame = pd.read_csv(
        path,
        low_memory=False,
    )

    require(
        set(selected).issubset(frame.columns),
        "Missing selected BTS measurements",
    )

    frame["_source_row"] = range(
        1,
        len(frame) + 1,
    )

    frame["_period"] = frame["date"].map(
        lambda value: validate_month_start(
            parse_date(value)
        )
    )

    frame = frame.loc[
        frame["_period"] >= START_DATE
    ].copy()

    records = []

    reconciled_periods = 0

    for period, group in frame.groupby(
        "_period",
        sort=True,
    ):

        rows = group["_source_row"].tolist()

        repeated = len(rows) > 1

        if repeated:

            reconciled_periods += 1

            print(
                f"Reconciling repeated BTS period: "
                f"{period} | source rows={rows}"
            )

        for series_id in selected:

            values = [
                numeric_value(value)
                for value in group[series_id]
            ]

            distinct = set(values)

            require(
                len(distinct) == 1,
                f"Conflicting selected BTS values: "
                f"{period} | {series_id} | {values}",
            )

            value = values[0]

            flags = measurement_flags(
                value,
                "INDICATOR_VALUE",
            )

            if repeated:

                flags.append(
                    "REPEATED_PERIOD_RECONCILED"
                )

            records.append({
                "period_start": period,

                "frequency": "monthly",

                "geography_id": national_id,

                "indicator_id": indicator_id(
                    "BTS",
                    series_id,
                    "monthly",
                ),

                "value": value,

                **lineage(
                    source,
                    path,
                    path.name,
                    rows,
                ),

                "quality_flags": flags,
            })

    validate_unique(
        records,
        [
            "period_start",
            "frequency",
            "geography_id",
            "indicator_id",
        ],
    )

    print(
        f"\nBTS source rows: {len(frame):,}"
    )

    print(
        f"Distinct periods: "
        f"{frame['_period'].nunique():,}"
    )

    print(
        f"Reconciled periods: "
        f"{reconciled_periods:,}"
    )

    return records


def normalize_ppi(catalog, national_id):

    source_key = "bls_trucking_ppi"

    source = source_entry(
        catalog,
        source_key,
    )

    path = source_file(
        catalog,
        source_key,
    )

    response = json.loads(
        path.read_text(encoding="utf-8")
    )

    require(
        response["status"] == "REQUEST_SUCCEEDED",
        "Unsuccessful BLS source response",
    )

    series = response["Results"]["series"]

    require(
        len(series) == 5,
        "Unexpected BLS series count",
    )

    records = []

    for item in series:

        series_id = item["seriesID"]

        for row_number, observation in enumerate(
            item["data"],
            start=1,
        ):

            period = observation["period"]

            # M13 represents an annual average,
            # not an additional calendar month.

            if period == "M13":
                continue

            require(
                period.startswith("M")
                and period[1:].isdigit()
                and 1 <= int(period[1:]) <= 12,
                f"Unexpected BLS reporting period: {period}",
            )

            observation_date = date(
                int(observation["year"]),
                int(period[1:]),
                1,
            )

            if observation_date < START_DATE:
                continue

            value = numeric_value(
                observation["value"]
            )

            footnotes = observation.get(
                "footnotes"
            )

            preliminary = (
                None
                if footnotes is None
                else any(
                    str(
                        note.get("code") or ""
                    ).upper() == "P"
                    or "preliminary" in str(
                        note.get("text") or ""
                    ).lower()
                    for note in footnotes
                )
            )

            flags = measurement_flags(
                value,
                "PRICE_INDEX",
                zero_is_valid=False,
            )

            require(
                value is None or value > 0,
                f"Nonpositive BLS index: {series_id}",
            )

            if preliminary is True:

                flags.append(
                    "PRELIMINARY_OBSERVATION"
                )

            if preliminary is None:

                flags.append(
                    "PUBLICATION_STATUS_UNAVAILABLE"
                )

            for note in footnotes or []:

                code = str(
                    note.get("code") or ""
                ).strip()

                if code and code.upper() != "P":

                    flags.append(
                        f"SOURCE_FOOTNOTE_{code}"
                    )

            records.append({
                "month_start":
                    observation_date,

                "geography_id":
                    national_id,

                "indicator_id": indicator_id(
                    "BLS",
                    series_id,
                    "monthly",
                ),

                "index_value": value,

                "preliminary": preliminary,

                **lineage(
                    source,
                    path,
                    series_id,
                    [row_number],
                ),

                "quality_flags": flags,
            })

    validate_unique(
        records,
        [
            "month_start",
            "geography_id",
            "indicator_id",
        ],
    )

    return records


def write_fact(
    name,
    records,
    output,
    geography_ids,
    indicator_ids,
    release_ids,
):

    print(f"\n===== {name.upper()} =====")

    expected = EXPECTED_RECORDS[name]

    require(
        len(records) == expected,
        f"Record reconciliation failed: "
        f"{name} | expected={expected:,} "
        f"actual={len(records):,}",
    )

    schema = get_schema(name)

    table = pa.Table.from_pylist(
        records,
        schema=schema,
    )

    validate_table(
        name,
        table,
    )

    for field, allowed in [
        ("geography_id", geography_ids),
        ("port_geography_id", geography_ids),
        ("indicator_id", indicator_ids),
        ("source_release_id", release_ids),
    ]:

        if field not in table.column_names:
            continue

        observed = set(
            table[field].to_pylist()
        )

        unknown = observed - allowed

        require(
            not unknown,
            f"Unresolved reference: {field} | {unknown}",
        )

    destination = output / f"{name}.parquet"

    pq.write_table(
        table,
        destination,
        compression="zstd",
    )

    persisted = pq.ParquetFile(
        destination
    )

    require(
        persisted.metadata.num_rows == len(records),
        f"Persisted record count mismatch: {name}",
    )

    require(
        persisted.schema_arrow.equals(schema),
        f"Persisted schema mismatch: {name}",
    )

    flags = Counter(
        flag
        for record in records
        for flag in record["quality_flags"]
    )

    print(f"Expected records:   {expected:>12,}")
    print(f"Normalized records: {len(records):>12,}")
    print("Reference validation: PASS")
    print("Schema validation: PASS")
    print("Persistence validation: PASS")

    print("\nQuality flags:")

    if not flags:
        print("  None")

    for flag, count in sorted(
        flags.items()
    ):

        print(f"  {flag:40s} {count:>10,}")

    return {
        "table": name,
        "expected_records": expected,
        "normalized_records": len(records),
        "quality_flags": dict(flags),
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

    geography = pq.read_table(
        ROOT
        / "processed"
        / "reference"
        / catalog_id
        / "dim_geography.parquet"
    )

    indicators = pq.read_table(
        ROOT
        / "processed"
        / "indicator"
        / catalog_id
        / "dim_indicator.parquet"
    )

    releases = pq.read_table(
        ROOT
        / "processed"
        / "catalog"
        / catalog_id
        / "dim_source_release.parquet"
    )

    geography_ids = set(
        geography["geography_id"].to_pylist()
    )

    indicator_ids = set(
        indicators["indicator_id"].to_pylist()
    )

    release_ids = set(
        releases["source_release_id"].to_pylist()
    )

    national = [
        item["geography_id"]
        for item in geography.to_pylist()
        if item["geography_system"] == "COUNTRY"
        and item["geography_type"] == "country"
        and (
            item["country_code"] == "US"
            or item["source_code"] == "US"
        )
    ]

    require(
        len(national) == 1,
        "Expected one national US geography",
    )

    national_id = national[0]

    indicator_definitions = indicators.to_pylist()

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

    output = parent / "market_indicators"

    require(
        not output.exists(),
        f"Output already exists: {output}",
    )

    print(
        "===== MARKET INDICATOR NORMALIZATION ====="
    )

    manifest = {
        "catalog_id": catalog_id,
        "model_version": MODEL_VERSION,
        "tables": [],
        "lineage_conventions": {
            "csv": "One-based data row excluding header",
            "excel": "One-based physical worksheet row",
            "json": "One-based position within source series",
        },
    }

    with tempfile.TemporaryDirectory(
        dir=parent,
    ) as temporary:

        staging = (
            Path(temporary) / "market_indicators"
        )

        staging.mkdir()

        operations = [
            (
                "fact_border_crossing",
                lambda: normalize_border(catalog),
            ),
            (
                "fact_fuel_price",
                lambda: normalize_fuel(
                    catalog,
                    national_id,
                ),
            ),
            (
                "fact_transportation_indicator",
                lambda: normalize_transportation(
                    catalog,
                    national_id,
                    indicator_definitions,
                ),
            ),
            (
                "fact_trucking_price_index",
                lambda: normalize_ppi(
                    catalog,
                    national_id,
                ),
            ),
        ]

        for name, operation in operations:

            print(f"\nNormalizing {name}")

            records = operation()

            result = write_fact(
                name,
                records,
                staging,
                geography_ids,
                indicator_ids,
                release_ids,
            )

            manifest["tables"].append(result)

        manifest["total_normalized_records"] = sum(
            item["normalized_records"]
            for item in manifest["tables"]
        )

        (
            staging / "manifest.json"
        ).write_text(
            json.dumps(manifest, indent=2),
            encoding="utf-8",
        )

        staging.rename(output)

    print("\n===== NORMALIZATION SUMMARY =====")

    for item in manifest["tables"]:

        print(
            f'{item["table"]:35s} '
            f'{item["normalized_records"]:>12,}'
        )

    print(
        f'\nTotal records: '
        f'{manifest["total_normalized_records"]:,}'
    )

    print(f"Output: {output}")

    print(
        "\n===== MARKET INDICATOR NORMALIZATION COMPLETE ====="
    )


if __name__ == "__main__":
    main()
