import csv
import io
import json
from datetime import datetime, timezone
from pathlib import Path

import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry


ROOT = Path(__file__).resolve().parents[1]

BASE_URL = "https://agtransport.usda.gov/resource"

START_YEAR = 2020
END_YEAR = 2026

PAGE_SIZE = 25_000

DATASETS = {
    "volumes": "rfpn-7etz",
    "rates_availability": "acar-e3r8",
}


def create_session():

    session = requests.Session()

    retry = Retry(
        total=5,
        backoff_factor=2,
        status_forcelist=[429, 500, 502, 503, 504],
        allowed_methods=["GET"],
        respect_retry_after_header=True,
    )

    session.mount(
        "https://",
        HTTPAdapter(max_retries=retry),
    )

    return session


def get_count(session, dataset_id, year):

    response = session.get(
        f"{BASE_URL}/{dataset_id}.json",
        params={
            "$select": "count(*) as records",
            "$where": f"year = {year}",
        },
        timeout=120,
    )

    response.raise_for_status()

    return int(response.json()[0]["records"])


def download_year(
    session,
    output_directory,
    name,
    dataset_id,
    year,
):

    expected = get_count(
        session,
        dataset_id,
        year,
    )

    destination = (
        output_directory / f"{name}_{year}.csv"
    )

    temporary = destination.with_suffix(".csv.part")

    downloaded = 0
    header = None

    print(
        f"\n{name} | {year} | Expected: {expected:,}",
        flush=True,
    )

    with temporary.open(
        "w",
        encoding="utf-8",
        newline="",
    ) as output:

        writer = csv.writer(output)

        while downloaded < expected or header is None:

            response = session.get(
                f"{BASE_URL}/{dataset_id}.csv",
                params={
                    "$where": f"year = {year}",
                    "$order": ":id",
                    "$limit": PAGE_SIZE,
                    "$offset": downloaded,
                },
                timeout=180,
            )

            response.raise_for_status()

            reader = csv.reader(
                io.StringIO(response.text)
            )

            page_header = next(reader, None)

            if not page_header or "year" not in page_header:
                raise RuntimeError(
                    f"Unexpected CSV schema: {page_header}"
                )

            if header is None:

                header = page_header
                writer.writerow(header)

            elif header != page_header:

                raise RuntimeError(
                    "CSV schema changed during acquisition"
                )

            rows = list(reader)

            if not rows and downloaded < expected:

                raise RuntimeError(
                    "Unexpected empty page"
                )

            year_index = header.index("year")

            for row in rows:

                if len(row) != len(header):
                    raise RuntimeError(
                        "Invalid CSV row length"
                    )

                if int(row[year_index]) != year:
                    raise RuntimeError(
                        "Row outside requested year"
                    )

            writer.writerows(rows)

            downloaded += len(rows)

            print(
                f"  Downloaded: "
                f"{downloaded:,}/{expected:,}",
                flush=True,
            )

    final_count = get_count(
        session,
        dataset_id,
        year,
    )

    if (
        downloaded != expected
        or final_count != expected
    ):

        raise RuntimeError(
            f"Record count mismatch: "
            f"initial={expected}, "
            f"downloaded={downloaded}, "
            f"final={final_count}"
        )

    temporary.rename(destination)

    return {
        "dataset": name,
        "source_id": dataset_id,
        "year": year,
        "records": downloaded,
        "file": destination.name,
        "bytes": destination.stat().st_size,
    }


def main():

    acquired_at = datetime.now(timezone.utc)

    release = acquired_at.strftime(
        "%Y%m%dT%H%M%SZ"
    )

    output_directory = (
        ROOT / "raw" / "usda" / release
    )

    output_directory.mkdir(
        parents=True,
        exist_ok=False,
    )

    manifest = []

    print("===== USDA DATA ACQUISITION =====")
    print(f"Period: {START_YEAR}-{END_YEAR}")
    print(f"Output: {output_directory}")

    with create_session() as session:

        for name, dataset_id in DATASETS.items():

            for year in range(
                START_YEAR,
                END_YEAR + 1,
            ):

                result = download_year(
                    session,
                    output_directory,
                    name,
                    dataset_id,
                    year,
                )

                manifest.append(result)

    metadata = {
        "release": release,
        "acquired_at": acquired_at.isoformat(),
        "start_year": START_YEAR,
        "end_year": END_YEAR,
        "datasets": manifest,
    }

    with (
        output_directory / "manifest.json"
    ).open("w", encoding="utf-8") as file:

        json.dump(metadata, file, indent=2)

    print("\n===== ACQUISITION SUMMARY =====")

    for name in DATASETS:

        total = sum(
            item["records"]
            for item in manifest
            if item["dataset"] == name
        )

        print(f"{name:25s} {total:>12,} records")

    print(f"\nOutput: {output_directory}")
    print("Acquisition completed successfully.")


if __name__ == "__main__":
    main()
