import argparse
import json
import os
import tempfile

from datetime import date, datetime, timezone
from decimal import Decimal, InvalidOperation
from pathlib import Path

import requests

from source_catalog import checksum, fingerprint


ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "raw" / "eia" / "fuel-prices"

MONTHLY_DESTINATION = (
    ROOT / "raw" / "eia" / "fuel-prices-monthly"
)

ENDPOINT = "https://api.eia.gov/v2/petroleum/pri/gnd/data/"

CONTRACT_VERSION = "1.0.0"
PAGE_SIZE = 5000

DIESEL_AREAS = (
    "NUS",
    "R10",
    "R1X",
    "R1Y",
    "R1Z",
    "R20",
    "R30",
    "R40",
    "R50",
    "R5XCA",
    "SCA",
)

GASOLINE_AREAS = DIESEL_AREAS + (
    "SCO",
    "SFL",
    "SMA",
    "SMN",
    "SNY",
    "SOH",
    "STX",
    "SWA",
    "Y05LA",
    "Y05SF",
    "Y35NY",
    "Y44HO",
    "Y48SE",
    "YBOS",
    "YCLE",
    "YDEN",
    "YMIA",
    "YORD",
)

EXPECTED_SERIES = {
    f"EMD_EPD2D_PTE_{area}_DPG": ("EPD2D", area)
    for area in DIESEL_AREAS
}

EXPECTED_SERIES.update({
    f"EMM_EPMR_PTE_{area}_DPG": ("EPMR", area)
    for area in GASOLINE_AREAS
})


MONTHLY_SERIES = {
    series: definition
    for series, definition in EXPECTED_SERIES.items()
    if definition[1] == "NUS"
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def utc_now():

    return datetime.now(timezone.utc).isoformat()


def write_json(path, value):

    path.write_text(
        json.dumps(
            value,
            indent=2,
            sort_keys=True,
            allow_nan=False,
        ) + "\n",
        encoding="utf-8",
    )


def request_page(
    session,
    key,
    start,
    end,
    offset,
    *,
    frequency="weekly",
):

    require(
        frequency in {"weekly", "monthly"},
        "Unsupported EIA acquisition frequency",
    )

    params = {
        "api_key": key,
        "frequency": frequency,
        "data[0]": "value",
        "start": (
            start.strftime("%Y-%m")
            if frequency == "monthly"
            else start.isoformat()
        ),
        "end": (
            end.strftime("%Y-%m")
            if frequency == "monthly"
            else end.isoformat()
        ),
        "sort[0][column]": "period",
        "sort[0][direction]": "asc",
        "sort[1][column]": "series",
        "sort[1][direction]": "asc",
        "offset": offset,
        "length": PAGE_SIZE,
    }

    if frequency == "monthly":

        params["facets[series][]"] = sorted(
            MONTHLY_SERIES
        )

    else:

        params["facets[product][]"] = [
            "EPD2D",
            "EPMR",
        ]

    try:

        result = session.get(
            ENDPOINT,
            params=params,
            timeout=(30, 90),
            allow_redirects=False,
        )

    except requests.RequestException as exc:

        raise RuntimeError(
            f"EIA request failed: {type(exc).__name__}"
        ) from None

    require(
        result.status_code == 200,
        f"EIA HTTP status: {result.status_code}",
    )

    try:

        response = result.json()["response"]
        total = int(response["total"])
        rows = response["data"]

    except (ValueError, TypeError, KeyError):

        raise RuntimeError(
            "Invalid EIA response structure"
        ) from None

    require(
        isinstance(rows, list),
        "Unexpected EIA observation container",
    )

    require(
        response.get("frequency") == frequency,
        "Unexpected EIA reporting frequency",
    )

    require(
        total > 0,
        "No EIA observations available",
    )

    require(
        len(rows) <= PAGE_SIZE,
        "EIA returned too many observations",
    )

    return total, rows


def validate_observation(
    row,
    start,
    end,
    *,
    frequency="weekly",
):

    require(
        frequency in {"weekly", "monthly"},
        "Unsupported EIA observation frequency",
    )

    require(
        isinstance(row, dict),
        "Invalid EIA observation",
    )

    required_fields = {
        "series",
        "product",
        "duoarea",
        "process",
        "period",
        "value",
        "units",
    }

    require(
        required_fields.issubset(row),
        "Missing required EIA observation fields",
    )

    series = row["series"]

    require(
        series in (
            MONTHLY_SERIES
            if frequency == "monthly"
            else EXPECTED_SERIES
        ),
        "Unexpected fuel price series",
    )

    product, area = EXPECTED_SERIES[series]

    require(
        row["product"] == product,
        "Fuel product mismatch",
    )

    require(
        row["duoarea"] == area,
        "Fuel geography mismatch",
    )

    require(
        row["process"] == "PTE",
        "Unexpected fuel price process",
    )

    require(
        row["units"] == "$/GAL",
        "Unexpected fuel price unit",
    )

    try:

        raw_period = row["period"]

        if frequency == "monthly":

            require(
                isinstance(raw_period, str)
                and len(raw_period) == 7,
                "Invalid monthly EIA observation period",
            )

            period = date.fromisoformat(
                raw_period + "-01"
            )

        else:

            period = date.fromisoformat(raw_period)

    except (TypeError, ValueError):

        raise RuntimeError(
            "Invalid EIA observation period"
        ) from None

    require(
        start <= period <= end,
        "Observation outside requested date range",
    )

    value = row["value"]

    missing = value is None or value == ""

    if not missing:

        try:

            price = Decimal(str(value))

        except (InvalidOperation, ValueError):

            raise RuntimeError(
                "Non-numeric EIA fuel price"
            ) from None

        require(
            price.is_finite() and price > 0,
            "Invalid EIA fuel price",
        )

    return period, series, missing


def verify_existing_snapshot(destination, identity, *, staged=False):

    manifest_path = destination / "manifest.json"

    require(
        manifest_path.is_file(),
        "Existing snapshot manifest is missing",
    )

    manifest = json.loads(
        manifest_path.read_text(encoding="utf-8")
    )

    require(
        manifest["identity"] == identity,
        "Existing snapshot identity mismatch",
    )

    expected_id = fingerprint(identity)

    require(
        staged or expected_id == destination.name,
        "Existing snapshot identifier mismatch",
    )

    require(
        manifest["snapshot_id"] == expected_id,
        "Existing manifest identifier mismatch",
    )

    expected_files = {
        artifact["file"]
        for artifact in identity["artifacts"]
    }

    actual_files = {
        path.name
        for path in destination.iterdir()
    }

    require(
        actual_files == expected_files | {"manifest.json"},
        "Existing snapshot artifact inventory mismatch",
    )

    for artifact in identity["artifacts"]:

        path = destination / artifact["file"]

        require(
            path.is_file(),
            "Existing snapshot artifact is missing",
        )

        require(
            path.stat().st_size == artifact["bytes"],
            "Existing snapshot artifact size mismatch",
        )

        require(
            checksum(path) == artifact["sha256"],
            "Existing snapshot artifact checksum mismatch",
        )


def acquire(
    start,
    end,
    require_all_series,
    *,
    frequency="weekly",
):

    key = os.environ.get("EIA_API_KEY")

    require(
        bool(key),
        "EIA_API_KEY is not configured",
    )

    require(
        start <= end,
        "Start date must not follow end date",
    )

    require(
        frequency in {"weekly", "monthly"},
        "Unsupported acquisition frequency",
    )

    if frequency == "monthly":

        require(
            start.day == 1 and end.day == 1,
            "Monthly boundaries must be first-of-month dates",
        )

        require(
            end < date.today().replace(day=1),
            "Incomplete current month is not eligible",
        )

        expected_series = MONTHLY_SERIES

        output = MONTHLY_DESTINATION

    else:

        expected_series = EXPECTED_SERIES

        output = DESTINATION

    output.mkdir(
        parents=True,
        exist_ok=True,
    )

    acquisition_started_at = utc_now()

    with tempfile.TemporaryDirectory(
        prefix=".fuel-acquisition-",
        dir=output,
    ) as temporary:

        staging = Path(temporary) / "snapshot"
        staging.mkdir()

        artifacts = []
        coverage = {}

        expected_total = None
        received = 0
        missing_prices = 0
        previous_key = None
        page_number = 0

        with requests.Session() as session:

            while (
                expected_total is None
                or received < expected_total
            ):

                total, rows = request_page(
                    session,
                    key,
                    start,
                    end,
                    received,
                    frequency=frequency,
                )

                if expected_total is None:

                    expected_total = total

                require(
                    total == expected_total,
                    "EIA observation count changed during acquisition",
                )

                expected_page_size = min(
                    PAGE_SIZE,
                    expected_total - received,
                )

                require(
                    len(rows) == expected_page_size,
                    "Incomplete EIA observation page",
                )

                for row in rows:

                    period, series, missing = (
                        validate_observation(
                            row,
                            start,
                            end,
                            frequency=frequency,
                        )
                    )

                    observation_key = (period, series)

                    require(
                        previous_key is None
                        or observation_key > previous_key,
                        "Duplicate or unordered fuel observation",
                    )

                    previous_key = observation_key

                    summary = coverage.setdefault(
                        series,
                        {
                            "observations": 0,
                            "missing_prices": 0,
                            "earliest": period.isoformat(),
                            "latest": period.isoformat(),
                        },
                    )

                    summary["observations"] += 1

                    summary["latest"] = period.isoformat()

                    if missing:

                        summary["missing_prices"] += 1
                        missing_prices += 1

                page_number += 1

                filename = (
                    f"observations-{page_number:05d}.json"
                )

                path = staging / filename

                # Preserve source observations without storing
                # authenticated request URLs or credentials.

                page = {
                    "offset": received,
                    "total": expected_total,
                    "data": rows,
                }

                require(
                    key not in json.dumps(page),
                    "Credential detected in response payload",
                )

                write_json(path, page)

                artifacts.append({
                    "file": filename,
                    "bytes": path.stat().st_size,
                    "sha256": checksum(path),
                    "observations": len(rows),
                })

                received += len(rows)

                print(
                    f"Page {page_number:03d}: "
                    f"{received:,}/{expected_total:,} observations",
                    flush=True,
                )

        require(
            received == expected_total,
            "Incomplete fuel acquisition",
        )

        absent_series = sorted(
            set(expected_series) - set(coverage)
        )

        if frequency == "monthly":

            expected_months = (
                (end.year - start.year) * 12
                + end.month
                - start.month
                + 1
            )

            require(
                not absent_series,
                "Required monthly fuel series is absent",
            )

            require(
                received
                == expected_months * len(expected_series),
                "Incomplete monthly fuel price coverage",
            )

            for series in expected_series:

                require(
                    coverage[series]["observations"]
                    == expected_months,
                    "Missing monthly reporting periods",
                )

        if require_all_series:

            require(
                not absent_series,
                "One or more expected fuel series are absent",
            )

        identity = {
            "contract_version": CONTRACT_VERSION,
            "source": "EIA",
            "endpoint": ENDPOINT,
            "frequency": frequency,
            "products": ["EPD2D", "EPMR"],
            "expected_series": sorted(expected_series),
            "requested_start": start.isoformat(),
            "requested_end": end.isoformat(),
            "observations": received,
            "artifacts": artifacts,
        }

        snapshot_id = fingerprint(identity)

        manifest = {
            "snapshot_id": snapshot_id,
            "identity": identity,
            "acquisition_started_at": acquisition_started_at,
            "acquired_at": utc_now(),
            "observed_series": len(coverage),
            "missing_prices": missing_prices,
            "absent_series": absent_series,
            "series_coverage": coverage,
        }

        write_json(
            staging / "manifest.json",
            manifest,
        )

        destination = output / snapshot_id

        verify_existing_snapshot(
            destination=staging,
            identity=identity,
            staged=True,
        )

        if destination.exists():

            verify_existing_snapshot(
                destination,
                identity,
            )

            print("\nIdentical fuel snapshot already exists.")

        else:

            staging.rename(destination)

            verify_existing_snapshot(
                destination,
                identity,
            )

            print("\nImmutable fuel snapshot created.")

        print("\n===== FUEL ACQUISITION SUMMARY =====")
        print(f"Snapshot ID: {snapshot_id}")
        print(f"Observations: {received:,}")
        print(f"Expected series: {len(expected_series)}")
        print(f"Observed series: {len(coverage)}")
        print(f"Missing prices: {missing_prices}")
        print(f"Source artifacts: {len(artifacts)}")
        print(f"Output: {destination}")

        if absent_series:

            print("\nAbsent series:")

            for series in absent_series:

                print(series)

        return snapshot_id


def parse_args():

    parser = argparse.ArgumentParser(
        description=(
            "Acquire immutable EIA fuel price snapshots"
        ),
    )

    parser.add_argument(
        "--start",
        type=date.fromisoformat,
        required=True,
    )

    parser.add_argument(
        "--end",
        type=date.fromisoformat,
        required=True,
    )

    parser.add_argument(
        "--frequency",
        choices=["weekly", "monthly"],
        default="weekly",
        help="Reporting frequency; defaults to weekly.",
    )

    parser.add_argument(
        "--require-all-series",
        action="store_true",
        help="Reject acquisitions missing expected fuel series.",
    )

    return parser.parse_args()


def main():

    args = parse_args()

    acquire(
        start=args.start,
        end=args.end,
        require_all_series=args.require_all_series,
        frequency=args.frequency,
    )


if __name__ == "__main__":
    main()
