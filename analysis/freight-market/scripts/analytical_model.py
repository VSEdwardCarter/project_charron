from dataclasses import dataclass

import pyarrow as pa
import pyarrow.parquet as pq


MODEL_VERSION = "1.1.0"


def required(name, data_type):

    return pa.field(
        name,
        data_type,
        nullable=False,
    )


def optional(name, data_type):

    return pa.field(
        name,
        data_type,
        nullable=True,
    )


STRING = pa.string()
DATE = pa.date32()
INTEGER = pa.int32()
LONG = pa.int64()
DOUBLE = pa.float64()


LINEAGE = [
    required("source_release_id", STRING),
    required("source_file", STRING),
    required("source_partition", STRING),
    required("source_rows", pa.list_(LONG)),
    required("quality_flags", pa.list_(STRING)),
]


@dataclass(frozen=True)
class TableSpec:

    name: str
    grain: str
    schema: pa.Schema


def dimension(name, grain, fields):

    return TableSpec(
        name=name,
        grain=grain,
        schema=pa.schema(fields),
    )


def fact(name, grain, fields):

    return TableSpec(
        name=name,
        grain=grain,
        schema=pa.schema(fields + LINEAGE),
    )


# ============================================================
# SHARED DIMENSIONS
# ============================================================


DIM_SOURCE_RELEASE = dimension(
    "dim_source_release",
    "One immutable source acquisition release",
    [
        required("source_release_id", STRING),
        required("source_name", STRING),
        required("dataset_name", STRING),
        optional("source_version", STRING),
        optional("source_uri", STRING),
        optional(
            "acquired_at",
            pa.timestamp("us", tz="UTC"),
        ),
        optional("coverage_start", DATE),
        optional("coverage_end", DATE),
        required("artifact_fingerprint", STRING),
        optional("manifest_path", STRING),
    ],
)


DIM_GEOGRAPHY = dimension(
    "dim_geography",
    "One source-qualified geographic entity",
    [
        required("geography_id", STRING),
        required("geography_system", STRING),
        optional("geography_system_version", STRING),
        required("source_code", STRING),
        required("name", STRING),
        required("geography_type", STRING),
        optional("country_code", STRING),
        optional("state_code", STRING),
        optional("parent_geography_id", STRING),
        optional("latitude", DOUBLE),
        optional("longitude", DOUBLE),
    ],
)


DIM_COMMODITY = dimension(
    "dim_commodity",
    "One source-qualified commodity classification",
    [
        required("commodity_id", STRING),
        required("classification_system", STRING),
        optional("classification_version", STRING),
        required("source_code", STRING),
        required("name", STRING),
        optional("parent_commodity_id", STRING),
        optional("description", STRING),
    ],
)


DIM_INDICATOR = dimension(
    "dim_indicator",
    "One uniquely defined source measurement series",
    [
        required("indicator_id", STRING),
        required("source_name", STRING),
        required("source_series_id", STRING),
        required("name", STRING),
        optional("description", STRING),
        required("measurement_type", STRING),
        required("unit", STRING),
        required("frequency", STRING),
        optional("base_period", STRING),
        optional("seasonally_adjusted", pa.bool_()),
        optional("aggregation_rule", STRING),
    ],
)


# ============================================================
# USDA AGRICULTURAL FREIGHT
# ============================================================


FACT_AGRICULTURAL_VOLUME = fact(
    "fact_agricultural_volume",
    "One reported daily origin-district commodity observation by marketing season",
    [
        required("observation_date", DATE),
        required("week_ending_date", DATE),
        required("origin_geography_id", STRING),
        required("commodity_id", STRING),
        required("transportation_mode", STRING),
        required("source_marketing_season", INTEGER),
        optional("source_volume_tenkunits", DOUBLE),
    ],
)


FACT_AGRICULTURAL_RATE = fact(
    "fact_agricultural_rate",
    "One reported weekly refrigerated freight corridor observation",
    [
        required("week_ending_date", DATE),
        required("origin_geography_id", STRING),
        required("destination_geography_id", STRING),
        required("commodity_id", STRING),
        required("transportation_mode", STRING),
        optional("distance_miles", DOUBLE),
        optional("rate_low_usd", DOUBLE),
        optional("rate_high_usd", DOUBLE),
        optional("rate_midpoint_usd", DOUBLE),
        optional("rate_per_mile_usd", DOUBLE),
        optional("availability_rating", INTEGER),
    ],
)


# ============================================================
# FAF NATIONAL FREIGHT DISTRIBUTION
# ============================================================


FACT_FREIGHT_FLOW = fact(
    "fact_freight_flow",
    (
        "One annual version-specific directed freight flow "
        "by commodity, trade type and transportation modes"
    ),
    [
        required("faf_version", STRING),
        required("year", INTEGER),
        required("origin_geography_id", STRING),
        required("destination_geography_id", STRING),
        optional("foreign_origin_geography_id", STRING),
        optional("foreign_destination_geography_id", STRING),
        required("commodity_id", STRING),
        required("domestic_mode_code", INTEGER),
        optional("foreign_inbound_mode_code", INTEGER),
        optional("foreign_outbound_mode_code", INTEGER),
        required("trade_type_code", INTEGER),
        optional("distance_band_code", INTEGER),
        required("estimate_type", STRING),
        optional("weight_thousand_short_tons", DOUBLE),
        optional(
            "constant_value_million_usd",
            DOUBLE,
        ),
        optional("constant_value_base_year", INTEGER),
        optional(
            "current_value_million_usd",
            DOUBLE,
        ),
        optional("million_ton_miles", DOUBLE),
    ],
)


# ============================================================
# BTS CROSS-BORDER ACTIVITY
# ============================================================


FACT_BORDER_CROSSING = fact(
    "fact_border_crossing",
    (
        "One monthly inbound port-of-entry observation "
        "by crossing measure"
    ),
    [
        required("month_start", DATE),
        required("port_geography_id", STRING),
        required("border_country_code", STRING),
        required("crossing_measure", STRING),
        required("direction", STRING),
        optional("crossing_count", LONG),
    ],
)


# ============================================================
# EIA REGIONAL FUEL PRICES
# ============================================================


FACT_FUEL_PRICE = fact(
    "fact_fuel_price",
    "One official fuel price series reporting period",
    [
        required("observation_date", DATE),
        required("frequency", STRING),
        required("geography_id", STRING),
        required("indicator_id", STRING),
        optional("price_usd_per_gallon", DOUBLE),
    ],
)


# ============================================================
# BTS NATIONAL TRANSPORTATION INDICATORS
# ============================================================


FACT_TRANSPORTATION_INDICATOR = fact(
    "fact_transportation_indicator",
    "One national indicator observation per reporting period",
    [
        required("period_start", DATE),
        required("frequency", STRING),
        required("geography_id", STRING),
        required("indicator_id", STRING),
        optional("value", DOUBLE),
    ],
)


# ============================================================
# BLS TRUCKING PRICE INDICES
# ============================================================


FACT_TRUCKING_PRICE_INDEX = fact(
    "fact_trucking_price_index",
    "One monthly trucking industry price index observation",
    [
        required("month_start", DATE),
        required("geography_id", STRING),
        required("indicator_id", STRING),
        optional("index_value", DOUBLE),
        optional("preliminary", pa.bool_()),
    ],
)


TABLES = {
    table.name: table
    for table in [
        DIM_SOURCE_RELEASE,
        DIM_GEOGRAPHY,
        DIM_COMMODITY,
        DIM_INDICATOR,
        FACT_AGRICULTURAL_VOLUME,
        FACT_AGRICULTURAL_RATE,
        FACT_FREIGHT_FLOW,
        FACT_BORDER_CROSSING,
        FACT_FUEL_PRICE,
        FACT_TRANSPORTATION_INDICATOR,
        FACT_TRUCKING_PRICE_INDEX,
    ]
}


def get_schema(table_name):

    if table_name not in TABLES:

        raise KeyError(
            f"Unknown analytical table: {table_name}"
        )

    return TABLES[table_name].schema


def validate_table(table_name, table):

    expected = get_schema(table_name)

    if not table.schema.equals(expected):

        raise ValueError(
            f"Schema mismatch for {table_name}\n"
            f"Expected:\n{expected}\n"
            f"Received:\n{table.schema}"
        )

    for field in expected:

        if not field.nullable:

            if table[field.name].null_count > 0:

                raise ValueError(
                    f"Null in required field: "
                    f"{table_name}.{field.name}"
                )

    return table.num_rows


def validate_model():

    for name, spec in TABLES.items():

        if len(spec.schema.names) != len(
            set(spec.schema.names)
        ):

            raise ValueError(
                f"Duplicate fields in {name}"
            )

        empty = pa.Table.from_batches(
            [],
            schema=spec.schema,
        )

        validate_table(name, empty)

        sink = pa.BufferOutputStream()

        pq.write_table(empty, sink)

        restored = pq.read_table(
            pa.BufferReader(sink.getvalue())
        )

        validate_table(name, restored)

        print(
            f"PASS | {name:38s} | "
            f"{len(spec.schema):2d} fields"
        )


def main():

    print("===== CHARRON ANALYTICAL DATA MODEL =====")
    print(f"Version: {MODEL_VERSION}")

    dimensions = [
        name for name in TABLES
        if name.startswith("dim_")
    ]

    facts = [
        name for name in TABLES
        if name.startswith("fact_")
    ]

    print(f"Dimensions: {len(dimensions)}")
    print(f"Fact tables: {len(facts)}")

    print("\n===== TABLE GRAINS =====")

    for name, spec in TABLES.items():

        print(f"\n{name}")
        print(f"  {spec.grain}")

    print("\n===== SCHEMA VALIDATION =====")

    validate_model()

    print("\n===== MODEL VALIDATION COMPLETE =====")


if __name__ == "__main__":
    main()
