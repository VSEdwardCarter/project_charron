import argparse
import json
from functools import lru_cache
from pathlib import Path

import numpy as np
import pandas as pd
import pyarrow.parquet as pq


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.0"
BATCH_SIZE = 100_000

DATASETS = {
    "FAF5": "fact_freight_flow_faf5.parquet",
    "FAF6": "fact_freight_flow_faf6.parquet",
}

SOURCE_COLUMNS = [
    "faf_version",
    "year",
    "origin_geography_id",
    "destination_geography_id",
    "commodity_id",
    "domestic_mode_code",
    "trade_type_code",
    "distance_band_code",
    "estimate_type",
    "weight_thousand_short_tons",
    "source_release_id",
]

FLOW_KEYS = [
    "dataset",
    "faf_version",
    "source_release_id",
    "estimate_type",
    "year",
    "origin_state_code",
    "origin_state",
    "destination_state_code",
    "destination_state",
    "commodity_code",
    "commodity_name",
    "trade_type_code",
    "distance_band_code",
    "movement_scope",
]


def load_references(catalog_id):

    reference = (
        ROOT / "processed" / "reference" / catalog_id
    )

    geography = {
        row["geography_id"]: row
        for row in pq.read_table(
            reference / "dim_geography.parquet"
        ).to_pylist()
    }

    commodities = {
        row["commodity_id"]: row
        for row in pq.read_table(
            reference / "dim_commodity.parquet"
        ).to_pylist()
    }

    return geography, commodities


def aggregate_dataset(
    dataset,
    path,
    geography,
    commodities,
):

    @lru_cache(maxsize=None)
    def resolve_state(identifier):

        visited = set()

        while identifier is not None:

            if identifier in visited:
                raise RuntimeError(
                    "Circular geographic hierarchy"
                )

            visited.add(identifier)

            row = geography[identifier]

            if row["geography_system"] == "US_STATE_FIPS":

                return (
                    str(row["source_code"]).zfill(2),
                    row["name"],
                )

            identifier = row["parent_geography_id"]

        raise RuntimeError(
            "Unable to resolve domestic freight state"
        )

    parquet = pq.ParquetFile(path)

    aggregates = []
    expected_totals = []
    processed = 0

    print(f"\n===== {dataset} AGGREGATION =====")

    for batch in parquet.iter_batches(
        batch_size=BATCH_SIZE,
        columns=SOURCE_COLUMNS,
    ):

        df = batch.to_pandas()

        if not df["domestic_mode_code"].eq(1).all():
            raise RuntimeError(
                "Unexpected non-truck freight records"
            )

        if not df["trade_type_code"].isin(
            [1, 2, 3]
        ).all():

            raise RuntimeError(
                "Unexpected trade type"
            )

        df["dataset"] = dataset

        origins = df["origin_geography_id"].map(
            resolve_state
        )

        destinations = df[
            "destination_geography_id"
        ].map(resolve_state)

        df["origin_state_code"] = origins.map(
            lambda value: value[0]
        )

        df["origin_state"] = origins.map(
            lambda value: value[1]
        )

        df["destination_state_code"] = destinations.map(
            lambda value: value[0]
        )

        df["destination_state"] = destinations.map(
            lambda value: value[1]
        )

        df["commodity_code"] = (
            df["commodity_id"].map(
                lambda identifier: str(
                    commodities[identifier]["source_code"]
                ).zfill(2)
            )
        )

        df["commodity_name"] = (
            df["commodity_id"].map(
                lambda identifier: commodities[
                    identifier
                ]["name"]
            )
        )

        df["movement_scope"] = np.where(
            df["origin_state_code"].eq(
                df["destination_state_code"]
            ),
            "Intrastate",
            "Interstate",
        )

        df["short_tons"] = (
            pd.to_numeric(
                df["weight_thousand_short_tons"],
                errors="raise",
            )
            * 1000
        )

        valid_weight = (
            df["short_tons"].notna()
            & np.isfinite(df["short_tons"])
            & df["short_tons"].ge(0)
        )

        if not valid_weight.all():
            raise RuntimeError(
                "Invalid structural freight weight"
            )

        df["source_records"] = 1
        df["positive_weight_records"] = (
            df["short_tons"].gt(0).astype("int64")
        )

        metrics = [
            "short_tons",
            "source_records",
            "positive_weight_records",
        ]

        expected_totals.append(
            df.groupby(
                ["dataset", "year", "trade_type_code"]
            )[metrics]
            .sum()
            .reset_index()
        )

        aggregates.append(
            df.groupby(
                FLOW_KEYS,
                dropna=False,
                observed=True,
            )[metrics]
            .sum()
            .reset_index()
        )

        processed += len(df)

        if processed % 500_000 == 0:
            print(f"Processed: {processed:,}")

    flows = (
        pd.concat(aggregates, ignore_index=True)
        .groupby(
            FLOW_KEYS,
            dropna=False,
            observed=True,
        )[metrics]
        .sum()
        .reset_index()
    )

    expected = (
        pd.concat(expected_totals, ignore_index=True)
        .groupby(
            ["dataset", "year", "trade_type_code"]
        )[metrics]
        .sum()
        .reset_index()
    )

    if processed != parquet.metadata.num_rows:
        raise RuntimeError(
            "Source row count mismatch"
        )

    if int(flows["source_records"].sum()) != processed:
        raise RuntimeError(
            "Aggregated row count mismatch"
        )

    print(f"Source records: {processed:,}")
    print(f"Aggregated flows: {len(flows):,}")

    return flows, expected


def reconcile(flows, expected):

    keys = [
        "dataset",
        "year",
        "trade_type_code",
    ]

    metrics = [
        "short_tons",
        "source_records",
        "positive_weight_records",
    ]

    actual = (
        flows.groupby(keys)[metrics]
        .sum()
        .reset_index()
    )

    comparison = expected.merge(
        actual,
        on=keys,
        how="outer",
        suffixes=("_expected", "_actual"),
        indicator=True,
        validate="one_to_one",
    )

    if not comparison["_merge"].eq("both").all():
        raise RuntimeError(
            "Annual trade reconciliation keys differ"
        )

    for metric in metrics:

        left = comparison[f"{metric}_expected"]
        right = comparison[f"{metric}_actual"]

        if metric == "short_tons":

            if not np.allclose(
                left,
                right,
                rtol=1e-12,
                atol=0.01,
            ):

                raise RuntimeError(
                    "Structural tonnage mismatch"
                )

        elif not left.eq(right).all():

            raise RuntimeError(
                f"Structural reconciliation failed: {metric}"
            )

    print(
        comparison[
            [
                "dataset",
                "year",
                "trade_type_code",
                "short_tons_actual",
                "source_records_actual",
            ]
        ].round(2).to_string(index=False)
    )

    print("PASS | Annual and trade-type reconciliation")


def build_national_commodity(flows):

    return (
        flows.groupby(
            [
                "dataset",
                "faf_version",
                "year",
                "commodity_code",
                "commodity_name",
                "trade_type_code",
                "movement_scope",
                "distance_band_code",
            ],
            dropna=False,
            observed=True,
        )
        .agg(
            short_tons=("short_tons", "sum"),
            source_records=("source_records", "sum"),
        )
        .reset_index()
    )


def build_state_balances(flows):

    interstate = flows.loc[
        flows["movement_scope"].eq("Interstate")
    ].copy()

    common = [
        "dataset",
        "faf_version",
        "year",
        "commodity_code",
        "commodity_name",
        "trade_type_code",
    ]

    outbound = interstate[
        common + [
            "origin_state_code",
            "origin_state",
            "short_tons",
        ]
    ].rename(columns={
        "origin_state_code": "state_code",
        "origin_state": "state",
    })

    outbound["direction"] = "outbound"

    inbound = interstate[
        common + [
            "destination_state_code",
            "destination_state",
            "short_tons",
        ]
    ].rename(columns={
        "destination_state_code": "state_code",
        "destination_state": "state",
    })

    inbound["direction"] = "inbound"

    directional = pd.concat(
        [outbound, inbound],
        ignore_index=True,
    )

    balances = directional.pivot_table(
        index=common + ["state_code", "state"],
        columns="direction",
        values="short_tons",
        aggfunc="sum",
        fill_value=0,
    ).reset_index()

    balances.columns.name = None

    balances["net_outbound_tons"] = (
        balances["outbound"] - balances["inbound"]
    )

    balances["directional_tons"] = (
        balances["outbound"] + balances["inbound"]
    )

    balances["imbalance_index"] = (
        balances["net_outbound_tons"]
        / balances["directional_tons"].where(
            balances["directional_tons"].gt(0)
        )
        * 100
    )

    totals = balances.groupby(
        ["dataset", "year"]
    ).agg(
        inbound=("inbound", "sum"),
        outbound=("outbound", "sum"),
    )

    if not np.allclose(
        totals["inbound"],
        totals["outbound"],
        rtol=1e-12,
        atol=0.01,
    ):

        raise RuntimeError(
            "National directional balance mismatch"
        )

    return balances


def build_annual_state_balance(commodity_balances):

    annual = (
        commodity_balances.groupby(
            [
                "dataset",
                "faf_version",
                "year",
                "state_code",
                "state",
            ]
        )[["outbound", "inbound"]]
        .sum()
        .reset_index()
    )

    annual["net_outbound_tons"] = (
        annual["outbound"] - annual["inbound"]
    )

    annual["directional_tons"] = (
        annual["outbound"] + annual["inbound"]
    )

    annual["imbalance_index"] = (
        annual["net_outbound_tons"]
        / annual["directional_tons"].where(
            annual["directional_tons"].gt(0)
        )
        * 100
    )

    return annual


def build_version_benchmark(balances):

    # Compare only years available in both versions.

    first = balances.loc[
        balances["dataset"].eq("FAF5")
    ]

    second = balances.loc[
        balances["dataset"].eq("FAF6")
    ]

    keys = [
        "year",
        "state_code",
        "state",
    ]

    fields = keys + [
        "inbound",
        "outbound",
        "net_outbound_tons",
        "directional_tons",
        "imbalance_index",
    ]

    comparison = first[fields].merge(
        second[fields],
        on=keys,
        how="inner",
        suffixes=("_faf5", "_faf6"),
        validate="one_to_one",
    )

    comparison["direction_reversal"] = (
        comparison["net_outbound_tons_faf5"]
        * comparison["net_outbound_tons_faf6"]
        < 0
    )

    comparison["outbound_difference_pct"] = (
        (
            comparison["outbound_faf6"]
            / comparison["outbound_faf5"].where(
                comparison["outbound_faf5"].gt(0)
            )
        )
        - 1
    ) * 100

    comparison["inbound_difference_pct"] = (
        (
            comparison["inbound_faf6"]
            / comparison["inbound_faf5"].where(
                comparison["inbound_faf5"].gt(0)
            )
        )
        - 1
    ) * 100

    return comparison


def write_products(products, output):

    manifest = []

    for name, table in products.items():

        destination = output / f"{name}.parquet"
        temporary = destination.with_suffix(
            ".parquet.part"
        )

        table.to_parquet(
            temporary,
            index=False,
            compression="zstd",
        )

        actual = pq.ParquetFile(
            temporary
        ).metadata.num_rows

        if actual != len(table):
            raise RuntimeError(
                f"Persistence validation failed: {name}"
            )

        temporary.replace(destination)

        manifest.append({
            "name": name,
            "file": destination.name,
            "records": len(table),
            "bytes": destination.stat().st_size,
        })

        print(
            f"{name:34s} "
            f"{len(table):>12,} records"
        )

    return manifest


def main():

    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    args = parser.parse_args()

    validation = (
        ROOT / "results" / "validation"
        / args.catalog_id
        / "analytical_validation.json"
    )

    if not validation.is_file():
        raise RuntimeError(
            "Analytical validation report is missing"
        )

    geography, commodities = load_references(
        args.catalog_id
    )

    facts = (
        ROOT / "processed" / "facts"
        / args.catalog_id / "faf"
    )

    print("===== STRUCTURAL FREIGHT INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {args.catalog_id}")

    all_flows = []
    all_expected = []

    for dataset, filename in DATASETS.items():

        flows, expected = aggregate_dataset(
            dataset,
            facts / filename,
            geography,
            commodities,
        )

        all_flows.append(flows)
        all_expected.append(expected)

    flows = pd.concat(
        all_flows,
        ignore_index=True,
    )

    expected = pd.concat(
        all_expected,
        ignore_index=True,
    )

    print("\n===== STRUCTURAL SOURCE RECONCILIATION =====")

    reconcile(flows, expected)

    print("\n===== BUILD NATIONAL COMMODITY PRODUCTS =====")

    national = build_national_commodity(flows)

    print("\n===== BUILD DIRECTIONAL BALANCES =====")

    commodity_balances = build_state_balances(flows)

    annual_balances = build_annual_state_balance(
        commodity_balances
    )

    benchmark = build_version_benchmark(
        annual_balances
    )

    print("\n===== FAF VERSION COMPARISON =====")

    reversals = benchmark.loc[
        benchmark["direction_reversal"]
    ]

    print(
        f"State benchmark records: {len(benchmark):,}"
    )

    print(
        f"Direction reversals: {len(reversals):,}"
    )

    print(
        reversals[
            [
                "year",
                "state",
                "net_outbound_tons_faf5",
                "net_outbound_tons_faf6",
            ]
        ].round(2).to_string(index=False)
    )

    print("\n===== NATIONAL MOVEMENT SCOPE =====")
    print("Units: million short tons")

    scope = national.pivot_table(
        index=["dataset", "year"],
        columns="movement_scope",
        values="short_tons",
        aggfunc="sum",
    )

    print((scope / 1_000_000).round(3).to_string())

    output = (
        ROOT / "results" / "assessments"
        / args.catalog_id
        / "structural_freight"
        / f"v{METHODOLOGY_VERSION}"
    )

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    products = {
        "state_commodity_flows": flows,
        "national_commodity_flows": national,
        "state_commodity_balances": commodity_balances,
        "annual_state_balances": annual_balances,
        "state_version_benchmark": benchmark,
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    product_manifest = write_products(
        products,
        output,
    )

    manifest = {
        "catalog_id": args.catalog_id,
        "methodology_version": METHODOLOGY_VERSION,
        "source_release_ids": sorted(
            flows["source_release_id"].unique().tolist()
        ),
        "source_records": int(
            flows["source_records"].sum()
        ),
        "source_datasets": list(DATASETS),
        "weight_unit": "short_tons",
        "products": product_manifest,
        "limitations": [
            "FAF versions must not be combined into one total",
            "FAF6 is an independent benchmark",
            "Different versions may contain different estimates",
            "Annual flows do not measure seasonality",
            "Tonnage does not represent shipment counts",
            "State flows use domestic movement endpoints",
            "Interstate scope does not represent routed paths",
            "Freight imbalance does not establish backhaul demand",
            "Commodity type does not establish required equipment",
            "Missing distance bands are retained",
            "Gateway-specific analysis is performed separately",
        ],
    }

    temporary = output / "manifest.json.part"

    temporary.write_text(
        json.dumps(manifest, indent=2) + "\n",
        encoding="utf-8",
    )

    temporary.replace(
        output / "manifest.json"
    )

    print(f"\nOutput: {output}")
    print("\n===== STRUCTURAL FREIGHT ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
