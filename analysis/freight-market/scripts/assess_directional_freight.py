import argparse
from pathlib import Path

import numpy as np
import pandas as pd

from assess_agricultural_evidence import (
    checksum,
    read_product,
    write_products,
)


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.0"

REFERENCE_DATASET = "FAF5"
BENCHMARK_DATASET = "FAF6"

RECENT_START_YEAR = 2023
RECENT_END_YEAR = 2024
BENCHMARK_YEAR = 2022

MATERIAL_CORRIDOR_TONS = 5_000_000


SOURCE_KEYS = [
    "dataset",
    "faf_version",
    "source_release_id",
    "estimate_type",
    "year",
    "trade_type_code",
]

PAIR_KEYS = [
    "state_a_code",
    "state_a",
    "state_b_code",
    "state_b",
]

CORRIDOR_KEYS = SOURCE_KEYS + PAIR_KEYS

COMMODITY_KEYS = CORRIDOR_KEYS + [
    "commodity_code",
    "commodity_name",
]

DIRECTIONAL_METRICS = [
    "a_to_b_tons",
    "b_to_a_tons",
    "a_to_b_source_records",
    "b_to_a_source_records",
    "a_to_b_positive_weight_records",
    "b_to_a_positive_weight_records",
    "a_to_b_aggregate_records",
    "b_to_a_aggregate_records",
]


# ============================================================
# SOURCE LOAD
# ============================================================


def load_source(catalog_id):

    source = (
        ROOT
        / "results"
        / "assessments"
        / catalog_id
        / "structural_freight"
        / "v1.0.0"
        / "state_commodity_flows.parquet"
    )

    manifest = source.parent / "manifest.json"

    if not source.is_file():
        raise RuntimeError(
            f"Missing structural freight product: {source}"
        )

    if not manifest.is_file():
        raise RuntimeError(
            f"Missing structural freight manifest: {manifest}"
        )

    flows = read_product(source)

    required = set(
        SOURCE_KEYS + [
            "origin_state_code",
            "origin_state",
            "destination_state_code",
            "destination_state",
            "commodity_code",
            "commodity_name",
            "distance_band_code",
            "movement_scope",
            "short_tons",
            "source_records",
            "positive_weight_records",
        ]
    )

    missing = required.difference(flows.columns)

    if missing:
        raise RuntimeError(
            f"Missing source fields: {sorted(missing)}"
        )

    print(f"Source observations: {len(flows):,}")

    return flows, source, manifest


# ============================================================
# ESTABLISH INTERSTATE GEOGRAPHY
# ============================================================


def establish_corridors(flows):

    interstate = flows.loc[
        flows["movement_scope"] == "Interstate"
    ].copy()

    if interstate.empty:
        raise RuntimeError(
            "No interstate freight observations."
        )

    required = [
        "origin_state_code",
        "origin_state",
        "destination_state_code",
        "destination_state",
        "commodity_code",
        "commodity_name",
        "dataset",
        "year",
        "trade_type_code",
        "short_tons",
        "source_records",
        "positive_weight_records",
    ]

    if interstate[required].isna().any().any():
        raise RuntimeError(
            "Missing required interstate measurements."
        )

    if interstate["origin_state_code"].eq(
        interstate["destination_state_code"]
    ).any():
        raise RuntimeError(
            "Interstate observation has identical states."
        )

    if interstate["origin_state"].eq(
        interstate["destination_state"]
    ).any():
        raise RuntimeError(
            "Interstate observation has identical state names."
        )

    if not interstate["trade_type_code"].isin(
        [1, 2, 3]
    ).all():
        raise RuntimeError(
            "Unexpected trade classification."
        )

    for field in [
        "short_tons",
        "source_records",
        "positive_weight_records",
    ]:

        values = pd.to_numeric(
            interstate[field],
            errors="raise",
        )

        if not np.isfinite(
            values.to_numpy(dtype=float)
        ).all():
            raise RuntimeError(
                f"Nonfinite source values: {field}"
            )

        if values.lt(0).any():
            raise RuntimeError(
                f"Negative source values: {field}"
            )

    if interstate["positive_weight_records"].gt(
        interstate["source_records"]
    ).any():
        raise RuntimeError(
            "Positive-weight records exceed source records."
        )

    # Alphabetical orientation is only a deterministic
    # storage convention. It does not identify a headhaul.

    forward = (
        interstate["origin_state"]
        < interstate["destination_state"]
    )

    interstate["state_a"] = np.where(
        forward,
        interstate["origin_state"],
        interstate["destination_state"],
    )

    interstate["state_b"] = np.where(
        forward,
        interstate["destination_state"],
        interstate["origin_state"],
    )

    interstate["state_a_code"] = np.where(
        forward,
        interstate["origin_state_code"],
        interstate["destination_state_code"],
    )

    interstate["state_b_code"] = np.where(
        forward,
        interstate["destination_state_code"],
        interstate["origin_state_code"],
    )

    for direction, mask in [
        ("a_to_b", forward),
        ("b_to_a", ~forward),
    ]:

        interstate[f"{direction}_tons"] = (
            interstate["short_tons"].where(mask, 0.0)
        )

        interstate[
            f"{direction}_source_records"
        ] = interstate["source_records"].where(
            mask, 0
        )

        interstate[
            f"{direction}_positive_weight_records"
        ] = interstate[
            "positive_weight_records"
        ].where(mask, 0)

        interstate[
            f"{direction}_aggregate_records"
        ] = mask.astype("int64")

    print(
        f"Interstate aggregate observations: "
        f"{len(interstate):,}"
    )

    return interstate


# ============================================================
# DIRECTIONAL AGGREGATION
# ============================================================


def aggregate_directions(interstate, keys):

    table = (
        interstate
        .groupby(
            keys,
            dropna=False,
            observed=True,
        )[DIRECTIONAL_METRICS]
        .sum()
        .reset_index()
    )

    table["total_tons"] = (
        table["a_to_b_tons"]
        + table["b_to_a_tons"]
    )

    table["net_a_to_b_tons"] = (
        table["a_to_b_tons"]
        - table["b_to_a_tons"]
    )

    table["a_to_b_source_present"] = (
        table["a_to_b_aggregate_records"] > 0
    )

    table["b_to_a_source_present"] = (
        table["b_to_a_aggregate_records"] > 0
    )

    return table


def add_balance(table):

    table = table.copy()

    table["balanced_directional_tons"] = (
        2 * table[
            ["a_to_b_tons", "b_to_a_tons"]
        ].min(axis=1)
    )

    denominator = table["total_tons"].where(
        table["total_tons"] > 0
    )

    table["directional_balance_pct"] = (
        table["balanced_directional_tons"]
        / denominator
        * 100.0
    )

    return table


# ============================================================
# COMMODITY DIRECTIONAL FLOWS
# ============================================================


def build_commodity_directions(interstate):

    commodities = aggregate_directions(
        interstate,
        COMMODITY_KEYS,
    )

    commodities["same_commodity_overlap_tons"] = (
        commodities[
            ["a_to_b_tons", "b_to_a_tons"]
        ].min(axis=1)
    )

    commodities = add_balance(commodities)

    return commodities


# ============================================================
# ANNUAL CORRIDOR BALANCE
# ============================================================


def build_corridor_balance(commodities):

    metrics = (
        DIRECTIONAL_METRICS
        + ["same_commodity_overlap_tons"]
    )

    corridors = (
        commodities
        .groupby(
            CORRIDOR_KEYS,
            dropna=False,
            observed=True,
        )[metrics]
        .sum()
        .reset_index()
    )

    corridors["total_tons"] = (
        corridors["a_to_b_tons"]
        + corridors["b_to_a_tons"]
    )

    corridors["net_a_to_b_tons"] = (
        corridors["a_to_b_tons"]
        - corridors["b_to_a_tons"]
    )

    corridors["a_to_b_source_present"] = (
        corridors["a_to_b_aggregate_records"] > 0
    )

    corridors["b_to_a_source_present"] = (
        corridors["b_to_a_aggregate_records"] > 0
    )

    corridors = add_balance(corridors)

    denominator = corridors["total_tons"].where(
        corridors["total_tons"] > 0
    )

    corridors["same_commodity_overlap_pct"] = (
        2
        * corridors["same_commodity_overlap_tons"]
        / denominator
        * 100.0
    )

    corridors["commodity_composition_gap_pp"] = (
        corridors["directional_balance_pct"]
        - corridors["same_commodity_overlap_pct"]
    )

    return corridors


# ============================================================
# DISTANCE BAND PROFILE
# ============================================================


def build_distance_directions(interstate):

    distances = aggregate_directions(
        interstate,
        CORRIDOR_KEYS + ["distance_band_code"],
    )

    distances["distance_band_reported"] = (
        distances["distance_band_code"].notna()
    )

    distances = add_balance(distances)

    return distances


# ============================================================
# YEAR AND VERSION COMPARISONS
# ============================================================


COMPARISON_FIELDS = [
    "dataset",
    "faf_version",
    "source_release_id",
    "estimate_type",
    "year",
    "total_tons",
    "a_to_b_tons",
    "b_to_a_tons",
    "directional_balance_pct",
    "same_commodity_overlap_pct",
    "commodity_composition_gap_pp",
]


def compare_corridors(
    left,
    right,
    left_suffix,
    right_suffix,
):

    left = left[
        PAIR_KEYS + COMPARISON_FIELDS
    ].copy()

    right = right[
        PAIR_KEYS + COMPARISON_FIELDS
    ].copy()

    left = left.rename(
        columns={
            field: f"{field}_{left_suffix}"
            for field in COMPARISON_FIELDS
        }
    )

    right = right.rename(
        columns={
            field: f"{field}_{right_suffix}"
            for field in COMPARISON_FIELDS
        }
    )

    matched = left.merge(
        right,
        on=PAIR_KEYS,
        how="inner",
        validate="one_to_one",
    )

    left_tons = matched[
        f"total_tons_{left_suffix}"
    ]

    right_tons = matched[
        f"total_tons_{right_suffix}"
    ]

    matched["volume_difference_tons"] = (
        right_tons - left_tons
    )

    matched["volume_difference_pct"] = (
        (right_tons - left_tons)
        / left_tons.where(left_tons > 0)
        * 100.0
    )

    matched["balance_difference_pp"] = (
        matched[
            f"directional_balance_pct_{right_suffix}"
        ]
        - matched[
            f"directional_balance_pct_{left_suffix}"
        ]
    )

    matched["overlap_difference_pp"] = (
        matched[
            f"same_commodity_overlap_pct_{right_suffix}"
        ]
        - matched[
            f"same_commodity_overlap_pct_{left_suffix}"
        ]
    )

    matched["composition_gap_difference_pp"] = (
        matched[
            f"commodity_composition_gap_pp_{right_suffix}"
        ]
        - matched[
            f"commodity_composition_gap_pp_{left_suffix}"
        ]
    )

    matched["absolute_overlap_difference_pp"] = (
        matched["overlap_difference_pp"].abs()
    )

    matched["material_corridor"] = (
        left_tons.ge(MATERIAL_CORRIDOR_TONS)
        & right_tons.ge(MATERIAL_CORRIDOR_TONS)
    )

    matched["trade_type_code"] = 1

    return matched


def build_recent_comparison(corridors):

    domestic = corridors.loc[
        (corridors["dataset"] == REFERENCE_DATASET)
        & (corridors["trade_type_code"] == 1)
        & (corridors["total_tons"] > 0)
    ]

    previous = domestic.loc[
        domestic["year"] == RECENT_START_YEAR
    ]

    current = domestic.loc[
        domestic["year"] == RECENT_END_YEAR
    ]

    comparison = compare_corridors(
        previous,
        current,
        str(RECENT_START_YEAR),
        str(RECENT_END_YEAR),
    )

    if comparison.empty:
        raise RuntimeError(
            "No comparable recent domestic corridors."
        )

    comparison["comparison_type"] = (
        "within_version_annual_change"
    )

    print(
        f"Matched recent corridors: "
        f"{len(comparison):,}"
    )

    return comparison


def build_version_benchmark(corridors):

    domestic = corridors.loc[
        (corridors["year"] == BENCHMARK_YEAR)
        & (corridors["trade_type_code"] == 1)
        & (corridors["total_tons"] > 0)
    ]

    faf5 = domestic.loc[
        domestic["dataset"] == REFERENCE_DATASET
    ]

    faf6 = domestic.loc[
        domestic["dataset"] == BENCHMARK_DATASET
    ]

    benchmark = compare_corridors(
        faf5,
        faf6,
        "faf5",
        "faf6",
    )

    if benchmark.empty:
        raise RuntimeError(
            "No comparable FAF benchmark corridors."
        )

    benchmark["comparison_type"] = (
        "same_year_source_version_sensitivity"
    )

    print(
        f"Comparable benchmark corridors: "
        f"{len(benchmark):,}"
    )

    print(
        f"Material benchmark corridors: "
        f"{int(benchmark['material_corridor'].sum()):,}"
    )

    return benchmark


# ============================================================
# VALIDATION
# ============================================================


def validate_reconciliation(interstate, products):

    keys = [
        "dataset",
        "year",
        "trade_type_code",
    ]

    expected = (
        interstate
        .groupby(keys, dropna=False)
        .agg(
            expected_tons=("short_tons", "sum"),
            expected_records=("source_records", "sum"),
            expected_positive_records=(
                "positive_weight_records", "sum"
            ),
            expected_aggregate_records=(
                "short_tons", "size"
            ),
        )
        .reset_index()
    )

    for name, table in products.items():

        observed = table.copy()

        observed["reconciled_records"] = (
            observed["a_to_b_source_records"]
            + observed["b_to_a_source_records"]
        )

        observed["reconciled_positive_records"] = (
            observed["a_to_b_positive_weight_records"]
            + observed["b_to_a_positive_weight_records"]
        )

        observed["reconciled_aggregate_records"] = (
            observed["a_to_b_aggregate_records"]
            + observed["b_to_a_aggregate_records"]
        )

        observed = (
            observed
            .groupby(keys, dropna=False)
            .agg(
                observed_tons=("total_tons", "sum"),
                observed_records=(
                    "reconciled_records", "sum"
                ),
                observed_positive_records=(
                    "reconciled_positive_records", "sum"
                ),
                observed_aggregate_records=(
                    "reconciled_aggregate_records", "sum"
                ),
            )
            .reset_index()
        )

        checked = expected.merge(
            observed,
            on=keys,
            how="outer",
            validate="one_to_one",
            indicator=True,
        )

        if not checked["_merge"].eq("both").all():
            raise RuntimeError(
                f"Reconciliation coverage failure: {name}"
            )

        if not np.allclose(
            checked["expected_tons"],
            checked["observed_tons"],
            rtol=1e-10,
            atol=0.01,
        ):
            raise RuntimeError(
                f"Tonnage reconciliation failure: {name}"
            )

        for metric in [
            "records",
            "positive_records",
            "aggregate_records",
        ]:

            if not checked[
                f"expected_{metric}"
            ].eq(
                checked[f"observed_{metric}"]
            ).all():
                raise RuntimeError(
                    f"{name}: {metric} reconciliation failure"
                )

        print(
            f"PASS | {name:<35} "
            f"{table['total_tons'].sum():,.2f} tons"
        )


def validate_indicators(corridors):

    valid = corridors.loc[
        corridors["total_tons"] > 0
    ]

    tolerance = 1e-8

    balance = valid["directional_balance_pct"]
    overlap = valid["same_commodity_overlap_pct"]
    gap = valid["commodity_composition_gap_pp"]

    if not balance.between(
        -tolerance,
        100.0 + tolerance,
    ).all():
        raise RuntimeError(
            "Directional balance outside valid bounds."
        )

    if not overlap.between(
        -tolerance,
        100.0 + tolerance,
    ).all():
        raise RuntimeError(
            "Commodity overlap outside valid bounds."
        )

    if overlap.gt(balance + tolerance).any():
        raise RuntimeError(
            "Commodity overlap exceeds directional balance."
        )

    if gap.lt(-tolerance).any():
        raise RuntimeError(
            "Negative commodity composition gap."
        )

    print("PASS | Directional indicator bounds")
    print("PASS | Commodity overlap consistency")


# ============================================================
# SUMMARY
# ============================================================


def print_summary(corridors, comparison, benchmark):

    recent = corridors.loc[
        (corridors["dataset"] == REFERENCE_DATASET)
        & (corridors["year"] == RECENT_END_YEAR)
        & (corridors["trade_type_code"] == 1)
        & (corridors["total_tons"] > 0)
    ].copy()

    fields = [
        "state_a",
        "state_b",
        "total_tons",
        "directional_balance_pct",
        "same_commodity_overlap_pct",
        "commodity_composition_gap_pp",
    ]

    print("\n===== LEADING DOMESTIC CORRIDORS =====")

    print(
        recent
        .nlargest(15, "total_tons")[fields]
        .round(2)
        .to_string(index=False)
    )

    print(
        "\n===== BALANCED BUT COMMODITY-DIFFERENT "
        "CORRIDORS ====="
    )

    balanced = recent.loc[
        recent["total_tons"].ge(
            MATERIAL_CORRIDOR_TONS
        )
        & recent["directional_balance_pct"].ge(80)
    ]

    print(
        balanced
        .nlargest(
            15,
            "commodity_composition_gap_pp",
        )[fields]
        .round(2)
        .to_string(index=False)
    )

    print("\n===== RECENT CORRIDOR CHANGE =====")

    print(
        comparison
        .nlargest(
            15,
            f"total_tons_{RECENT_END_YEAR}",
        )[
            [
                "state_a",
                "state_b",
                "volume_difference_pct",
                "balance_difference_pp",
                "overlap_difference_pp",
            ]
        ]
        .round(2)
        .to_string(index=False)
    )

    print("\n===== MATERIAL VERSION SENSITIVITY =====")

    print(
        benchmark.loc[
            benchmark["material_corridor"]
        ]
        .nlargest(
            15,
            "absolute_overlap_difference_pp",
        )[
            [
                "state_a",
                "state_b",
                "volume_difference_pct",
                "balance_difference_pp",
                "overlap_difference_pp",
            ]
        ]
        .round(2)
        .to_string(index=False)
    )


# ============================================================
# ENTRY POINT
# ============================================================


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Assess structural directional freight "
            "balance and commodity composition."
        )
    )

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    args = parser.parse_args()

    catalog_id = args.catalog_id

    print("===== DIRECTIONAL FREIGHT INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {catalog_id}")

    flows, source, source_manifest = load_source(
        catalog_id
    )

    print("\n===== ESTABLISH INTERSTATE CORRIDORS =====")

    interstate = establish_corridors(flows)

    del flows

    print("\n===== BUILD COMMODITY DIRECTIONAL FLOWS =====")

    commodities = build_commodity_directions(
        interstate
    )

    print(f"Commodity observations: {len(commodities):,}")

    print("\n===== BUILD ANNUAL CORRIDOR BALANCE =====")

    corridors = build_corridor_balance(commodities)

    print(f"Corridor observations: {len(corridors):,}")

    print("\n===== BUILD DISTANCE BAND PROFILES =====")

    distances = build_distance_directions(interstate)

    print(f"Distance observations: {len(distances):,}")

    print("\n===== BUILD RECENT CORRIDOR COMPARISON =====")

    comparison = build_recent_comparison(corridors)

    print("\n===== BUILD FAF VERSION BENCHMARK =====")

    benchmark = build_version_benchmark(corridors)

    print("\n===== SOURCE RECONCILIATION =====")

    validate_reconciliation(
        interstate,
        {
            "corridor_commodity_directions": commodities,
            "annual_corridor_balance": corridors,
            "corridor_distance_directions": distances,
        },
    )

    validate_indicators(corridors)

    print_summary(
        corridors,
        comparison,
        benchmark,
    )

    products = {
        "corridor_commodity_directions": commodities,
        "annual_corridor_balance": corridors,
        "corridor_distance_directions": distances,
        "recent_corridor_comparison": comparison,
        "corridor_version_benchmark": benchmark,
    }

    output = (
        ROOT
        / "results"
        / "assessments"
        / catalog_id
        / "directional_freight"
        / f"v{METHODOLOGY_VERSION}"
    )

    manifest = {
        "assessment": "directional_freight",
        "methodology_version": METHODOLOGY_VERSION,
        "catalog_id": catalog_id,
        "dependencies": [
            {
                "path": str(source.relative_to(ROOT)),
                "sha256": checksum(source),
            },
            {
                "path": str(
                    source_manifest.relative_to(ROOT)
                ),
                "sha256": checksum(source_manifest),
            },
        ],
        "interstate_aggregate_records": len(interstate),
        "interstate_short_tons": float(
            interstate["short_tons"].sum()
        ),
        "parameters": {
            "reference_dataset": REFERENCE_DATASET,
            "benchmark_dataset": BENCHMARK_DATASET,
            "recent_start_year": RECENT_START_YEAR,
            "recent_end_year": RECENT_END_YEAR,
            "benchmark_year": BENCHMARK_YEAR,
            "material_corridor_tons": (
                MATERIAL_CORRIDOR_TONS
            ),
            "balanced_corridor_threshold_pct": 80,
            "comparison_trade_type_code": 1,
        },
        "methodology": {
            "geographic_scope": (
                "Nationwide interstate state-pair endpoints"
            ),
            "weight_unit": "short_tons",
            "transportation_mode": "domestic_truck",
            "direction_orientation": (
                "Alphabetical state-name ordering"
            ),
            "directional_balance_pct": (
                "200 * min(A_to_B, B_to_A) / total_tons"
            ),
            "same_commodity_overlap_pct": (
                "200 * sum(min(A_to_B_c, B_to_A_c)) "
                "/ total_tons"
            ),
            "commodity_composition_gap_pp": (
                "directional_balance_pct "
                "- same_commodity_overlap_pct"
            ),
            "missing_direction_policy": (
                "Zero contribution for unrepresented "
                "direction; source presence retained"
            ),
            "zero_total_policy": (
                "Undefined percentage metrics remain null"
            ),
            "distance_band_policy": (
                "Preserve reported distance bands and "
                "unreported categories"
            ),
        },
        "limitations": [
            "Structural freight weight estimates, "
            "not actual truck counts.",

            "State pairs describe freight endpoints, "
            "not observed physical routes.",

            "Commodity overlap does not establish "
            "equipment compatibility or available backhaul.",

            "Different commodities may share compatible "
            "equipment; identical classifications may "
            "require different equipment.",

            "Domestic, import and export classifications "
            "remain separate.",

            "Recent comparisons use common positive-weight "
            "domestic corridors only.",

            "2022 is retained for source-version inspection, "
            "not as the primary operational baseline.",

            "FAF5 and FAF6 benchmark differences are not "
            "temporal freight changes.",

            "FAF5 2024 estimates are preliminary.",

            "FAF6 distance-band information is unavailable.",
        ],
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    write_products(
        products,
        output,
        manifest,
    )

    print(f"\nOutput: {output}")

    print("\n===== DIRECTIONAL FREIGHT ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
