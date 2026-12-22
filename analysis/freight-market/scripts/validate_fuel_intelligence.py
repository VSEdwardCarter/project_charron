import argparse
import json
import re

from collections import defaultdict
from datetime import timedelta

import pyarrow.parquet as pq

from acquire_fuel_prices import (
    EXPECTED_SERIES,
    MONTHLY_SERIES,
)

from analytical_model import (
    MODEL_VERSION,
    validate_table,
)

from indicator_dimension import indicator_id

from normalize_fuel_prices import (
    CONTRACT_VERSION,
    DESTINATION,
    MONTHLY_DESTINATION,
    ROOT,
    build_source_release,
    load_snapshot,
)

from normalize_market_indicators import measurement_flags

from reference_dimensions import geography_id

from source_catalog import checksum, fingerprint


EXPECTED_TABLES = {
    "dim_source_release",
    "dim_geography",
    "dim_indicator",
    "fact_fuel_price",
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def read_release(
    normalization_id,
    *,
    frequency="weekly",
):

    require(
        frequency in {"weekly", "monthly"},
        "Unsupported validation frequency",
    )

    require(
        re.fullmatch(r"[0-9a-f]{64}", normalization_id),
        "Invalid normalization identifier",
    )

    output = (
        MONTHLY_DESTINATION
        if frequency == "monthly"
        else DESTINATION
    )

    directory = output / normalization_id

    manifest = json.loads(
        (directory / "manifest.json").read_text(
            encoding="utf-8"
        )
    )

    identity = manifest["identity"]

    require(
        fingerprint(identity) == normalization_id
        and manifest["normalization_id"] == normalization_id,
        "Normalization identity mismatch",
    )

    require(
        identity["contract_version"] == CONTRACT_VERSION,
        "Unsupported normalization contract version",
    )

    require(
        identity["analytical_model_version"] == MODEL_VERSION,
        "Unsupported analytical model version",
    )

    artifacts = manifest["artifacts"]

    require(
        len(artifacts) == len(EXPECTED_TABLES)
        and {
            artifact["table"]
            for artifact in artifacts
        } == EXPECTED_TABLES,
        "Unexpected normalized table inventory",
    )

    require(
        {path.name for path in directory.iterdir()}
        == {
            f"{name}.parquet"
            for name in EXPECTED_TABLES
        } | {"manifest.json"},
        "Unexpected normalized file inventory",
    )

    tables = {}

    print("\n===== NORMALIZED ARTIFACT VALIDATION =====")

    for artifact in artifacts:

        name = artifact["table"]

        require(
            artifact["file"] == f"{name}.parquet",
            "Unexpected normalized artifact name",
        )

        path = directory / artifact["file"]

        require(
            path.stat().st_size == artifact["bytes"],
            f"Artifact size mismatch: {name}",
        )

        require(
            checksum(path) == artifact["sha256"],
            f"Artifact checksum mismatch: {name}",
        )

        table = pq.read_table(path)

        validate_table(name, table)

        require(
            table.num_rows == artifact["records"],
            f"Artifact record count mismatch: {name}",
        )

        tables[name] = table.to_pylist()

        print(f"PASS: {name:25s} {table.num_rows:>10,}")

    return manifest, tables


def index_dimension(records, key):

    index = {
        record[key]: record
        for record in records
    }

    require(
        len(index) == len(records),
        f"Duplicate dimension identifier: {key}",
    )

    return index


def validate_relationships(tables):

    sources = index_dimension(
        tables["dim_source_release"],
        "source_release_id",
    )

    geographies = index_dimension(
        tables["dim_geography"],
        "geography_id",
    )

    indicators = index_dimension(
        tables["dim_indicator"],
        "indicator_id",
    )

    require(
        len(sources) == 1,
        "Expected exactly one source release",
    )

    keys = set()

    for row in tables["fact_fuel_price"]:

        require(
            row["source_release_id"] in sources,
            "Unresolved fact source release",
        )

        require(
            row["geography_id"] in geographies,
            "Unresolved fact geography",
        )

        require(
            row["indicator_id"] in indicators,
            "Unresolved fact indicator",
        )

        key = (
            row["observation_date"],
            row["frequency"],
            row["geography_id"],
            row["indicator_id"],
        )

        require(
            key not in keys,
            "Duplicate normalized fuel observation",
        )

        keys.add(key)

    for geography in geographies.values():

        parent = geography["parent_geography_id"]

        require(
            parent is None or parent in geographies,
            "Unresolved geographic parent",
        )

    print("\n===== REFERENTIAL INTEGRITY =====")
    print("PASS: All fact and dimension relationships")
    print("PASS: Unique normalized observations")

    return sources, indicators


def validate_lineage(
    manifest,
    tables,
    sources,
    indicators,
    *,
    frequency="weekly",
):

    identity = manifest["identity"]

    snapshot, source_manifest = load_snapshot(
        identity["source_snapshot_id"],
        frequency=frequency,
    )

    expected_series = (
        MONTHLY_SERIES
        if frequency == "monthly"
        else EXPECTED_SERIES
    )

    require(
        checksum(snapshot / "manifest.json")
        == identity["source_manifest_sha256"],
        "Source manifest checksum mismatch",
    )

    expected_source = build_source_release(
        snapshot,
        source_manifest,
    )

    source_id = expected_source["source_release_id"]

    require(
        source_id in sources
        and manifest["source_release_id"] == source_id,
        "Normalized source release mismatch",
    )

    pages = {}

    for artifact in source_manifest["identity"]["artifacts"]:

        path = snapshot / artifact["file"]

        relative = str(path.relative_to(ROOT))

        page = json.loads(
            path.read_text(encoding="utf-8")
        )

        pages[relative] = page["data"]

    positions = set()
    series_periods = defaultdict(set)

    missing_prices = 0

    from datetime import date

    requested_start = date.fromisoformat(
        source_manifest["identity"]["requested_start"]
    )

    requested_end = date.fromisoformat(
        source_manifest["identity"]["requested_end"]
    )

    facts = tables["fact_fuel_price"]

    for row in facts:

        filename = row["source_file"]

        require(
            filename in pages,
            "Unregistered source file reference",
        )

        require(
            row["source_partition"] == "data"
            and len(row["source_rows"]) == 1,
            "Invalid source row lineage",
        )

        index = row["source_rows"][0] - 1

        require(
            0 <= index < len(pages[filename]),
            "Invalid source row position",
        )

        position = (filename, index)

        require(
            position not in positions,
            "Duplicate source row reference",
        )

        positions.add(position)

        raw = pages[filename][index]

        if frequency == "monthly":

            require(
                isinstance(raw["period"], str)
                and len(raw["period"]) == 7,
                "Invalid monthly source period",
            )

            period = date.fromisoformat(
                raw["period"] + "-01"
            )

        else:

            period = date.fromisoformat(
                raw["period"]
            )

        require(
            requested_start <= period <= requested_end,
            "Observation outside requested source coverage",
        )

        require(
            raw["process"] == "PTE"
            and raw["units"] == "$/GAL",
            "Unexpected source measurement semantics",
        )

        series = raw["series"]
        area = raw["duoarea"]

        require(
            series in expected_series,
            "Unexpected fuel series",
        )

        require(
            expected_series[series]
            == (raw["product"], area),
            "Source series classification mismatch",
        )

        expected_geography = (
            geography_id("COUNTRY", "US")
            if area == "NUS"
            else geography_id("EIA_REGION", area)
        )

        expected_indicator = indicator_id(
            "EIA",
            series,
            frequency,
        )

        price = (
            None
            if raw["value"] in (None, "")
            else float(raw["value"])
        )

        require(
            row["observation_date"] == period
            and row["frequency"] == frequency,
            "Observation period mismatch",
        )

        require(
            row["geography_id"] == expected_geography,
            "Observation geography mismatch",
        )

        require(
            row["indicator_id"] == expected_indicator,
            "Observation indicator mismatch",
        )

        indicator = indicators[expected_indicator]

        require(
            indicator["source_series_id"] == series
            and indicator["frequency"] == frequency
            and indicator["unit"] == "usd_per_gallon",
            "Fuel indicator metadata mismatch",
        )

        require(
            row["price_usd_per_gallon"] == price,
            "Normalized fuel price mismatch",
        )

        require(
            row["quality_flags"] == measurement_flags(
                price,
                "FUEL_PRICE",
                zero_is_valid=False,
            ),
            "Fuel price quality flag mismatch",
        )

        require(
            row["source_release_id"] == source_id,
            "Observation source release mismatch",
        )

        if frequency == "monthly":

            require(
                period.day == 1,
                "Invalid monthly observation alignment",
            )

        else:

            require(
                period.weekday() == 0,
                "Non-Monday weekly fuel observation",
            )

        series_periods[series].add(period)

        if price is None:

            missing_prices += 1

    expected_records = sum(
        len(page)
        for page in pages.values()
    )

    require(
        len(positions)
        == expected_records
        == len(facts)
        == source_manifest["identity"]["observations"],
        "Source-to-fact observation count mismatch",
    )

    require(
        missing_prices == source_manifest["missing_prices"],
        "Missing price count mismatch",
    )

    require(
        len(series_periods) == len(indicators)
        == source_manifest["observed_series"],
        "Observed series count mismatch",
    )

    if frequency == "monthly":

        expected_months = (
            (requested_end.year - requested_start.year) * 12
            + requested_end.month
            - requested_start.month
            + 1
        )

        require(
            set(series_periods) == set(expected_series),
            "Monthly release missing required national series",
        )

        for series, periods in series_periods.items():

            require(
                len(periods) == expected_months
                and min(periods) == requested_start
                and max(periods) == requested_end,
                f"Incomplete monthly coverage: {series}",
            )

    expected_source["coverage_start"] = min(
        row["observation_date"]
        for row in facts
    )

    expected_source["coverage_end"] = max(
        row["observation_date"]
        for row in facts
    )

    require(
        sources[source_id] == expected_source,
        "Source release metadata mismatch",
    )

    print("\n===== SOURCE LINEAGE =====")

    print(
        f"PASS: {len(facts):,} observations "
        "reconciled with source records"
    )

    return series_periods, missing_prices


def validate_continuity(
    series_periods,
    require_all_series,
    *,
    frequency="weekly",
):

    require(
        frequency in {"weekly", "monthly"},
        "Unsupported continuity frequency",
    )

    expected_series = (
        MONTHLY_SERIES
        if frequency == "monthly"
        else EXPECTED_SERIES
    )

    missing_periods = 0

    for series, periods in sorted(
        series_periods.items()
    ):

        current = min(periods)
        latest = max(periods)

        while current <= latest:

            if current not in periods:

                missing_periods += 1

                print(
                    f"Missing period: {series} "
                    f"{current}"
                )

            if frequency == "monthly":

                if current.month == 12:

                    current = current.replace(
                        year=current.year + 1,
                        month=1,
                    )

                else:

                    current = current.replace(
                        month=current.month + 1,
                    )

            else:

                current += timedelta(days=7)

    absent_series = sorted(
        set(expected_series) - set(series_periods)
    )

    require(
        missing_periods == 0,
        f"Missing {frequency} reporting periods detected",
    )

    if require_all_series:

        require(
            not absent_series,
            "Historical baseline missing expected series",
        )

    print("\n===== HISTORICAL CONTINUITY =====")
    print("PASS: No missing internal reporting periods")
    print(f"Observed series: {len(series_periods)}")
    print(f"Absent series: {len(absent_series)}")

    for series in absent_series:

        print(f"  {series}")


def validate(
    normalization_id,
    require_all_series,
    *,
    frequency="weekly",
):

    manifest, tables = read_release(
        normalization_id,
        frequency=frequency,
    )

    sources, indicators = validate_relationships(
        tables
    )

    periods, missing_prices = validate_lineage(
        manifest,
        tables,
        sources,
        indicators,
        frequency=frequency,
    )

    validate_continuity(
        periods,
        require_all_series,
        frequency=frequency,
    )

    facts = tables["fact_fuel_price"]

    print("\n===== FUEL INTELLIGENCE VALIDATION SUMMARY =====")

    print(f"Normalization ID: {normalization_id}")
    print(f"Frequency: {frequency}")
    print(f"Observations: {len(facts):,}")
    print(f"Valid prices: {len(facts) - missing_prices:,}")
    print(f"Missing prices: {missing_prices:,}")
    print(f"Geographic entities: {len(tables['dim_geography'])}")
    print(f"Fuel indicators: {len(indicators)}")

    print("\n===== FUEL INTELLIGENCE VALIDATION PASSED =====")


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Validate an immutable normalized fuel intelligence release"
        ),
    )

    parser.add_argument(
        "--normalization-id",
        required=True,
    )

    parser.add_argument(
        "--require-all-series",
        action="store_true",
    )

    parser.add_argument(
        "--frequency",
        choices=["weekly", "monthly"],
        default="weekly",
        help="Reporting frequency; defaults to weekly.",
    )

    args = parser.parse_args()

    validate(
        args.normalization_id,
        args.require_all_series,
        frequency=args.frequency,
    )


if __name__ == "__main__":
    main()
