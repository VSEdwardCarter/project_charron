import argparse
import json
import tempfile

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
    stable_id,
    get_source_files,
)

from source_catalog import checksum


ROOT = Path(__file__).resolve().parents[1]
PROCESSED = ROOT / "processed"


BLS_SERIES = {
    "PCU484121484121": (
        "General freight long-distance truckload",
        "2003-12",
    ),
    "PCU484122484122": (
        "General freight long-distance less-than-truckload",
        "2003-12",
    ),
    "PCU484110484110": (
        "General freight local",
        "2003-12",
    ),
    "PCU484230484230": (
        "Specialized freight except used goods long-distance",
        "2003-12",
    ),
    "PCU4842204842206": (
        "Specialized freight except used goods local",
        "1993-06",
    ),
}


# Definition:
# measurement type, unit, adjustment status,
# base period, aggregation rule

BTS_SERIES = {

    "transportation_services_index_freight": (
        "activity_index",
        "index_points",
        True,
        "2000",
        "nonadditive",
    ),

    "truck_tonnage_index": (
        "activity_index",
        "index_points",
        True,
        None,
        "nonadditive",
    ),

    "heavy_truck_sales": (
        "equipment_sales",
        "vehicles",
        None,
        None,
        "sum_complete_periods",
    ),

    "system_use_freight_rail": (
        "freight_activity",
        "rail_carloads",
        None,
        None,
        "sum_complete_periods",
    ),

    "system_use_freight_rail_1": (
        "freight_activity",
        "intermodal_units",
        None,
        None,
        "sum_complete_periods",
    ),

    "system_use_highway_vehicle_4": (
        "highway_activity",
        "vehicle_miles",
        None,
        None,
        "sum_complete_periods",
    ),

    "transportation_economic_3": (
        "employment_level",
        "persons",
        None,
        None,
        "nonadditive",
    ),

    "transborder_total_north_american_freight": (
        "trade_value",
        "nominal_usd",
        None,
        None,
        "sum_complete_periods",
    ),

    "transborder_u_s_mexico_freight": (
        "trade_value",
        "nominal_usd",
        None,
        None,
        "sum_complete_periods",
    ),

    "transborder_u_s_canada_freight": (
        "trade_value",
        "nominal_usd",
        None,
        None,
        "sum_complete_periods",
    ),
}


EIA_REGION_CODES = {
    "NUS",
    "R10",
    "R1X",
    "R1Y",
    "R1Z",
    "R20",
    "R30",
    "R40",
    "R50",
    "SCA",
    "R5XCA",
}


def indicator_id(source, series_id, frequency):

    return stable_id(
        "INDICATOR",
        source,
        canonical_code(
            series_id,
            frequency,
        ),
    )


def add_indicator(
    registry,
    source,
    series_id,
    name,
    measurement_type,
    unit,
    frequency,
    description=None,
    base_period=None,
    seasonally_adjusted=None,
    aggregation_rule=None,
):

    identifier = indicator_id(
        source,
        series_id,
        frequency,
    )

    record = {
        "indicator_id": identifier,
        "source_name": source,
        "source_series_id": series_id,
        "name": name,
        "description": description,
        "measurement_type": measurement_type,
        "unit": unit,
        "frequency": frequency,
        "base_period": base_period,
        "seasonally_adjusted": seasonally_adjusted,
        "aggregation_rule": aggregation_rule,
    }

    if (
        identifier in registry
        and registry[identifier] != record
    ):

        raise RuntimeError(
            f"Conflicting indicator: {identifier}"
        )

    registry[identifier] = record

    return identifier


def normalize_eia(catalog, registry):

    files = get_source_files(
        catalog,
        "eia_diesel",
    )

    if len(files) != 1:

        raise RuntimeError(
            "Expected one EIA workbook"
        )

    workbook = xlrd.open_workbook(
        str(files[0])
    )

    for sheet_name, frequency in [
        ("Data 1", "weekly"),
        ("Data 2", "monthly"),
    ]:

        sheet = workbook.sheet_by_name(
            sheet_name
        )

        identifiers = sheet.row_values(1)
        descriptions = sheet.row_values(2)

        if (
            identifiers[0] != "Sourcekey"
            or descriptions[0] != "Date"
        ):

            raise RuntimeError(
                f"Unexpected EIA header: {sheet_name}"
            )

        discovered = set()

        for series_id, description in zip(
            identifiers[1:],
            descriptions[1:],
        ):

            series_id = str(series_id).strip()
            description = str(description).strip()

            prefix = "EMD_EPD2D_PTE_"
            suffix = "_DPG"

            if (
                not series_id.startswith(prefix)
                or not series_id.endswith(suffix)
            ):

                raise RuntimeError(
                    f"Unexpected diesel series: {series_id}"
                )

            region = series_id[
                len(prefix):-len(suffix)
            ]

            discovered.add(region)

            add_indicator(
                registry,
                source="EIA",
                series_id=series_id,
                name=description,
                description=(
                    "Official on-highway diesel retail price "
                    "for the reported geographic region."
                ),
                measurement_type="fuel_price",
                unit="usd_per_gallon",
                frequency=frequency,
                seasonally_adjusted=False,
                aggregation_rule="nonadditive",
            )

        if discovered != EIA_REGION_CODES:

            raise RuntimeError(
                f"Unexpected EIA geography: {discovered}"
            )


def normalize_bls(catalog, registry):

    files = get_source_files(
        catalog,
        "bls_trucking_ppi",
    )

    if len(files) != 1:

        raise RuntimeError(
            "Expected one BLS acquisition file"
        )

    response = json.loads(
        files[0].read_text(encoding="utf-8")
    )

    discovered = {
        series["seriesID"]
        for series in response["Results"]["series"]
    }

    if discovered != set(BLS_SERIES):

        raise RuntimeError(
            "BLS series selection mismatch"
        )

    for series_id, definition in BLS_SERIES.items():

        name, base_period = definition

        add_indicator(
            registry,
            source="BLS",
            series_id=series_id,
            name=name,
            description=(
                "Producer Price Index measuring the relative "
                "change in prices received by trucking service "
                "producers. Base period equals 100."
            ),
            measurement_type="producer_price_index",
            unit="index_points",
            frequency="monthly",
            base_period=base_period,
            seasonally_adjusted=False,
            aggregation_rule="nonadditive",
        )


def normalize_bts(catalog, registry):

    files = get_source_files(
        catalog,
        "bts_transportation",
    )

    if len(files) != 1:

        raise RuntimeError(
            "Expected one BTS transportation CSV"
        )

    selected = next(
        source
        for source in catalog["sources"]
        if source["source_key"] == "bts_transportation"
    )

    metadata_files = [
        artifact
        for artifact in selected["artifacts"]
        if artifact["role"] == "metadata"
    ]

    if len(metadata_files) != 1:

        raise RuntimeError(
            "Expected one BTS metadata artifact"
        )

    artifact = metadata_files[0]

    metadata_path = ROOT / artifact["path"]

    if checksum(metadata_path) != artifact["sha256"]:

        raise RuntimeError(
            "BTS metadata checksum mismatch"
        )

    metadata = json.loads(
        metadata_path.read_text(encoding="utf-8")
    )

    columns = {
        item["fieldName"]: item
        for item in metadata["columns"]
    }

    available = set(
        pd.read_csv(
            files[0],
            nrows=0,
        ).columns
    )

    for series_id, definition in BTS_SERIES.items():

        if (
            series_id not in available
            or series_id not in columns
        ):

            raise RuntimeError(
                f"Missing BTS indicator: {series_id}"
            )

        (
            measurement_type,
            unit,
            adjustment,
            base_period,
            aggregation_rule,
        ) = definition

        field = columns[series_id]

        if field["dataTypeName"] != "number":

            raise RuntimeError(
                f"Unexpected BTS data type: {series_id}"
            )

        add_indicator(
            registry,
            source="BTS",
            series_id=series_id,
            name=field["name"],
            description=(
                field.get("description") or None
            ),
            measurement_type=measurement_type,
            unit=unit,
            frequency="monthly",
            base_period=base_period,
            seasonally_adjusted=adjustment,
            aggregation_rule=aggregation_rule,
        )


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

        raise RuntimeError(
            "Incorrect catalog identity"
        )

    if catalog["model_version"] != MODEL_VERSION:

        raise RuntimeError(
            "Analytical model version mismatch"
        )

    registry = {}

    normalize_eia(catalog, registry)
    normalize_bls(catalog, registry)
    normalize_bts(catalog, registry)

    table = pa.Table.from_pylist(
        [
            registry[key]
            for key in sorted(registry)
        ],
        schema=get_schema("dim_indicator"),
    )

    validate_table(
        "dim_indicator",
        table,
    )

    parent = PROCESSED / "indicator"

    parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    destination = parent / args.catalog_id

    if destination.exists():

        existing = pq.read_table(
            destination / "dim_indicator.parquet"
        )

        validate_table(
            "dim_indicator",
            existing,
        )

        if not existing.equals(table):

            raise RuntimeError(
                "Existing indicator dimension differs"
            )

        print("Identical indicator release already exists.")

    else:

        with tempfile.TemporaryDirectory(
            prefix=".indicator-",
            dir=parent,
        ) as temporary:

            staging = Path(temporary) / "release"

            staging.mkdir()

            output = (
                staging / "dim_indicator.parquet"
            )

            pq.write_table(
                table,
                output,
                compression="zstd",
            )

            restored = pq.read_table(output)

            validate_table(
                "dim_indicator",
                restored,
            )

            if not restored.equals(table):

                raise RuntimeError(
                    "Indicator Parquet round-trip mismatch"
                )

            staging.rename(destination)

    df = table.to_pandas()

    print("\n===== INDICATOR DIMENSION SUMMARY =====")

    print(
        df.groupby(
            ["source_name", "frequency"]
        ).size().to_string()
    )

    print("\n===== INDICATOR DEFINITIONS =====")

    print(
        df[
            [
                "source_name",
                "source_series_id",
                "frequency",
                "unit",
                "base_period",
                "seasonally_adjusted",
            ]
        ].sort_values(
            ["source_name", "source_series_id", "frequency"]
        ).to_string(index=False)
    )

    print(f"\nTotal indicators: {len(df)}")
    print(f"Output: {destination}")

    print("\n===== INDICATOR DIMENSION COMPLETE =====")


if __name__ == "__main__":
    main()
