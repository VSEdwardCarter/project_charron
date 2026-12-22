import argparse
import hashlib
import json
import math

from pathlib import Path

import numpy as np
import pandas as pd
import pyarrow.parquet as pq


ROOT = Path(__file__).resolve().parents[1]


def checksum(path):

    digest = hashlib.sha256()

    with path.open("rb") as handle:

        for block in iter(
            lambda: handle.read(1024 * 1024),
            b"",
        ):

            digest.update(block)

    return digest.hexdigest()


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def registered_file(release, relative):

    relative = str(relative)

    matches = [
        entry
        for entry in release["files"]
        if entry["path"] == relative
    ]

    require(
        len(matches) == 1,
        f"Expected one registered file: {relative}",
    )

    entry = matches[0]

    path = ROOT / relative

    require(
        path.is_file(),
        f"Missing registered file: {relative}",
    )

    require(
        path.stat().st_size == entry["bytes"],
        f"Registered file size mismatch: {relative}",
    )

    actual_checksum = checksum(path)

    require(
        actual_checksum == entry["sha256"],
        f"Registered file checksum mismatch: {relative}",
    )

    print(f"PASS | {path.name}")

    return path, entry


def build_zone_balances(
    catalog_id,
    release_id,
    year=2024,
):

    release_path = (
        ROOT
        / "results/releases"
        / catalog_id
        / f"{release_id}.json"
    )

    release = json.loads(
        release_path.read_text(encoding="utf-8")
    )

    require(
        release["catalog_id"] == catalog_id,
        "Release catalog mismatch.",
    )

    require(
        release["release_id"] == release_id,
        "Release identity mismatch.",
    )

    reference = (
        Path("processed/reference")
        / catalog_id
    )

    facts = (
        Path("processed/facts")
        / catalog_id
        / "faf"
        / "fact_freight_flow_faf5.parquet"
    )

    print("\n===== VALIDATE SOURCE DEPENDENCIES =====")

    geography_path, geography_entry = registered_file(
        release,
        reference / "dim_geography.parquet",
    )

    commodity_path, commodity_entry = registered_file(
        release,
        reference / "dim_commodity.parquet",
    )

    facts_path, facts_entry = registered_file(
        release,
        facts,
    )

    geography = pq.read_table(
        geography_path
    ).to_pandas()

    geography = geography.loc[
        geography["geography_system"].eq("FAF_DOMESTIC")
        & geography["geography_system_version"].eq("5.7.1")
    ].copy()

    require(
        len(geography) == 132,
        "Unexpected FAF5 geographic coverage.",
    )

    require(
        geography["geography_id"].is_unique,
        "Duplicate FAF5 geography identifiers.",
    )

    geography["source_code"] = (
        geography["source_code"]
        .astype(str)
        .str.zfill(3)
    )

    zone_codes = geography.set_index(
        "geography_id"
    )["source_code"].to_dict()

    zone_names = geography.set_index(
        "geography_id"
    )["name"].to_dict()

    commodities = pq.read_table(
        commodity_path
    ).to_pandas()

    commodities = commodities.loc[
        commodities["classification_system"].eq(
            "FAF_SCTG2"
        )
    ].copy()

    require(
        commodities["commodity_id"].is_unique,
        "Duplicate FAF commodity identifiers.",
    )

    commodity_codes = commodities.set_index(
        "commodity_id"
    )["source_code"].astype(str).str.zfill(2).to_dict()

    commodity_names = commodities.set_index(
        "commodity_id"
    )["name"].to_dict()

    print("\n===== SELECT DOMESTIC TRUCK FLOWS =====")

    columns = [
        "faf_version",
        "year",
        "origin_geography_id",
        "destination_geography_id",
        "commodity_id",
        "domestic_mode_code",
        "trade_type_code",
        "weight_thousand_short_tons",
    ]

    flows = pq.read_table(
        facts_path,
        columns=columns,
        filters=[
            ("year", "=", year),
            ("trade_type_code", "=", 1),
            ("domestic_mode_code", "=", 1),
        ],
    ).to_pandas()

    require(
        not flows.empty,
        "No eligible domestic truck observations.",
    )

    require(
        flows["faf_version"].eq("5.7.1").all(),
        "Unexpected FAF version.",
    )

    require(
        flows["origin_geography_id"]
        .isin(zone_codes)
        .all(),
        "Unresolved freight origin.",
    )

    require(
        flows["destination_geography_id"]
        .isin(zone_codes)
        .all(),
        "Unresolved freight destination.",
    )

    require(
        flows["commodity_id"]
        .isin(commodity_codes)
        .all(),
        "Unresolved freight commodity.",
    )

    weights = flows["weight_thousand_short_tons"]

    require(
        weights.notna().all()
        and np.isfinite(weights).all()
        and weights.ge(0).all(),
        "Invalid freight weight observations.",
    )

    flows["short_tons"] = weights * 1000.0

    require(
        np.isfinite(flows["short_tons"]).all(),
        "Invalid converted freight weights.",
    )

    print(f"Selected source rows: {len(flows):,}")

    print("\n===== AGGREGATE FREIGHT ZONE ACTIVITY =====")

    local_mask = (
        flows["origin_geography_id"]
        .eq(flows["destination_geography_id"])
    )

    local = flows.loc[local_mask]

    interzone = flows.loc[~local_mask]

    def aggregate(table, geography_field, name):

        result = (
            table.groupby(
                [geography_field, "commodity_id"]
            )["short_tons"]
            .sum()
            .rename(name)
        )

        result.index = result.index.set_names(
            ["geography_id", "commodity_id"]
        )

        return result

    outbound = aggregate(
        interzone,
        "origin_geography_id",
        "outbound_tons",
    )

    inbound = aggregate(
        interzone,
        "destination_geography_id",
        "inbound_tons",
    )

    local_activity = aggregate(
        local,
        "origin_geography_id",
        "within_zone_tons",
    )

    balances = pd.concat(
        [
            outbound,
            inbound,
            local_activity,
        ],
        axis=1,
    )

    for field in [
        "outbound_tons",
        "inbound_tons",
        "within_zone_tons",
    ]:

        balances[f"{field}_reported"] = (
            balances[field].notna()
        )

        balances[field] = (
            balances[field].fillna(0.0)
        )

    balances = balances.reset_index()

    balances["combined_tons"] = (
        balances["outbound_tons"]
        + balances["inbound_tons"]
        + balances["within_zone_tons"]
    )

    balances["net_outbound_tons"] = (
        balances["outbound_tons"]
        - balances["inbound_tons"]
    )

    directional_tons = (
        balances["outbound_tons"]
        + balances["inbound_tons"]
    )

    balances["imbalance_index"] = (
        100.0
        * balances["net_outbound_tons"]
        / directional_tons.where(
            directional_tons.gt(0)
        )
    )

    balances["zone_code"] = (
        balances["geography_id"].map(zone_codes)
    )

    balances["zone_name"] = (
        balances["geography_id"].map(zone_names)
    )

    balances["commodity_code"] = (
        balances["commodity_id"].map(commodity_codes)
    )

    balances["commodity_name"] = (
        balances["commodity_id"].map(commodity_names)
    )

    balances["year"] = year

    balances["faf_version"] = "5.7.1"

    balances = balances.sort_values(
        ["commodity_code", "zone_code"]
    ).reset_index(drop=True)

    print("\n===== RECONCILE FREIGHT WEIGHT =====")

    interzone_tons = float(
        interzone["short_tons"].sum()
    )

    within_zone_tons = float(
        local["short_tons"].sum()
    )

    total_tons = float(
        flows["short_tons"].sum()
    )

    comparisons = [
        (
            "Outbound interzone freight",
            balances["outbound_tons"].sum(),
            interzone_tons,
        ),
        (
            "Inbound interzone freight",
            balances["inbound_tons"].sum(),
            interzone_tons,
        ),
        (
            "Within-zone freight",
            balances["within_zone_tons"].sum(),
            within_zone_tons,
        ),
        (
            "Combined zone activity",
            balances["combined_tons"].sum(),
            2 * interzone_tons + within_zone_tons,
        ),
        (
            "Source freight movement weight",
            interzone_tons + within_zone_tons,
            total_tons,
        ),
    ]

    for name, observed, expected in comparisons:

        require(
            math.isclose(
                observed,
                expected,
                rel_tol=1e-10,
                abs_tol=0.01,
            ),
            f"Weight reconciliation failed: {name}",
        )

        print(f"PASS | {name}: {observed:,.2f}")

    require(
        not balances.duplicated(
            ["zone_code", "commodity_code"]
        ).any(),
        "Duplicate zone and commodity observations.",
    )

    valid_indices = balances[
        "imbalance_index"
    ].dropna()

    require(
        valid_indices.between(
            -100.000001,
            100.000001,
        ).all(),
        "Directional imbalance outside valid bounds.",
    )

    print("PASS | Zone and commodity uniqueness")
    print("PASS | Directional imbalance bounds")

    print("\n===== FREIGHT ZONE COVERAGE =====")

    print(
        f"Represented zones: "
        f"{balances['zone_code'].nunique()}"
    )

    print(
        f"Represented commodities: "
        f"{balances['commodity_code'].nunique()}"
    )

    print(f"Zone commodity observations: {len(balances):,}")

    return {
        "records": balances,
        "source_path": facts_entry["path"],
        "source_sha256": facts_entry["sha256"],
        "source_records": pq.ParquetFile(
            facts_path
        ).metadata.num_rows,
        "selected_source_records": len(flows),
        "dependencies": [
            geography_entry,
            commodity_entry,
            facts_entry,
        ],
        "year": year,
        "faf_version": "5.7.1",
        "total_source_short_tons": total_tons,
        "interzone_short_tons": interzone_tons,
        "within_zone_short_tons": within_zone_tons,
    }


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Aggregate domestic FAF5 truck freight "
            "by zone and commodity."
        )
    )

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    parser.add_argument(
        "--release-id",
        required=True,
    )

    parser.add_argument(
        "--year",
        type=int,
        default=2024,
    )

    args = parser.parse_args()

    result = build_zone_balances(
        args.catalog_id,
        args.release_id,
        args.year,
    )

    balances = result["records"]

    print("\n===== LEADING FREIGHT ZONES =====")

    totals = (
        balances.groupby(
            ["zone_code", "zone_name"]
        )[
            [
                "outbound_tons",
                "inbound_tons",
                "within_zone_tons",
                "combined_tons",
            ]
        ]
        .sum()
        .sort_values(
            "combined_tons",
            ascending=False,
        )
        .head(15)
    )

    print(
        totals.round(2).to_string()
    )

    print("\n===== ZONE FREIGHT VALIDATION COMPLETE =====")


if __name__ == "__main__":
    main()
