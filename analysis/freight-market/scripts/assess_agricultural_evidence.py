import argparse
import hashlib
import json
import tempfile
from pathlib import Path

import numpy as np
import pandas as pd
import pyarrow.parquet as pq


ROOT = Path(__file__).resolve().parents[1]

METHODOLOGY_VERSION = "1.0.1"

HIGH_VOLUME_INDEX = 110
COMPARISON_INDEX = 100

MIN_PEAK_WEEKS = 2
MIN_COMPARISON_WEEKS = 4
MIN_COMPARISON_MONTHS = 2
MIN_BASELINE_YEARS = 3

ORIGIN_KEYS = [
    "analytical_region",
    "year",
    "origin_geography_id",
    "commodity_id",
    "transportation_mode",
]

CORRIDOR_KEYS = ORIGIN_KEYS + [
    "destination_geography_id",
    "distance_miles",
]

COMPATIBLE_REGIONS = {
    "CALIFORNIA",
    "FLORIDA",
    "GREAT LAKES",
    "MEXICO-ARIZONA",
    "MEXICO-TEXAS",
    "MID-ATLANTIC",
    "NEW YORK",
    "PNW",
    "SOUTHEAST",
    "TEXAS",
}

PARTIAL_OVERLAP = {
    "MINNESOTA-NORTH DAKOTA (RED RIVER VALLEY)",
    "SOUTHWEST INDIANA AND SOUTHEAST ILLINOIS",
    "FLORIDA WEST AND SOUTH CAROLINA DISTRICT",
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


def read_product(path):

    if not path.is_file():
        raise FileNotFoundError(path)

    return pq.read_table(path).to_pandas()


def classify_origin(row):

    name = row["name"]
    region = row["source_region"]

    if name == "SAN LUIS VALLEY COLORADO":

        return (
            "COLORADO",
            "regional_subset",
            "Explicit geographic reassignment",
        )

    if any(
        token in name
        for token in [
            "CENTRAL AND WESTERN AZ",
            "CENTRAL AND WESTERN ARIZONA",
            "CALEXICO",
        ]
    ):

        return (
            None,
            "combined_geography",
            "Multiple agricultural volume regions",
        )

    if name in PARTIAL_OVERLAP:

        return (
            None,
            "partial_overlap",
            "Geographic extent crosses region boundary",
        )

    if region in COMPATIBLE_REGIONS:

        return (
            region,
            "regional_subset",
            "Compatible reported parent region",
        )

    return (
        None,
        "unresolved_geography",
        "No approved analytical relationship",
    )


def build_crosswalk(geography):

    names = geography.set_index(
        "geography_id"
    )["name"]

    origins = geography.loc[
        (geography["geography_system"] == "USDA_RATE")
        & (
            geography["geography_type"]
            == "agricultural_origin"
        )
    ].copy()

    origins["source_region"] = (
        origins["parent_geography_id"].map(names)
    )

    mapping = pd.DataFrame(
        origins.apply(
            classify_origin,
            axis=1,
        ).tolist(),
        columns=[
            "analytical_region",
            "mapping_status",
            "mapping_reason",
        ],
        index=origins.index,
    )

    crosswalk = pd.concat(
        [origins, mapping],
        axis=1,
    )

    crosswalk = crosswalk[[
        "geography_id",
        "name",
        "source_region",
        "analytical_region",
        "mapping_status",
        "mapping_reason",
    ]].rename(
        columns={
            "geography_id": "origin_geography_id",
            "name": "origin",
        }
    )

    if crosswalk["origin_geography_id"].duplicated().any():
        raise RuntimeError("Repeated crosswalk identifiers")

    return crosswalk


def build_calendar(profiles, geography, start, end):

    calendar = profiles.loc[
        (profiles["baseline"] == "recent")
        & (profiles["scope"] == "region"),
        [
            "region_id",
            "region",
            "month",
            "median_index",
            "historical_years",
            "year_coverage_pct",
            "baseline_start_year",
            "baseline_end_year",
        ],
    ].copy()

    calendar = calendar.rename(
        columns={"region": "analytical_region"}
    )

    regions = geography.loc[
        (geography["geography_system"] == "USDA_VOLUME")
        & (
            geography["geography_type"]
            == "agricultural_region"
        ),
        ["geography_id", "name"],
    ].rename(
        columns={
            "geography_id": "region_id",
            "name": "analytical_region",
        }
    )

    months = pd.DataFrame({
        "month": range(1, 13)
    })

    complete_calendar = regions.merge(
        months,
        how="cross",
    )

    calendar = complete_calendar.merge(
        calendar,
        on=[
            "region_id",
            "analytical_region",
            "month",
        ],
        how="outer",
        validate="one_to_one",
        indicator=True,
    )

    if calendar["_merge"].eq("right_only").any():
        raise RuntimeError(
            "Seasonal profile has unknown geography"
        )

    calendar["profile_available"] = (
        calendar["_merge"].eq("both")
    )

    missing = calendar["_merge"].eq("left_only")

    calendar.loc[missing, "historical_years"] = 0
    calendar.loc[missing, "year_coverage_pct"] = 0.0
    calendar.loc[missing, "baseline_start_year"] = start
    calendar.loc[missing, "baseline_end_year"] = end

    calendar = calendar.drop(columns="_merge")

    for column in [
        "historical_years",
        "baseline_start_year",
        "baseline_end_year",
    ]:

        calendar[column] = (
            calendar[column].astype("int32")
        )

    if len(calendar) != len(regions) * 12:
        raise RuntimeError(
            "Incomplete geographic calendar"
        )

    calendar["seasonal_class"] = np.select(
        [
            calendar["historical_years"].lt(
                MIN_BASELINE_YEARS
            ),
            calendar["median_index"].ge(
                HIGH_VOLUME_INDEX
            ),
            calendar["median_index"].le(
                COMPARISON_INDEX
            ),
        ],
        [
            "insufficient_baseline",
            "high_volume",
            "comparison",
        ],
        default="transition",
    )

    calendar.loc[
        calendar["median_index"].isna(),
        "seasonal_class",
    ] = "insufficient_baseline"

    if calendar.duplicated([
        "analytical_region",
        "month",
    ]).any():

        raise RuntimeError(
            "Repeated seasonal calendar keys"
        )

    return calendar


def attach_seasonality(frame, crosswalk, calendar):

    expected = len(frame)

    frame = frame.merge(
        crosswalk[[
            "origin_geography_id",
            "analytical_region",
            "mapping_status",
        ]],
        on="origin_geography_id",
        how="left",
        validate="many_to_one",
    )

    if frame["mapping_status"].isna().any():
        raise RuntimeError("Unknown rate origin")

    frame = frame.merge(
        calendar[[
            "analytical_region",
            "month",
            "median_index",
            "seasonal_class",
        ]],
        on=["analytical_region", "month"],
        how="left",
        validate="many_to_one",
    )

    frame["seasonal_class"] = (
        frame["seasonal_class"]
        .fillna("unclassified")
    )

    if len(frame) != expected:
        raise RuntimeError("Seasonal join changed record count")

    return frame


def eligible_season(frame):

    return frame["seasonal_class"].isin([
        "high_volume",
        "comparison",
    ])


def prepare_rates(frame):

    rates = frame.loc[
        eligible_season(frame)
        & frame["rate_per_mile_usd"].notna()
        & np.isfinite(frame["rate_per_mile_usd"])
        & frame["rate_per_mile_usd"].gt(0)
        & frame["distance_miles"].notna()
        & np.isfinite(frame["distance_miles"])
        & frame["distance_miles"].gt(0)
    ].copy()

    rates["week"] = pd.to_datetime(
        rates["week_ending_date"],
        errors="raise",
    ).dt.normalize()

    weekly = rates.groupby(
        CORRIDOR_KEYS + [
            "week",
            "month",
            "seasonal_class",
        ],
        dropna=False,
        as_index=False,
    ).agg(
        rpm=("rate_per_mile_usd", "median"),
        source_records=("rate_per_mile_usd", "size"),
    )

    if weekly.duplicated(
        CORRIDOR_KEYS + ["week"]
    ).any():

        raise RuntimeError(
            "Repeated corridor-week observations"
        )

    if weekly["source_records"].sum() != len(rates):
        raise RuntimeError(
            "Rate observations failed reconciliation"
        )

    return weekly


def prepare_availability(frame):

    valid = frame.loc[
        eligible_season(frame)
        & (frame["rating_status"] == "consistent")
        & frame["consensus_rating"].isin([
            1, 2, 3, 4, 5,
        ])
    ].copy()

    date_field = (
        "week_ending_date"
        if "week_ending_date" in valid.columns
        else "date"
    )

    valid["week"] = pd.to_datetime(
        valid[date_field],
        errors="raise",
    ).dt.normalize()

    valid["tight_capacity"] = (
        valid["consensus_rating"] >= 4
    )

    if valid.duplicated(
        ORIGIN_KEYS + ["week"]
    ).any():

        raise RuntimeError(
            "Repeated origin availability observations"
        )

    return valid


def split_seasons(group):

    peak = group.loc[
        group["seasonal_class"] == "high_volume"
    ]

    comparison = group.loc[
        group["seasonal_class"] == "comparison"
    ]

    qualified = (
        peak["week"].nunique() >= MIN_PEAK_WEEKS
        and comparison["week"].nunique()
        >= MIN_COMPARISON_WEEKS
        and comparison["month"].nunique()
        >= MIN_COMPARISON_MONTHS
    )

    return peak, comparison, qualified


def assess_rates(weekly):

    columns = CORRIDOR_KEYS + [
        "peak_weeks",
        "comparison_weeks",
        "peak_rpm",
        "comparison_rpm",
        "rpm_difference",
        "change_pct",
        "positive_premium",
    ]

    records = []
    insufficient = 0

    for key, group in weekly.groupby(
        CORRIDOR_KEYS,
        dropna=False,
    ):

        peak, comparison, qualified = (
            split_seasons(group)
        )

        if not qualified:
            insufficient += 1
            continue

        peak_rpm = float(peak["rpm"].median())

        comparison_rpm = float(
            comparison["rpm"].median()
        )

        change_pct = (
            peak_rpm / comparison_rpm - 1
        ) * 100

        records.append({
            **dict(zip(CORRIDOR_KEYS, key)),
            "peak_weeks": peak["week"].nunique(),
            "comparison_weeks": (
                comparison["week"].nunique()
            ),
            "peak_rpm": peak_rpm,
            "comparison_rpm": comparison_rpm,
            "rpm_difference": (
                peak_rpm - comparison_rpm
            ),
            "change_pct": change_pct,
            "positive_premium": change_pct > 0,
        })

    return (
        pd.DataFrame(records, columns=columns),
        insufficient,
    )


def assess_availability(weekly):

    columns = ORIGIN_KEYS + [
        "peak_weeks",
        "comparison_weeks",
        "peak_median_rating",
        "comparison_median_rating",
        "peak_tight_pct",
        "comparison_tight_pct",
        "tight_capacity_change_pp",
        "tighter_in_peak",
        "looser_in_peak",
    ]

    records = []
    insufficient = 0

    for key, group in weekly.groupby(
        ORIGIN_KEYS,
        dropna=False,
    ):

        peak, comparison, qualified = (
            split_seasons(group)
        )

        if not qualified:
            insufficient += 1
            continue

        peak_tight_pct = (
            peak["tight_capacity"].mean() * 100
        )

        comparison_tight_pct = (
            comparison["tight_capacity"].mean() * 100
        )

        change_pp = (
            peak_tight_pct - comparison_tight_pct
        )

        records.append({
            **dict(zip(ORIGIN_KEYS, key)),
            "peak_weeks": peak["week"].nunique(),
            "comparison_weeks": (
                comparison["week"].nunique()
            ),
            "peak_median_rating": (
                peak["consensus_rating"].median()
            ),
            "comparison_median_rating": (
                comparison["consensus_rating"].median()
            ),
            "peak_tight_pct": peak_tight_pct,
            "comparison_tight_pct": comparison_tight_pct,
            "tight_capacity_change_pp": change_pp,
            "tighter_in_peak": change_pp > 0,
            "looser_in_peak": change_pp < 0,
        })

    return (
        pd.DataFrame(records, columns=columns),
        insufficient,
    )


def build_matched_evidence(rates, availability):

    join_keys = ORIGIN_KEYS + ["week"]

    # Restrict pricing observations to weeks with
    # consistent availability evidence.

    overlapping = rates.merge(
        availability[
            join_keys + [
                "consensus_rating",
                "tight_capacity",
                "seasonal_class",
            ]
        ],
        on=join_keys,
        how="inner",
        suffixes=("", "_availability"),
        validate="many_to_one",
    )

    if not overlapping["seasonal_class"].eq(
        overlapping["seasonal_class_availability"]
    ).all():

        raise RuntimeError(
            "Overlapping seasonal classification mismatch"
        )

    matched_rates, insufficient = assess_rates(
        overlapping
    )

    if matched_rates.empty:
        raise RuntimeError(
            "No qualified overlapping rate comparisons"
        )

    # Retain only weeks belonging to qualified corridors.

    qualified_weeks = overlapping.merge(
        matched_rates[CORRIDOR_KEYS],
        on=CORRIDOR_KEYS,
        how="inner",
        validate="many_to_one",
    )

    # Availability is measured once per origin,
    # commodity, transportation mode and week.
    # Do not count it again for every destination.

    unique_availability = (
        qualified_weeks[
            join_keys + [
                "month",
                "seasonal_class",
                "consensus_rating",
                "tight_capacity",
            ]
        ]
        .drop_duplicates()
    )

    if unique_availability.duplicated(
        join_keys
    ).any():

        raise RuntimeError(
            "Overlapping availability values disagree"
        )

    matched_availability, _ = assess_availability(
        unique_availability
    )

    rate_summary = matched_rates.groupby(
        ORIGIN_KEYS,
        dropna=False,
        as_index=False,
    ).agg(
        qualified_corridors=("change_pct", "size"),
        median_rate_premium_pct=("change_pct", "median"),
        positive_corridors=("positive_premium", "sum"),
    )

    evidence = rate_summary.merge(
        matched_availability,
        on=ORIGIN_KEYS,
        how="left",
        validate="one_to_one",
        indicator=True,
    )

    if not evidence["_merge"].eq("both").all():
        raise RuntimeError(
            "Matched availability reconciliation failed"
        )

    evidence = evidence.drop(columns="_merge")

    evidence["evidence_status"] = np.select(
        [
            evidence["median_rate_premium_pct"].gt(0)
            & evidence["tight_capacity_change_pp"].gt(0),

            evidence["median_rate_premium_pct"].gt(0)
            & evidence["tight_capacity_change_pp"].lt(0),

            evidence["median_rate_premium_pct"].gt(0),

            evidence["tight_capacity_change_pp"].gt(0),
        ],
        [
            "pricing_and_capacity_pressure",
            "pricing_pressure_opposite_capacity_signal",
            "pricing_pressure_only",
            "capacity_pressure_only",
        ],
        default="no_positive_pressure_detected",
    )

    print(
        f"Overlapping corridor-week observations: "
        f"{len(overlapping):,}"
    )

    print(
        f"Qualified overlapping corridors: "
        f"{len(matched_rates):,}"
    )

    print(
        f"Insufficient overlapping corridors: "
        f"{insufficient:,}"
    )

    print(
        f"Matched origin evidence groups: "
        f"{len(evidence):,}"
    )

    return evidence


def build_regional_summary(
    calendar,
    rate_matches,
    availability_matches,
    evidence,
):

    regions = calendar[[
        "region_id",
        "analytical_region",
    ]].drop_duplicates()

    pricing = rate_matches.groupby(
        "analytical_region",
        as_index=False,
    ).agg(
        rate_groups=("change_pct", "size"),
        rate_years=("year", "nunique"),
        median_rate_premium_pct=("change_pct", "median"),
        positive_rate_groups=("positive_premium", "sum"),
    )

    capacity = availability_matches.groupby(
        "analytical_region",
        as_index=False,
    ).agg(
        availability_groups=("year", "size"),
        availability_years=("year", "nunique"),
        median_capacity_change_pp=(
            "tight_capacity_change_pp",
            "median",
        ),
        tighter_availability_groups=(
            "tighter_in_peak",
            "sum",
        ),
    )

    joint = evidence.assign(
        corroborating=evidence["evidence_status"].eq(
            "pricing_and_capacity_pressure"
        )
    ).groupby(
        "analytical_region",
        as_index=False,
    ).agg(
        matched_groups=("year", "size"),
        matched_years=("year", "nunique"),
        matched_rate_premium_pct=(
            "median_rate_premium_pct",
            "median",
        ),
        matched_capacity_change_pp=(
            "tight_capacity_change_pp",
            "median",
        ),
        corroborating_groups=("corroborating", "sum"),
    )

    regional = regions.merge(
        pricing,
        on="analytical_region",
        how="left",
        validate="one_to_one",
    ).merge(
        capacity,
        on="analytical_region",
        how="left",
        validate="one_to_one",
    ).merge(
        joint,
        on="analytical_region",
        how="left",
        validate="one_to_one",
    )

    count_columns = [
        "rate_groups",
        "rate_years",
        "positive_rate_groups",
        "availability_groups",
        "availability_years",
        "tighter_availability_groups",
        "matched_groups",
        "matched_years",
        "corroborating_groups",
    ]

    for column in count_columns:

        regional[column] = (
            regional[column]
            .fillna(0)
            .astype("int64")
        )

    # Missing measurements remain null.
    # Only observation counts are filled with zero.

    return regional.sort_values(
        "analytical_region"
    ).reset_index(drop=True)


def checksum(path):

    with path.open("rb") as file:

        return hashlib.file_digest(
            file,
            "sha256",
        ).hexdigest()


def write_products(products, output, manifest):

    output.parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    if output.exists():

        raise FileExistsError(
            f"Assessment already exists: {output}"
        )

    with tempfile.TemporaryDirectory(
        dir=output.parent,
        prefix=".assessment-",
    ) as temporary:

        staging = Path(temporary) / "publication"
        staging.mkdir()

        inventory = []

        for name, frame in products.items():

            path = staging / f"{name}.parquet"

            frame.to_parquet(
                path,
                engine="pyarrow",
                compression="zstd",
                index=False,
            )

            persisted = pq.ParquetFile(path)

            if persisted.metadata.num_rows != len(frame):

                raise RuntimeError(
                    f"Persistence validation failed: {name}"
                )

            inventory.append({
                "name": name,
                "file": path.name,
                "records": len(frame),
                "bytes": path.stat().st_size,
                "sha256": checksum(path),
            })

            print(f"{name:40s} {len(frame):>10,}")

        manifest["products"] = inventory

        (staging / "manifest.json").write_text(
            json.dumps(
                manifest,
                indent=2,
                sort_keys=True,
            ) + "\n",
            encoding="utf-8",
        )

        staging.rename(output)


def main():

    args = parse_arguments()

    start = args.recent_start_year
    end = args.baseline_end_year

    if end - start + 1 < MIN_BASELINE_YEARS:

        raise ValueError(
            "Insufficient requested baseline years"
        )

    catalog = args.catalog_id

    base = (
        ROOT
        / "results"
        / "assessments"
        / catalog
    )

    reference = (
        ROOT
        / "processed"
        / "reference"
        / catalog
    )

    validation = (
        ROOT
        / "results"
        / "validation"
        / catalog
        / "analytical_validation.json"
    )

    if not validation.is_file():

        raise RuntimeError(
            "Analytical validation report is required"
        )

    baseline = f"recent-{start}-{end}"

    output = (
        base
        / "agricultural_evidence"
        / f"{baseline}-v{METHODOLOGY_VERSION}"
    )

    paths = {
        "geography": (
            reference / "dim_geography.parquet"
        ),
        "seasonal_profiles": (
            base
            / "agricultural_volume"
            / f"{baseline}-v1.0.0"
            / "seasonal_profiles.parquet"
        ),
        "rates": (
            base
            / "agricultural_rates"
            / "v1.0.0"
            / "weekly_rate_observations.parquet"
        ),
        "availability": (
            base
            / "agricultural_rates"
            / "v1.0.0"
            / "weekly_origin_availability.parquet"
        ),
    }

    print("===== AGRICULTURAL CROSS-SOURCE EVIDENCE =====")
    print(f"Methodology: {METHODOLOGY_VERSION}")
    print(f"Catalog: {catalog}")
    print(f"Baseline: {start}-{end}")

    geography = read_product(paths["geography"])

    profiles = read_product(paths["seasonal_profiles"])

    rates = read_product(paths["rates"])

    availability = read_product(paths["availability"])

    rates = rates.loc[
        rates["year"].between(start, end)
    ].copy()

    availability = availability.loc[
        availability["year"].between(start, end)
    ].copy()

    print(f"Rate observations: {len(rates):,}")
    print(f"Availability observations: {len(availability):,}")

    crosswalk = build_crosswalk(geography)

    calendar = build_calendar(
        profiles,
        geography,
        start,
        end,
    )

    if (
        not calendar["baseline_start_year"].eq(start).all()
        or not calendar["baseline_end_year"].eq(end).all()
    ):

        raise RuntimeError(
            "Seasonal baseline metadata mismatch"
        )

    rates = attach_seasonality(
        rates,
        crosswalk,
        calendar,
    )

    availability = attach_seasonality(
        availability,
        crosswalk,
        calendar,
    )

    print("\n===== GEOGRAPHIC CROSSWALK COVERAGE =====")

    print(
        rates["mapping_status"]
        .value_counts()
        .to_string()
    )

    weekly_rates = prepare_rates(rates)

    weekly_availability = prepare_availability(
        availability
    )

    print("\n===== INDEPENDENT SEASONAL EVIDENCE =====")

    rate_matches, rate_insufficient = assess_rates(
        weekly_rates
    )

    availability_matches, availability_insufficient = (
        assess_availability(weekly_availability)
    )

    print(f"Qualified rate groups: {len(rate_matches):,}")
    print(f"Insufficient rate groups: {rate_insufficient:,}")

    print(
        f"Qualified availability groups: "
        f"{len(availability_matches):,}"
    )

    print(
        f"Insufficient availability groups: "
        f"{availability_insufficient:,}"
    )

    print("\n===== DIRECTLY MATCHED EVIDENCE =====")

    evidence = build_matched_evidence(
        weekly_rates,
        weekly_availability,
    )

    print(
        evidence["evidence_status"]
        .value_counts()
        .to_string()
    )

    regional = build_regional_summary(
        calendar,
        rate_matches,
        availability_matches,
        evidence,
    )

    print("\n===== REGIONAL EVIDENCE SUMMARY =====")

    print(
        regional.drop(columns="region_id")
        .round(2)
        .to_string(index=False)
    )

    if regional["rate_groups"].sum() != len(rate_matches):

        raise RuntimeError(
            "Regional rate reconciliation failed"
        )

    if (
        regional["availability_groups"].sum()
        != len(availability_matches)
    ):

        raise RuntimeError(
            "Regional availability reconciliation failed"
        )

    if regional["matched_groups"].sum() != len(evidence):

        raise RuntimeError(
            "Regional evidence reconciliation failed"
        )

    print("\n===== RECONCILIATION COMPLETE =====")

    products = {
        "agricultural_geography_crosswalk": crosswalk,
        "regional_seasonal_calendar": calendar,
        "matched_corridor_rates": rate_matches,
        "matched_origin_availability": availability_matches,
        "matched_agricultural_evidence": evidence,
        "regional_agricultural_evidence": regional,
    }

    manifest = {
        "catalog_id": catalog,
        "methodology_version": METHODOLOGY_VERSION,
        "baseline_start_year": start,
        "baseline_end_year": end,
        "parameters": {
            "high_volume_index": HIGH_VOLUME_INDEX,
            "comparison_index": COMPARISON_INDEX,
            "minimum_peak_weeks": MIN_PEAK_WEEKS,
            "minimum_comparison_weeks": MIN_COMPARISON_WEEKS,
            "minimum_comparison_months": MIN_COMPARISON_MONTHS,
            "minimum_baseline_years": MIN_BASELINE_YEARS,
        },
        "inputs": {
            name: {
                "path": str(path.relative_to(ROOT)),
                "sha256": checksum(path),
            }
            for name, path in paths.items()
        },
        "coverage": {
            "rate_observations": len(rates),
            "availability_observations": len(availability),
            "eligible_rate_weeks": len(weekly_rates),
            "eligible_availability_weeks": len(
                weekly_availability
            ),
            "qualified_rate_groups": len(rate_matches),
            "insufficient_rate_groups": rate_insufficient,
            "qualified_availability_groups": len(
                availability_matches
            ),
            "insufficient_availability_groups": (
                availability_insufficient
            ),
            "matched_evidence_groups": len(evidence),
        },
        "limitations": [
            "Geographic crosswalk is provisional",
            "Regional volume does not establish commodity demand",
            "Availability ratings are reported assessments",
            "Conflicting availability observations are excluded",
            "Seasonal thresholds are analytical parameters",
            "No causal or predictive inference is established",
            "Missing evidence is not zero market pressure",
            "Absent seasonal profiles represent insufficient "
            "qualified baseline evidence, not absent freight",
            "Existing analytical validation report presence "
            "does not independently revalidate upstream facts",
        ],
    }

    print("\n===== WRITE ANALYTICAL PRODUCTS =====")

    write_products(
        products,
        output,
        manifest,
    )

    print(f"\nOutput: {output}")

    print("\n===== AGRICULTURAL EVIDENCE ASSESSMENT COMPLETE =====")


if __name__ == "__main__":
    main()
