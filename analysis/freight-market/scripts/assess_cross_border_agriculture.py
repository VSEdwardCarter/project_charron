import argparse
import json

import numpy as np
import pandas as pd

from reference_dimensions import get_source_files

from assess_agricultural_evidence import (
    ROOT,
    checksum,
    read_product,
    write_products,
)


METHODOLOGY_VERSION = "1.0.0"

CENSUS_REFERENCE = (
    "https://www.census.gov/foreign-trade/"
    "schedules/d/distcode.html"
)

SCENARIOS = {
    "direct_only": {
        "direct_name_match",
    },
    "supported": {
        "direct_name_match",
        "supported_alias",
        "supported_port_aggregation",
    },
    "expanded_provisional": {
        "direct_name_match",
        "supported_alias",
        "supported_port_aggregation",
        "provisional_association",
    },
}

ALIASES = {
    "pharr texas": {
        "country": "MX",
        "port_code": "2305",
        "status": "supported_port_aggregation",
        "reference": CENSUS_REFERENCE,
    },
    "lynden washington": {
        "country": "CA",
        "port_code": "3023",
        "status": "supported_alias",
        "reference": (
            "https://www.gsa.gov/orphaned/gsa-home-page/"
            "real-estate/ongoing-construction-projects/"
            "kenneth-g-ward-land-port-of-entry"
        ),
    },
    "lake champlain new york": {
        "country": "CA",
        "port_code": "0712",
        "status": "provisional_association",
        "reference": CENSUS_REFERENCE,
    },
    "buffalo new york": {
        "country": "CA",
        "port_code": "0901",
        "status": "provisional_association",
        "reference": CENSUS_REFERENCE,
    },
}

DEFERRED = {
    "calexico california",
}


def parse_arguments():

    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--catalog-id",
        required=True,
    )

    parser.add_argument(
        "--recent-start-year",
        type=int,
        default=2023,
    )

    parser.add_argument(
        "--baseline-end-year",
        type=int,
        default=2025,
    )

    return parser.parse_args()


def load_agriculture(paths, start, end):

    frames = []

    for path in paths:

        frame = pd.read_csv(
            path,
            usecols=[
                "date",
                "year",
                "region",
                "origin",
                "district",
                "commodity",
                "mode",
                "tenkunits",
            ],
            low_memory=False,
        )

        selected = frame.loc[
            frame["year"].between(start, end)
            & frame["origin"].str.upper().isin([
                "CANADA",
                "MEXICO",
            ])
        ].copy()

        if not selected.empty:
            frames.append(selected)

    if not frames:
        raise RuntimeError("No international observations")

    agriculture = pd.concat(
        frames,
        ignore_index=True,
    )

    agriculture["date"] = pd.to_datetime(
        agriculture["date"],
        format="mixed",
        errors="raise",
    )

    if not agriculture["date"].dt.year.eq(
        agriculture["year"]
    ).all():

        raise RuntimeError(
            "Source observation year mismatch"
        )

    if not agriculture["mode"].str.upper().eq("TRUCK").all():

        raise RuntimeError(
            "Unexpected agricultural transportation mode"
        )

    agriculture["month_start"] = (
        agriculture["date"]
        .dt.to_period("M")
        .dt.to_timestamp()
    )

    agriculture["short_tons"] = pd.to_numeric(
        agriculture["tenkunits"],
        errors="raise",
    ) * 5

    if np.isinf(agriculture["short_tons"]).any():
        raise RuntimeError("Nonfinite agricultural weight")

    return agriculture


def build_port_references(geography):

    names = geography.set_index(
        "geography_id"
    )["name"]

    ports = geography.loc[
        (geography["geography_system"] == "BTS_BORDER")
        & (geography["geography_type"] == "land_port_of_entry")
    ].copy()

    ports["state"] = (
        ports["parent_geography_id"].map(names)
    )

    ports["country"] = ports["source_code"].map(
        lambda value: {
            "US-Canada Border": "CA",
            "US-Mexico Border": "MX",
        }[json.loads(value)[1]]
    )

    ports["port_code"] = ports["source_code"].map(
        lambda value: str(
            json.loads(value)[2]
        ).zfill(4)
    )

    if ports.duplicated([
        "country",
        "port_code",
    ]).any():

        raise RuntimeError("Repeated border port code")

    by_name = {}
    by_code = {}

    for row in ports.itertuples():

        record = {
            "port_geography_id": row.geography_id,
            "port": row.name,
            "state": row.state,
            "border_country": row.country,
            "port_code": row.port_code,
        }

        code_key = (
            row.country,
            row.port_code,
        )

        by_code[code_key] = record

        if pd.notna(row.state):

            name_key = (
                f"{row.name} {row.state}"
                .casefold()
                .strip()
            )

            if name_key in by_name:

                raise RuntimeError(
                    f"Ambiguous port name: {name_key}"
                )

            by_name[name_key] = record

    return by_name, by_code


def normalize_district(value):

    normalized = str(value).casefold().strip()

    for prefix in [
        "mexico crossings through ",
        "imports through ",
    ]:

        if normalized.startswith(prefix):

            return normalized[len(prefix):]

    return normalized


def build_crosswalk(agriculture, geography):

    by_name, by_code = build_port_references(
        geography
    )

    records = []

    for district in agriculture["district"].drop_duplicates():

        normalized = normalize_district(district)

        record = {
            "district": district,
            "normalized_district": normalized,
            "port_geography_id": None,
            "port": None,
            "state": None,
            "border_country": None,
            "port_code": None,
            "mapping_status": "unresolved_district",
            "mapping_reference": None,
        }

        if normalized in DEFERRED:

            record["mapping_status"] = (
                "requires_gateway_verification"
            )

        elif normalized in ALIASES:

            alias = ALIASES[normalized]

            key = (
                alias["country"],
                alias["port_code"],
            )

            if key not in by_code:

                raise RuntimeError(
                    f"Approved port code not found: {key}"
                )

            record.update(by_code[key])

            record["mapping_status"] = alias["status"]

            record["mapping_reference"] = (
                alias["reference"]
            )

        elif normalized in by_name:

            record.update(by_name[normalized])

            record["mapping_status"] = (
                "direct_name_match"
            )

        records.append(record)

    return pd.DataFrame(records)


def build_monthly_detail(agriculture, crosswalk):

    mapped = agriculture.merge(
        crosswalk,
        on="district",
        how="left",
        validate="many_to_one",
    )

    if len(mapped) != len(agriculture):

        raise RuntimeError(
            "Crosswalk changed source record count"
        )

    detail = mapped.groupby([
        "month_start",
        "region",
        "origin",
        "district",
        "commodity",
        "mode",
        "port_geography_id",
        "port",
        "state",
        "border_country",
        "port_code",
        "mapping_status",
    ], dropna=False, as_index=False).agg(
        source_records=("short_tons", "size"),
        valid_records=("short_tons", "count"),
        agricultural_tons=(
            "short_tons",
            lambda values: values.sum(min_count=1),
        ),
        reporting_days=("date", "nunique"),
    )

    if detail["source_records"].sum() != len(agriculture):

        raise RuntimeError(
            "Monthly record count reconciliation failed"
        )

    if not np.isclose(
        detail["agricultural_tons"].sum(),
        agriculture["short_tons"].sum(),
        rtol=1e-10,
        atol=0.01,
    ):

        raise RuntimeError(
            "Monthly agricultural weight reconciliation failed"
        )

    return detail


def build_monthly_gateways(
    detail,
    crossings,
    statuses,
    start,
    end,
    scenario,
):

    selected = detail.loc[
        detail["mapping_status"].isin(statuses)
    ].copy()

    keys = [
        "port_geography_id",
        "port",
        "state",
        "border_country",
        "port_code",
    ]

    gateway = selected.groupby(
        keys + ["month_start"],
        as_index=False,
    ).agg(
        agricultural_tons=(
            "agricultural_tons",
            lambda values: values.sum(min_count=1),
        ),
        source_records=("source_records", "sum"),
        valid_records=("valid_records", "sum"),
    )

    if gateway["source_records"].sum() != (
        selected["source_records"].sum()
    ):

        raise RuntimeError(
            "Gateway records failed reconciliation"
        )

    if not np.isclose(
        gateway["agricultural_tons"].sum(),
        selected["agricultural_tons"].sum(),
        rtol=1e-10,
        atol=0.01,
    ):

        raise RuntimeError(
            "Gateway weight reconciliation failed"
        )

    months = pd.DataFrame({
        "month_start": pd.date_range(
            f"{start}-01-01",
            f"{end}-12-01",
            freq="MS",
        )
    })

    entities = gateway[keys].drop_duplicates()

    calendar = entities.merge(
        months,
        how="cross",
    )

    calendar = calendar.merge(
        gateway,
        on=keys + ["month_start"],
        how="left",
        validate="one_to_one",
    )

    calendar = calendar.merge(
        crossings[[
            "port_geography_id",
            "month_start",
            "crossing_count",
        ]],
        on=[
            "port_geography_id",
            "month_start",
        ],
        how="left",
        validate="one_to_one",
    )

    calendar["scenario"] = scenario

    calendar["agriculture_reported"] = (
        calendar["source_records"].notna()
    )

    calendar["crossings_reported"] = (
        calendar["crossing_count"].notna()
    )

    calendar["days"] = (
        calendar["month_start"].dt.days_in_month
    )

    calendar["year"] = (
        calendar["month_start"].dt.year
    )

    calendar["month"] = (
        calendar["month_start"].dt.month
    )

    calendar["daily_agricultural_tons"] = (
        calendar["agricultural_tons"]
        / calendar["days"]
    )

    calendar["daily_crossings"] = (
        calendar["crossing_count"]
        / calendar["days"]
    )

    # Missing monthly agricultural observations remain null.

    return calendar


def spearman(first, second):

    if first.nunique() < 2 or second.nunique() < 2:
        return np.nan

    return float(
        first.corr(
            second,
            method="spearman",
        )
    )


def assess_gateways(monthly, expected_months):

    summaries = []
    profiles = []
    annual_results = []

    keys = [
        "scenario",
        "port_geography_id",
        "port",
        "state",
        "border_country",
        "port_code",
    ]

    for key, group in monthly.groupby(
        keys,
        dropna=False,
    ):

        identity = dict(zip(keys, key))

        group = group.sort_values(
            "month_start"
        ).copy()

        summary = {
            **identity,
            "expected_months": expected_months,
            "agricultural_months": int(
                group["agricultural_tons"].notna().sum()
            ),
            "crossing_months": int(
                group["crossing_count"].notna().sum()
            ),
            "agricultural_tons": (
                group["agricultural_tons"].sum(min_count=1)
            ),
            "truck_crossings": (
                group["crossing_count"].sum(min_count=1)
            ),
            "monthly_spearman": np.nan,
            "seasonal_spearman": np.nan,
            "agricultural_peak_month": None,
            "truck_peak_month": None,
            "peak_separation_months": None,
            "positive_association_years": 0,
            "valid_association_years": 0,
            "assessment_status": "qualified",
        }

        if (
            len(group) != expected_months
            or group["agricultural_tons"].isna().any()
            or group["crossing_count"].isna().any()
        ):

            summary["assessment_status"] = (
                "insufficient_monthly_coverage"
            )

            summaries.append(summary)
            continue

        if (
            group["agricultural_tons"].lt(0).any()
            or group["crossing_count"].lt(0).any()
        ):

            summary["assessment_status"] = (
                "negative_monthly_measurement"
            )

            summaries.append(summary)
            continue

        annual_days = group.groupby(
            "year"
        )["days"].transform("sum")

        annual_tons = group.groupby(
            "year"
        )["agricultural_tons"].transform("sum")

        annual_crossings = group.groupby(
            "year"
        )["crossing_count"].transform("sum")

        if (
            annual_tons.le(0).any()
            or annual_crossings.le(0).any()
        ):

            summary["assessment_status"] = (
                "nonpositive_annual_measurement"
            )

            summaries.append(summary)
            continue

        group["agricultural_index"] = (
            group["daily_agricultural_tons"]
            / (annual_tons / annual_days)
            * 100
        )

        group["crossing_index"] = (
            group["daily_crossings"]
            / (annual_crossings / annual_days)
            * 100
        )

        profile = group.groupby(
            "month",
            as_index=False,
        ).agg(
            agricultural_index=(
                "agricultural_index",
                "median",
            ),
            crossing_index=(
                "crossing_index",
                "median",
            ),
            historical_years=("year", "nunique"),
        )

        summary["monthly_spearman"] = spearman(
            group["daily_agricultural_tons"],
            group["daily_crossings"],
        )

        summary["seasonal_spearman"] = spearman(
            profile["agricultural_index"],
            profile["crossing_index"],
        )

        ag_peak = int(
            profile.loc[
                profile["agricultural_index"].idxmax(),
                "month",
            ]
        )

        truck_peak = int(
            profile.loc[
                profile["crossing_index"].idxmax(),
                "month",
            ]
        )

        difference = abs(ag_peak - truck_peak)

        summary["agricultural_peak_month"] = ag_peak
        summary["truck_peak_month"] = truck_peak

        summary["peak_separation_months"] = min(
            difference,
            12 - difference,
        )

        for row in profile.to_dict("records"):

            profiles.append({
                **identity,
                **row,
            })

        for year, annual in group.groupby("year"):

            correlation = spearman(
                annual["daily_agricultural_tons"],
                annual["daily_crossings"],
            )

            annual_results.append({
                **identity,
                "year": int(year),
                "observed_months": len(annual),
                "spearman": correlation,
            })

            if pd.notna(correlation):

                summary["valid_association_years"] += 1

                if correlation > 0:

                    summary[
                        "positive_association_years"
                    ] += 1

        summaries.append(summary)

    return (
        pd.DataFrame(summaries),
        pd.DataFrame(profiles),
        pd.DataFrame(annual_results),
    )


def main():

    args = parse_arguments()

    catalog_id = args.catalog_id

    start = args.recent_start_year
    end = args.baseline_end_year

    if end - start + 1 < 3:

        raise ValueError(
            "At least three baseline years required"
        )

    expected_months = (
        end - start + 1
    ) * 12

    baseline = f"recent-{start}-{end}"

    base = (
        ROOT
        / "results"
        / "assessments"
        / catalog_id
    )

    catalog_path = (
        ROOT
        / "processed"
        / "catalog"
        / catalog_id
        / "source_catalog.json"
    )

    geography_path = (
        ROOT
        / "processed"
        / "reference"
        / catalog_id
        / "dim_geography.parquet"
    )

    crossings_path = (
        base
        / "cross_border"
        / f"{baseline}-v1.0.0"
        / "monthly_port_crossings.parquet"
    )

    output = (
        base
        / "cross_border_agriculture"
        / f"{baseline}-v{METHODOLOGY_VERSION}"
    )

    catalog = json.loads(
        catalog_path.read_text(encoding="utf-8")
    )

    source_paths = list(
        get_source_files(
            catalog,
            "usda_volumes",
        )
    )

    print("===== CROSS-BORDER AGRICULTURAL INTELLIGENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {catalog_id}")
    print(f"Baseline: {start}-{end}")

    agriculture = load_agriculture(
        source_paths,
        start,
        end,
    )

    geography = read_product(geography_path)

    crossings = read_product(crossings_path)

    crossings["month_start"] = pd.to_datetime(
        crossings["month_start"]
    )

    crossings = crossings.loc[
        crossings["year"].between(start, end)
        & crossings["crossing_measure"].eq("Trucks")
        & crossings["direction"].eq("inbound")
    ].copy()

    if crossings.duplicated([
        "port_geography_id",
        "month_start",
    ]).any():

        raise RuntimeError(
            "Repeated truck crossing observation"
        )

    total_tons = agriculture["short_tons"].sum()

    print(f"Agricultural records: {len(agriculture):,}")
    print(f"Reported short tons: {total_tons:,.2f}")

    print("\n===== BUILD GEOGRAPHIC CROSSWALK =====")

    crosswalk = build_crosswalk(
        agriculture,
        geography,
    )

    detail = build_monthly_detail(
        agriculture,
        crosswalk,
    )

    print(
        detail.groupby("mapping_status").agg(
            source_records=("source_records", "sum"),
            short_tons=("agricultural_tons", "sum"),
        ).round(2).to_string()
    )

    monthly_frames = []
    summary_frames = []
    profile_frames = []
    annual_frames = []
    scenario_records = []

    for scenario, statuses in SCENARIOS.items():

        print(f"\n===== {scenario.upper()} =====")

        monthly = build_monthly_gateways(
            detail,
            crossings,
            statuses,
            start,
            end,
            scenario,
        )

        summary, profiles, annual = assess_gateways(
            monthly,
            expected_months,
        )

        qualified = summary.loc[
            summary["assessment_status"] == "qualified"
        ].copy()

        qualified_tons = qualified[
            "agricultural_tons"
        ].sum()

        scenario_records.append({
            "scenario": scenario,
            "candidate_gateways": len(summary),
            "qualified_gateways": len(qualified),
            "qualified_short_tons": qualified_tons,
            "total_source_short_tons": total_tons,
            "weight_coverage_pct": (
                qualified_tons / total_tons * 100
            ),
        })

        print(
            f"Qualified gateways: {len(qualified):,}"
        )

        print(
            f"Qualified agricultural tons: "
            f"{qualified_tons:,.2f}"
        )

        print(
            f"Weight coverage: "
            f"{qualified_tons / total_tons * 100:.2f}%"
        )

        print(
            qualified[[
                "port",
                "state",
                "agricultural_tons",
                "monthly_spearman",
                "seasonal_spearman",
                "agricultural_peak_month",
                "truck_peak_month",
                "positive_association_years",
            ]]
            .sort_values(
                "agricultural_tons",
                ascending=False,
            )
            .round(3)
            .to_string(index=False)
        )

        monthly_frames.append(monthly)
        summary_frames.append(summary)
        profile_frames.append(profiles)
        annual_frames.append(annual)

    scenarios = pd.DataFrame(
        scenario_records
    )

    print("\n===== GEOGRAPHIC SENSITIVITY COMPARISON =====")

    print(scenarios.round(3).to_string(index=False))

    products = {
        "agricultural_gateway_crosswalk": crosswalk,
        "monthly_district_commodity_volume": detail,
        "monthly_gateway_activity": pd.concat(
            monthly_frames,
            ignore_index=True,
        ),
        "gateway_seasonal_association": pd.concat(
            summary_frames,
            ignore_index=True,
        ),
        "gateway_seasonal_profiles": pd.concat(
            profile_frames,
            ignore_index=True,
        ),
        "annual_gateway_association": pd.concat(
            annual_frames,
            ignore_index=True,
        ),
        "gateway_scenario_coverage": scenarios,
    }

    input_paths = [
        catalog_path,
        geography_path,
        crossings_path,
        *source_paths,
    ]

    manifest = {
        "catalog_id": catalog_id,
        "methodology_version": METHODOLOGY_VERSION,
        "baseline_start_year": start,
        "baseline_end_year": end,
        "primary_scenario": "supported",
        "expected_months": expected_months,
        "source_records": len(agriculture),
        "source_short_tons": float(total_tons),
        "scenarios": {
            name: sorted(statuses)
            for name, statuses in SCENARIOS.items()
        },
        "inputs": [
            {
                "path": str(path.resolve().relative_to(ROOT)),
                "sha256": checksum(path),
            }
            for path in input_paths
        ],
        "limitations": [
            "Agricultural weight and truck counts are "
            "independent measurements",
            "Commodity origin is not equivalent to border country",
            "Supported port aggregation is not bridge-level matching",
            "Expanded provisional mappings require further verification",
            "Calexico district remains unresolved",
            "Missing reporting periods are not zero freight",
            "Complete monthly observations do not establish "
            "complete daily reporting",
            "Scenario observations must not be summed across scenarios",
            "Spearman correlations are descriptive, not causal",
        ],
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    write_products(
        products,
        output,
        manifest,
    )

    print(f"\nOutput: {output}")

    print(
        "\n===== CROSS-BORDER AGRICULTURAL ASSESSMENT COMPLETE ====="
    )


if __name__ == "__main__":
    main()
