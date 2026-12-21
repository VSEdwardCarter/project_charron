import argparse
import json
from pathlib import Path

import numpy as np
import pandas as pd
import pyarrow.parquet as pq

from assess_structural_freight import (
    load_references,
    write_products,
)


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.0"
BATCH_SIZE = 100_000

DATASETS = {
    "FAF5": "fact_freight_flow_faf5.parquet",
    "FAF6": "fact_freight_flow_faf6.parquet",
}

MODE_LABELS = {
    1: "Truck",
    2: "Rail",
    3: "Water",
    4: "Air",
    5: "Multiple modes",
    6: "Pipeline",
    7: "Other",
    8: "No domestic mode",
}

COLUMNS = [
    "faf_version",
    "source_release_id",
    "estimate_type",
    "year",
    "trade_type_code",
    "domestic_mode_code",
    "foreign_inbound_mode_code",
    "foreign_outbound_mode_code",
    "origin_geography_id",
    "destination_geography_id",
    "foreign_origin_geography_id",
    "foreign_destination_geography_id",
    "commodity_id",
    "distance_band_code",
    "weight_thousand_short_tons",
]

GATEWAY_KEYS = [
    "dataset",
    "faf_version",
    "source_release_id",
    "estimate_type",
    "year",
    "trade_type_code",
    "trade",
    "international_mode_code",
    "international_mode",
    "gateway_geography_id",
    "gateway",
    "foreign_geography_id",
    "foreign_region",
    "commodity_code",
    "commodity_name",
    "distance_band_code",
]

METRICS = [
    "short_tons",
    "source_records",
    "positive_weight_records",
]


def aggregate(df, keys):

    return (
        df.groupby(
            keys,
            dropna=False,
            observed=True,
        )[METRICS]
        .sum()
        .reset_index()
    )


def aggregate_gateways(
    dataset,
    path,
    geography,
    commodities,
):

    print(f"\n===== {dataset} GATEWAY AGGREGATION =====")

    parquet = pq.ParquetFile(path)

    aggregates = []

    processed = 0
    selected = 0

    for batch in parquet.iter_batches(
        batch_size=BATCH_SIZE,
        columns=COLUMNS,
    ):

        df = batch.to_pandas()

        processed += len(df)

        df = df.loc[
            df["trade_type_code"].isin([2, 3])
            & df["domestic_mode_code"].eq(1)
        ].copy()

        if df.empty:
            continue

        selected += len(df)

        imports = df["trade_type_code"].eq(2)

        df["dataset"] = dataset

        df["trade"] = np.where(
            imports,
            "Import",
            "Export",
        )

        df["gateway_geography_id"] = (
            df["origin_geography_id"].where(
                imports,
                df["destination_geography_id"],
            )
        )

        df["foreign_geography_id"] = (
            df["foreign_origin_geography_id"].where(
                imports,
                df["foreign_destination_geography_id"],
            )
        )

        df["international_mode_code"] = (
            df["foreign_inbound_mode_code"].where(
                imports,
                df["foreign_outbound_mode_code"],
            )
        )

        df["international_mode"] = (
            df["international_mode_code"]
            .map(MODE_LABELS)
            .fillna("Unspecified")
        )

        df["gateway"] = (
            df["gateway_geography_id"].map(
                lambda identifier: geography[
                    identifier
                ]["name"]
            )
        )

        df["foreign_region"] = (
            df["foreign_geography_id"].map(
                lambda identifier: (
                    geography[identifier]["name"]
                    if pd.notna(identifier)
                    else None
                )
            )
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
                "Invalid gateway freight weight"
            )

        df["source_records"] = 1

        df["positive_weight_records"] = (
            df["short_tons"].gt(0).astype("int64")
        )

        aggregates.append(
            aggregate(df, GATEWAY_KEYS)
        )

        if processed % 500_000 == 0:

            print(
                f"Processed: {processed:,} | "
                f"International: {selected:,}"
            )

    result = aggregate(
        pd.concat(
            aggregates,
            ignore_index=True,
        ),
        GATEWAY_KEYS,
    )

    if processed != parquet.metadata.num_rows:
        raise RuntimeError(
            "Source record count mismatch"
        )

    if int(result["source_records"].sum()) != selected:
        raise RuntimeError(
            "Gateway record reconciliation failed"
        )

    print(f"Source records: {processed:,}")
    print(f"International records: {selected:,}")
    print(f"Aggregated gateway flows: {len(result):,}")

    return result


def reconcile_structural(gateways, structural_path):

    structural = pq.read_table(
        structural_path,
        columns=[
            "dataset",
            "year",
            "trade_type_code",
            "short_tons",
            "source_records",
            "positive_weight_records",
        ],
    ).to_pandas()

    structural = structural.loc[
        structural["trade_type_code"].isin([2, 3])
    ]

    keys = [
        "dataset",
        "year",
        "trade_type_code",
    ]

    expected = aggregate(structural, keys)
    observed = aggregate(gateways, keys)

    comparison = expected.merge(
        observed,
        on=keys,
        how="outer",
        suffixes=("_expected", "_observed"),
        indicator=True,
        validate="one_to_one",
    )

    if not comparison["_merge"].eq("both").all():
        raise RuntimeError(
            "Structural reconciliation keys differ"
        )

    if not np.allclose(
        comparison["short_tons_expected"],
        comparison["short_tons_observed"],
        rtol=1e-12,
        atol=0.01,
    ):

        raise RuntimeError(
            "Gateway tonnage reconciliation failed"
        )

    for metric in [
        "source_records",
        "positive_weight_records",
    ]:

        if not comparison[
            f"{metric}_expected"
        ].eq(
            comparison[f"{metric}_observed"]
        ).all():

            raise RuntimeError(
                f"Reconciliation failed: {metric}"
            )

    print(
        comparison[
            keys + [
                "short_tons_observed",
                "source_records_observed",
            ]
        ].round(2).to_string(index=False)
    )

    print("PASS | Structural international tonnage")
    print("PASS | Structural international record counts")


def build_mode_totals(gateways):

    return aggregate(
        gateways,
        [
            "dataset",
            "faf_version",
            "year",
            "trade_type_code",
            "trade",
            "international_mode_code",
            "international_mode",
        ],
    )


def build_gateway_totals(gateways):

    return aggregate(
        gateways,
        [
            "dataset",
            "faf_version",
            "year",
            "trade_type_code",
            "trade",
            "gateway_geography_id",
            "gateway",
            "international_mode_code",
            "international_mode",
        ],
    )


def build_short_haul(gateways):

    # FAF6 benchmark does not contain distance bands.
    # Restrict this indicator to FAF5.

    waterborne = gateways.loc[
        gateways["dataset"].eq("FAF5")
        & gateways["international_mode_code"].eq(3)
    ].copy()

    short_haul = waterborne.loc[
        waterborne["distance_band_code"].eq(1)
    ].copy()

    if short_haul.empty:
        raise RuntimeError(
            "No waterborne short-haul observations"
        )

    by_commodity = aggregate(
        short_haul,
        [
            "dataset",
            "faf_version",
            "year",
            "trade_type_code",
            "trade",
            "gateway_geography_id",
            "gateway",
            "commodity_code",
            "commodity_name",
        ],
    )

    keys = [
        "dataset",
        "faf_version",
        "year",
        "trade_type_code",
        "trade",
    ]

    annual = (
        waterborne.groupby(keys)["short_tons"]
        .sum()
        .rename("all_waterborne_tons")
        .to_frame()
        .join(
            short_haul.groupby(keys)["short_tons"]
            .sum()
            .rename("short_haul_tons")
        )
        .reset_index()
    )

    annual["short_haul_pct"] = (
        annual["short_haul_tons"]
        / annual["all_waterborne_tons"].where(
            annual["all_waterborne_tons"].gt(0)
        )
        * 100
    )

    if annual["short_haul_tons"].gt(
        annual["all_waterborne_tons"] + 0.01
    ).any():

        raise RuntimeError(
            "Short-haul freight exceeds waterborne total"
        )

    if not np.isclose(
        by_commodity["short_tons"].sum(),
        short_haul["short_tons"].sum(),
        rtol=1e-12,
        atol=0.01,
    ):

        raise RuntimeError(
            "Short-haul commodity reconciliation failed"
        )

    print("PASS | Short-haul commodity reconciliation")

    return by_commodity, annual


def main():

    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    args = parser.parse_args()

    print("===== INTERNATIONAL GATEWAY INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {args.catalog_id}")

    validation = (
        ROOT / "results" / "validation"
        / args.catalog_id
        / "analytical_validation.json"
    )

    if not validation.is_file():
        raise RuntimeError(
            "Analytical validation report is missing"
        )

    assessment = (
        ROOT / "results" / "assessments"
        / args.catalog_id
    )

    structural_path = (
        assessment / "structural_freight"
        / "v1.0.0" / "state_commodity_flows.parquet"
    )

    if not structural_path.is_file():
        raise RuntimeError(
            "Structural freight assessment is required"
        )

    geography, commodities = load_references(
        args.catalog_id
    )

    facts = (
        ROOT / "processed" / "facts"
        / args.catalog_id / "faf"
    )

    results = []

    for dataset, filename in DATASETS.items():

        result = aggregate_gateways(
            dataset,
            facts / filename,
            geography,
            commodities,
        )

        results.append(result)

    gateways = pd.concat(
        results,
        ignore_index=True,
    )

    print("\n===== STRUCTURAL RECONCILIATION =====")

    reconcile_structural(
        gateways,
        structural_path,
    )

    print("\n===== BUILD INTERNATIONAL MODE TOTALS =====")

    modes = build_mode_totals(gateways)

    print("\n===== BUILD GATEWAY TOTALS =====")

    totals = build_gateway_totals(gateways)

    print("\n===== BUILD WATERBORNE SHORT-HAUL INDICATOR =====")

    short_haul, annual = build_short_haul(gateways)

    print("\n===== ANNUAL SHORT-HAUL INDICATOR =====")

    print(
        annual[
            [
                "year",
                "trade",
                "all_waterborne_tons",
                "short_haul_tons",
                "short_haul_pct",
            ]
        ].round(3).to_string(index=False)
    )

    print("\n===== LEADING SHORT-HAUL GATEWAYS =====")
    print("Units: million short tons")

    latest_year = int(short_haul["year"].max())

    for trade in ["Import", "Export"]:

        selected = short_haul.loc[
            short_haul["year"].eq(latest_year)
            & short_haul["trade"].eq(trade)
        ]

        leaders = (
            selected.groupby("gateway")["short_tons"]
            .sum()
            .sort_values(ascending=False)
            .head(10)
            / 1_000_000
        )

        print(f"\n--- {latest_year} | {trade} ---")
        print(leaders.round(3).to_string())

    output = (
        assessment / "international_gateways"
        / f"v{METHODOLOGY_VERSION}"
    )

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    products = {
        "international_gateway_flows": gateways,
        "international_mode_totals": modes,
        "annual_gateway_totals": totals,
        "waterborne_short_haul_commodities": short_haul,
        "waterborne_short_haul_annual": annual,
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
            gateways["source_release_id"].unique().tolist()
        ),
        "source_records": int(
            gateways["source_records"].sum()
        ),
        "source_datasets": list(DATASETS),
        "weight_unit": "short_tons",
        "products": product_manifest,
        "limitations": [
            "FAF datasets are annual estimates",
            "FAF versions must remain separate",
            "Gateways represent FAF geographic zones",
            "Gateway zones are not individual terminals",
            "Short-haul indicator is restricted to FAF5",
            "Distance band 1 represents under 100 miles",
            "Waterborne short-haul freight is a drayage proxy",
            "Containerization is not established",
            "Tonnage does not represent container counts",
            "Equipment requirements cannot be inferred conclusively",
        ],
    }

    temporary = output / "manifest.json.part"

    temporary.write_text(
        json.dumps(manifest, indent=2) + "\n",
        encoding="utf-8",
    )

    temporary.replace(output / "manifest.json")

    print(f"\nOutput: {output}")
    print("\n===== INTERNATIONAL GATEWAY ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
