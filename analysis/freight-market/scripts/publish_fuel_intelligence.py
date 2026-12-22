import argparse
import json

from collections import defaultdict
from datetime import date
from pathlib import Path

from fuel_forecast_recipe import DEFAULT_RECIPE

from monthly_fuel_forecast_recipe import (
    DEFAULT_MONTHLY_RECIPE,
)

from generate_fuel_price_forecasts import (
    DESTINATION as OPERATIONAL_DESTINATION,
    FORECAST_SCHEMA,
    NATIONAL_SERIES,
    OperationalRecipe,
    read_verified_artifact,
    validate_identifier,
)

from publish_application_intelligence import (
    canonical_json,
    checksum,
    publish,
)

from source_catalog import (
    checksum as file_checksum,
    fingerprint,
)

from validate_fuel_intelligence import (
    read_release,
    validate_relationships,
    validate_lineage,
    validate_continuity,
)


ROOT = Path(__file__).resolve().parents[1]

DESTINATION = (
    ROOT
    / "results"
    / "fuel-publications"
)

PUBLICATION_VERSION = "1.0.0"

MAX_FILE_BYTES = 8 * 1024 * 1024

SECTION_FILES = {
    "geographies": "geographies.json",
    "observations": "observations.json",
    "forecasts": "forecasts.json",
}


def require(condition, message):

    if not condition:

        raise RuntimeError(message)


def json_value(value):

    if isinstance(value, date):

        return value.isoformat()

    if isinstance(value, dict):

        return {
            key: json_value(item)
            for key, item in value.items()
        }

    if isinstance(value, (list, tuple)):

        return [
            json_value(item)
            for item in value
        ]

    return value


def load_operational_release(operational_id):

    validate_identifier(operational_id)

    directory = (
        OPERATIONAL_DESTINATION
        / operational_id
    )

    manifest_path = directory / "manifest.json"

    manifest = json.loads(
        manifest_path.read_text(encoding="utf-8")
    )

    identity = manifest["identity"]

    require(
        manifest["assessment_id"] == operational_id
        and fingerprint(identity) == operational_id,
        "Operational release identity mismatch",
    )

    require(
        identity["partition"] == "operational",
        "Operational forecast release required",
    )

    require(
        fingerprint(manifest["recipe"])
        == identity["recipe_fingerprint"],
        "Operational recipe fingerprint mismatch",
    )

    require(
        identity["recipe_fingerprint"]
        == OperationalRecipe().fingerprint(),
        "Unsupported operational forecast recipe",
    )

    table = read_verified_artifact(
        directory,
        manifest,
        "operational_forecasts",
    )

    require(
        table.schema.equals(FORECAST_SCHEMA),
        "Operational forecast schema mismatch",
    )

    forecasts = table.to_pylist()

    require(
        bool(forecasts),
        "Operational forecast release is empty",
    )

    return (
        identity,
        forecasts,
        file_checksum(manifest_path),
    )


def load_observations(
    normalization_id,
    frequency,
    as_of,
):

    validate_identifier(normalization_id)

    manifest, tables = read_release(
        normalization_id,
        frequency=frequency,
    )

    sources, indicators = validate_relationships(
        tables
    )

    periods, _missing = validate_lineage(
        manifest,
        tables,
        sources,
        indicators,
        frequency=frequency,
    )

    validate_continuity(
        periods,
        True,
        frequency=frequency,
    )

    geography_records = {
        row["geography_id"]: row
        for row in tables["dim_geography"]
    }

    records = defaultdict(list)

    metadata = {}

    for row in tables["fact_fuel_price"]:

        period = row["observation_date"]

        if frequency == "weekly":

            if period > as_of:

                continue

        elif frequency == "monthly":

            # Exclude the incomplete current calendar month.

            if period >= as_of.replace(day=1):

                continue

        else:

            raise RuntimeError(
                f"Unsupported observation frequency: {frequency}"
            )

        indicator = indicators[
            row["indicator_id"]
        ]

        series = indicator["source_series_id"]

        require(
            row["frequency"] == frequency
            and indicator["frequency"] == frequency,
            "Fuel observation frequency mismatch",
        )

        require(
            row["geography_id"] in geography_records,
            "Unresolved fuel observation geography",
        )

        fuel_type = (
            "diesel"
            if "_EPD2D_" in series
            else "regular_gasoline"
        )

        key = (frequency, series)

        reference = {
            "frequency": frequency,
            "source_series_id": series,
            "indicator_id": row["indicator_id"],
            "geography_id": row["geography_id"],
            "fuel_type": fuel_type,
            "name": indicator["name"],
            "unit": "usd_per_gallon",
            "source_release_id":
                row["source_release_id"],
        }

        if key in metadata:

            require(
                metadata[key] == reference,
                f"Inconsistent fuel series identity: {series}",
            )

        metadata[key] = reference

        records[key].append((
            period,
            row["price_usd_per_gallon"],
        ))

    require(
        bool(records),
        f"No eligible {frequency} fuel observations",
    )

    series_records = []

    for key in sorted(records):

        history = sorted(records[key])

        require(
            len({period for period, _ in history})
            == len(history),
            f"Duplicate fuel observation: {key}",
        )

        valid = [
            (period, price)
            for period, price in history
            if price is not None
        ]

        require(
            bool(valid),
            f"No valid fuel prices: {key}",
        )

        latest_period, latest_price = history[-1]

        latest_valid_period, latest_valid_price = valid[-1]

        series_records.append({
            **metadata[key],

            "coverage_start":
                history[0][0].isoformat(),

            "coverage_end":
                history[-1][0].isoformat(),

            "observation_count": len(history),

            "missing_observations":
                len(history) - len(valid),

            "latest_observation": {
                "date": latest_period.isoformat(),
                "price_usd_per_gallon": latest_price,
            },

            "latest_valid_observation": {
                "date": latest_valid_period.isoformat(),
                "price_usd_per_gallon": latest_valid_price,
            },

            "observations": [
                [period.isoformat(), price]
                for period, price in history
            ],
        })

    directory_name = (
        "fuel-prices"
        if frequency == "weekly"
        else "fuel-prices-monthly"
    )

    manifest_path = (
        ROOT
        / "processed"
        / directory_name
        / normalization_id
        / "manifest.json"
    )

    return (
        series_records,
        geography_records,
        file_checksum(manifest_path),
    )


def merge_geographies(
    weekly_geographies,
    monthly_geographies,
):

    merged = dict(weekly_geographies)

    for key, value in monthly_geographies.items():

        if key in merged:

            require(
                merged[key] == value,
                f"Conflicting fuel geography: {key}",
            )

        else:

            merged[key] = value

    for row in merged.values():

        parent = row["parent_geography_id"]

        require(
            parent is None or parent in merged,
            "Unresolved geographic parent",
        )

    return [
        json_value(merged[key])
        for key in sorted(merged)
    ]


def validate_forecasts(
    identity,
    observations,
    forecasts,
    as_of,
):

    series = {
        (
            row["frequency"],
            row["source_series_id"],
        ): row
        for row in observations
    }

    weekly_series = {
        key[1]
        for key in series
        if key[0] == "weekly"
    }

    monthly_series = {
        key[1]
        for key in series
        if key[0] == "monthly"
    }

    require(
        len(weekly_series) == 40,
        "Incomplete weekly fuel series inventory",
    )

    require(
        monthly_series == NATIONAL_SERIES,
        "Incomplete monthly national series inventory",
    )

    expected = {
        ("weekly", source_series, horizon)
        for source_series in weekly_series
        for horizon in DEFAULT_RECIPE.horizons_weeks
    }

    expected.update({
        ("monthly", source_series, horizon)
        for source_series in monthly_series
        for horizon in DEFAULT_MONTHLY_RECIPE.horizons_months
    })

    observed = set()

    for row in forecasts:

        frequency = row["frequency"]
        source_series = row["source_series_id"]

        key = (
            frequency,
            source_series,
            row["horizon"],
        )

        require(
            key not in observed,
            "Duplicate operational forecast",
        )

        observed.add(key)

        require(
            (frequency, source_series) in series,
            "Forecast references an unpublished series",
        )

        source = series[
            (frequency, source_series)
        ]

        require(
            row["indicator_id"] == source["indicator_id"]
            and row["geography_id"] == source["geography_id"]
            and row["fuel_type"] == source["fuel_type"],
            "Forecast dimension identity mismatch",
        )

        require(
            row["as_of_date"] == as_of,
            "Forecast effective date mismatch",
        )

        require(
            row["evaluation_id"] == identity["evaluation_id"]
            and row["selection_id"] == identity["selection_id"],
            "Forecast analytical lineage mismatch",
        )

        require(
            row["prediction_interval_available"] is False,
            "Unexpected prediction interval",
        )

        require(
            row["forecast_usd_per_gallon"] > 0,
            "Invalid operational fuel price forecast",
        )

        if frequency == "weekly":

            require(
                row["normalization_id"]
                == identity["weekly_normalization_id"],
                "Weekly forecast release mismatch",
            )

            latest = source["latest_observation"]

            require(
                row["origin_date"].isoformat()
                == latest["date"],
                "Weekly forecast origin mismatch",
            )

            require(
                row["reference_price_usd_per_gallon"]
                == latest["price_usd_per_gallon"],
                "Weekly forecast reference price mismatch",
            )

            require(
                row["target_date"] > as_of,
                "Expired weekly forecast",
            )

        else:

            require(
                row["normalization_id"]
                == identity["steo_normalization_id"],
                "Monthly forecast release mismatch",
            )

            require(
                row["source_publication_date"] is not None
                and row["source_publication_date"] <= as_of,
                "Invalid monthly forecast publication date",
            )

            require(
                row["target_date"] >= as_of.replace(day=1),
                "Expired monthly forecast",
            )

    require(
        observed == expected,
        "Operational forecast inventory mismatch",
    )


def build_publication(
    operational_id,
    monthly_normalization_id,
):

    (
        identity,
        forecasts,
        operational_manifest_sha,
    ) = load_operational_release(
        operational_id
    )

    as_of = date.fromisoformat(
        identity["as_of_date"]
    )

    weekly_normalization_id = (
        identity["weekly_normalization_id"]
    )

    print("\n===== WEEKLY FUEL OBSERVATIONS =====")

    (
        weekly,
        weekly_geographies,
        weekly_manifest_sha,
    ) = load_observations(
        weekly_normalization_id,
        "weekly",
        as_of,
    )

    require(
        weekly_manifest_sha
        == identity["weekly_manifest_sha256"],
        "Operational weekly source manifest mismatch",
    )

    print("\n===== MONTHLY FUEL OBSERVATIONS =====")

    (
        monthly,
        monthly_geographies,
        monthly_manifest_sha,
    ) = load_observations(
        monthly_normalization_id,
        "monthly",
        as_of,
    )

    geographies = merge_geographies(
        weekly_geographies,
        monthly_geographies,
    )

    observations = weekly + monthly

    validate_forecasts(
        identity,
        observations,
        forecasts,
        as_of,
    )

    print("\nPASS: Operational forecast relationships")

    weekly_observations = sum(
        row["observation_count"]
        for row in weekly
    )

    monthly_observations = sum(
        row["observation_count"]
        for row in monthly
    )

    missing_observations = sum(
        row["missing_observations"]
        for row in observations
    )

    sections = {
        "geographies": {
            "records": len(geographies),
            "geographies": geographies,
        },

        "observations": {
            "records":
                weekly_observations
                + monthly_observations,

            "observation_format": [
                "date",
                "price_usd_per_gallon",
            ],

            "series_count": len(observations),

            "series": observations,
        },

        "forecasts": {
            "records": len(forecasts),
            "unit": "usd_per_gallon",
            "forecast_classification":
                "planning_estimate",
            "prediction_intervals_published": False,
            "forecasts": json_value(forecasts),
        },
    }

    files = {}

    inventory = []

    for section, content in sections.items():

        filename = SECTION_FILES[section]

        document = {
            "publication_version": PUBLICATION_VERSION,
            "section": section,
            "operational_id": operational_id,
            "as_of_date": as_of.isoformat(),
            **content,
        }

        payload = canonical_json(document)

        require(
            len(payload) <= MAX_FILE_BYTES,
            f"Fuel publication exceeds size limit: {filename}",
        )

        files[filename] = payload

        inventory.append({
            "section": section,
            "file": filename,
            "records": content["records"],
            "bytes": len(payload),
            "sha256": checksum(payload),
        })

    manifest = {
        "publication_version": PUBLICATION_VERSION,

        "publication_type": "fuel_intelligence",

        "as_of_date": as_of.isoformat(),

        "geographic_scope": "US",

        "sources": {
            "operational_id":
                operational_id,

            "operational_manifest_sha256":
                operational_manifest_sha,

            "weekly_normalization_id":
                weekly_normalization_id,

            "weekly_manifest_sha256":
                weekly_manifest_sha,

            "monthly_normalization_id":
                monthly_normalization_id,

            "monthly_manifest_sha256":
                monthly_manifest_sha,

            "steo_normalization_id":
                identity["steo_normalization_id"],

            "steo_manifest_sha256":
                identity["steo_manifest_sha256"],

            "selection_id":
                identity["selection_id"],

            "evaluation_id":
                identity["evaluation_id"],

            "evaluation_manifest_sha256":
                identity["evaluation_manifest_sha256"],
        },

        "freshness": {
            "latest_weekly_observation":
                identity["weekly_origin"],

            "latest_monthly_observation":
                max(
                    row["coverage_end"]
                    for row in monthly
                ),

            "latest_steo_issue_month":
                identity["monthly_issue_month"],
        },

        "sections": inventory,

        "summary": {
            "sections": len(sections),
            "geographic_entities": len(geographies),
            "weekly_series": len(weekly),
            "monthly_series": len(monthly),
            "weekly_observations": weekly_observations,
            "monthly_observations": monthly_observations,

            "total_observations":
                weekly_observations
                + monthly_observations,

            "missing_observations":
                missing_observations,

            "weekly_forecasts": sum(
                row["frequency"] == "weekly"
                for row in forecasts
            ),

            "monthly_forecasts": sum(
                row["frequency"] == "monthly"
                for row in forecasts
            ),

            "total_forecasts": len(forecasts),

            "payload_bytes": sum(
                len(payload)
                for payload in files.values()
            ),
        },

        "limitations": [
            "Fuel prices represent reported geographic averages.",
            "Reported prices are not individual fuel station prices.",
            "State and city coverage varies by fuel product.",
            "Weekly and monthly prices represent distinct reporting periods.",
            "Monthly operational forecasts use archived STEO publication vintages.",
            "Forecasts are planning estimates, not guaranteed future prices.",
            "Historical evaluation errors do not guarantee future accuracy.",
            "Statistically validated prediction intervals are not published.",
            "Missing historical observations remain null.",
        ],
    }

    publication_id = checksum(
        canonical_json(manifest)
    )

    manifest["publication_id"] = publication_id

    files["publication.json"] = canonical_json(
        manifest
    )

    return manifest, files


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Publish immutable nationwide fuel intelligence "
            "for CHARRON application consumption"
        ),
    )

    parser.add_argument(
        "--operational-id",
        required=True,
    )

    parser.add_argument(
        "--monthly-normalization-id",
        required=True,
    )

    parser.add_argument(
        "--validate-only",
        action="store_true",
    )

    args = parser.parse_args()

    print("\n===== CHARRON FUEL INTELLIGENCE PUBLICATION =====")

    manifest, files = build_publication(
        args.operational_id,
        args.monthly_normalization_id,
    )

    publication_id = manifest["publication_id"]

    destination = (
        DESTINATION
        / publication_id
    )

    print("\n===== PUBLICATION INVENTORY =====")

    for item in manifest["sections"]:

        print(
            f"{item['file']:25s} "
            f"{item['records']:>8,} records "
            f"{item['bytes']:>12,} bytes"
        )

    print("\n===== PUBLICATION SUMMARY =====")

    for name, value in manifest["summary"].items():

        print(f"{name:30s} {value:>12,}")

    print(f"\nPublication ID: {publication_id}")

    if args.validate_only:

        print(
            "Validation-only mode: no files written."
        )

    else:

        status = publish(
            destination,
            files,
        )

        print(f"Publication status: {status}")
        print(f"Output: {destination}")

        print(
            "Manifest SHA256:",
            file_checksum(
                destination / "publication.json"
            ),
        )

    print("\n===== FUEL INTELLIGENCE PUBLICATION COMPLETE =====")


if __name__ == "__main__":

    main()
