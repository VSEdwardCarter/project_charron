import argparse
import csv
import hashlib
import io
import json
import zipfile

from datetime import datetime, timezone
from pathlib import Path

import pandas as pd
import xlrd

import download_usda


ROOT = Path(__file__).resolve().parents[1]

RAW = ROOT / "raw"

PAGE_SIZE = 25_000

DEFAULT_START_YEAR = 2020

BLS_SERIES = {
    "PCU484121484121": "General freight long-distance truckload",
    "PCU484122484122": "General freight long-distance LTL",
    "PCU484110484110": "General freight local",
    "PCU484230484230": "Specialized freight long-distance",
    "PCU4842204842206": "Specialized freight local",
}

FAF_ARCHIVES = {
    "FAF5.7.1_2018-2024.zip": (
        "https://faf.ornl.gov/faf5/data/download_files/"
        "FAF5.7.1_2018-2024.zip"
    ),
    "FAF6.0.zip": (
        "https://faf.ornl.gov/faf6/data/Download_Files/ZIP/"
        "FAF6.0.zip"
    ),
}


def checksum(path):

    digest = hashlib.sha256()

    with path.open("rb") as handle:

        for block in iter(
                lambda: handle.read(1024 * 1024),
                b"",
        ):
            digest.update(block)

    return digest.hexdigest()


def write_json(path, data):

    path.write_text(
        json.dumps(data, indent=2),
        encoding="utf-8",
    )


def file_inventory(directory):

    return [
        {
            "file": str(path.relative_to(directory)),
            "bytes": path.stat().st_size,
            "sha256": checksum(path),
        }
        for path in sorted(directory.rglob("*"))
        if path.is_file()
           and path.name != "manifest.json"
    ]


def download_file(session, url, destination):

    with session.get(
            url,
            stream=True,
            timeout=(30, 180),
    ) as response:

        response.raise_for_status()

        with destination.open("wb") as handle:

            for chunk in response.iter_content(
                    chunk_size=1024 * 1024
            ):
                if chunk:
                    handle.write(chunk)

    if destination.stat().st_size == 0:
        raise RuntimeError(
            f"Empty download: {url}"
        )


def acquire_usda(
        session, directory, start_year, end_year
):

    datasets = []

    for name, dataset_id in download_usda.DATASETS.items():

        for year in range(start_year, end_year + 1):

            result = download_usda.download_year(
                session,
                directory,
                name,
                dataset_id,
                year,
            )

            datasets.append(result)

    return {
        "source": download_usda.BASE_URL,
        "datasets": datasets,
    }


def acquire_faf(
        session, directory, start_year, end_year
):

    for filename, url in FAF_ARCHIVES.items():

        destination = directory / filename

        print(f"Downloading {filename}", flush=True)

        download_file(session, url, destination)

        with zipfile.ZipFile(destination) as archive:

            invalid = archive.testzip()

            if invalid is not None:
                raise RuntimeError(
                    f"Invalid ZIP member: {invalid}"
                )

            if not any(
                    name.lower().endswith(".csv")
                    for name in archive.namelist()
            ):
                raise RuntimeError(
                    "FAF archive contains no CSV"
                )

    return {
        "archives": FAF_ARCHIVES,
        "note": (
            "Fixed-version source archives. "
            "Apply historical year selection during processing."
        ),
    }


def acquire_socrata(
        session,
        directory,
        dataset_id,
        filename,
        start_year,
        end_year,
        required_columns,
):

    endpoint = (
        f"https://data.bts.gov/resource/{dataset_id}"
    )

    where = (
        f"date >= '{start_year}-01-01T00:00:00' "
        f"AND date < '{end_year + 1}-01-01T00:00:00'"
    )

    def count():

        response = session.get(
            endpoint + ".json",
            params={
                "$select": "count(*) AS records",
                "$where": where,
            },
            timeout=120,
            )

        response.raise_for_status()

        return int(response.json()[0]["records"])

    expected = count()

    if expected <= 0:
        raise RuntimeError("No observations available")

    destination = directory / filename

    downloaded = 0
    header = None

    with destination.open(
            "w",
            encoding="utf-8",
            newline="",
    ) as handle:

        writer = csv.writer(handle)

        while downloaded < expected:

            response = session.get(
                endpoint + ".csv",
                params={
                    "$where": where,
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

            if not page_header:
                raise RuntimeError("Missing CSV header")

            if not required_columns.issubset(
                    set(page_header)
            ):
                raise RuntimeError(
                    f"Unexpected schema: {page_header}"
                )

            if header is None:

                header = page_header
                writer.writerow(header)

            elif page_header != header:

                raise RuntimeError(
                    "Schema changed during acquisition"
                )

            rows = list(reader)

            if not rows:
                raise RuntimeError("Empty data page")

            if any(
                    len(row) != len(header)
                    for row in rows
            ):
                raise RuntimeError("Invalid CSV row")

            writer.writerows(rows)

            downloaded += len(rows)

            print(
                f"Downloaded: "
                f"{downloaded:,}/{expected:,}",
                flush=True,
            )

    if downloaded != expected or count() != expected:

        raise RuntimeError(
            "Source record count changed during acquisition"
        )

    df = pd.read_csv(
        destination,
        usecols=["date"],
    )

    dates = pd.to_datetime(
        df["date"],
        errors="coerce",
    )

    if (
            dates.isna().any()
            or not dates.dt.year.between(
        start_year, end_year
    ).all()
    ):
        raise RuntimeError("Invalid date coverage")

    metadata_url = (
        f"https://data.bts.gov/api/views/"
        f"{dataset_id}.json"
    )

    metadata_response = session.get(
        metadata_url,
        timeout=120,
    )

    metadata_response.raise_for_status()

    metadata = metadata_response.json()

    if metadata.get("id") != dataset_id:
        raise RuntimeError("Unexpected metadata identity")

    write_json(
        directory / "metadata.json",
        metadata,
        )

    return {
        "source": endpoint,
        "source_id": dataset_id,
        "metadata_source": metadata_url,
        "records": downloaded,
        "columns": header,
    }


def acquire_bts_border(
        session, directory, start_year, end_year
):

    return acquire_socrata(
        session,
        directory,
        "keg4-3bc2",
        "border_crossings.csv",
        start_year,
        end_year,
        {
            "date",
            "port_code",
            "port_name",
            "border",
            "measure",
            "value",
        },
    )


def acquire_bts_transportation(
        session, directory, start_year, end_year
):

    return acquire_socrata(
        session,
        directory,
        "crem-w557",
        "monthly_transportation.csv",
        start_year,
        end_year,
        {
            "date",
            "truck_tonnage_index",
            "transportation_services_index_freight",
        },
    )


def acquire_eia(
        session, directory, start_year, end_year
):

    url = (
        "https://www.eia.gov/petroleum/gasdiesel/"
        "xls/psw18vwall.xls"
    )

    destination = directory / "diesel_history.xls"

    download_file(session, url, destination)

    workbook = xlrd.open_workbook(
        str(destination)
    )

    for name in ["Data 1", "Data 2"]:

        sheet = workbook.sheet_by_name(name)

        if sheet.nrows < 4 or sheet.ncols != 12:

            raise RuntimeError(
                f"Unexpected EIA worksheet schema: {name}"
            )

    return {
        "source": url,
        "worksheets": workbook.sheet_names(),
        "note": (
            "Complete source workbook retained. "
            "Apply historical year selection during processing."
        ),
    }


def acquire_bls(
        session, directory, start_year, end_year
):

    url = (
        "https://api.bls.gov/publicAPI/v1/"
        "timeseries/data/"
    )

    if end_year - start_year + 1 > 10:

        raise RuntimeError(
            "BLS public API supports ten years per request"
        )

    payload = {
        "seriesid": list(BLS_SERIES),
        "startyear": str(start_year),
        "endyear": str(end_year),
    }

    response = session.post(
        url,
        json=payload,
        timeout=120,
    )

    response.raise_for_status()

    data = response.json()

    if data.get("status") != "REQUEST_SUCCEEDED":

        raise RuntimeError(
            f"BLS failure: {data.get('message')}"
        )

    returned = data["Results"]["series"]

    if {
        item["seriesID"] for item in returned
    } != set(BLS_SERIES):

        raise RuntimeError("Incomplete BLS series response")

    inventory = []

    for item in returned:

        observations = pd.DataFrame(item["data"])

        if observations.empty:
            raise RuntimeError(
                f"Empty series: {item['seriesID']}"
            )

        monthly = observations.loc[
            observations["period"].isin(
                [f"M{i:02d}" for i in range(1, 13)]
            )
        ].copy()

        if monthly.empty:
            raise RuntimeError("No monthly observations")

        if monthly.duplicated(
                ["year", "period"]
        ).any():
            raise RuntimeError("Duplicate BLS periods")

        values = pd.to_numeric(
            monthly["value"],
            errors="coerce",
        )

        inventory.append({
            "series_id": item["seriesID"],
            "description": BLS_SERIES[item["seriesID"]],
            "records": len(monthly),
            "missing": int(values.isna().sum()),
        })

    (
            directory / "trucking_ppi.json"
    ).write_bytes(response.content)

    return {
        "source": url,
        "request": payload,
        "series": inventory,
        "messages": data.get("message", []),
    }


SOURCES = {
    "usda": (
        "usda",
        acquire_usda,
    ),
    "faf": (
        "faf",
        acquire_faf,
    ),
    "bts-border": (
        "bts/border-crossings",
        acquire_bts_border,
    ),
    "bts-transportation": (
        "bts/monthly-transportation",
        acquire_bts_transportation,
    ),
    "eia": (
        "eia/diesel",
        acquire_eia,
    ),
    "bls": (
        "bls/trucking-ppi",
        acquire_bls,
    ),
}


def main():

    parser = argparse.ArgumentParser(
        description="CHARRON freight market data acquisition"
    )

    parser.add_argument(
        "--source",
        choices=["all", *SOURCES],
        default="all",
    )

    parser.add_argument(
        "--start-year",
        type=int,
        default=DEFAULT_START_YEAR,
    )

    parser.add_argument(
        "--end-year",
        type=int,
        default=datetime.now(timezone.utc).year,
    )

    parser.add_argument(
        "--plan",
        action="store_true",
        help="Display acquisition plan without downloading",
    )

    args = parser.parse_args()

    if not (
            DEFAULT_START_YEAR
            <= args.start_year
            <= args.end_year
            <= datetime.now(timezone.utc).year
    ):
        parser.error("Invalid historical year range")

    selected = (
        list(SOURCES)
        if args.source == "all"
        else [args.source]
    )

    print("===== CHARRON FREIGHT MARKET ACQUISITION =====")

    print(f"Period: {args.start_year}-{args.end_year}")
    print(f"Sources: {', '.join(selected)}")

    if args.plan:

        for source in selected:

            relative_path, _ = SOURCES[source]

            print(f"{source}: {RAW / relative_path}")

        print("Plan only. No data downloaded.")

        return

    acquired_at = datetime.now(timezone.utc)

    release = acquired_at.strftime(
        "%Y%m%dT%H%M%S%fZ"
    )

    failures = []

    with download_usda.create_session() as session:

        for source in selected:

            relative_path, acquire = SOURCES[source]

            parent = RAW / relative_path

            staging = parent / f"{release}.partial"
            destination = parent / release

            print(f"\n===== {source.upper()} =====")

            staging.mkdir(
                parents=True,
                exist_ok=False,
            )

            try:

                details = acquire(
                    session,
                    staging,
                    args.start_year,
                    args.end_year,
                )

                manifest = {
                    "release": release,
                    "acquired_at": acquired_at.isoformat(),
                    "source_name": source,
                    "start_year": args.start_year,
                    "end_year": args.end_year,
                    **details,
                    "files": file_inventory(staging),
                }

                write_json(
                    staging / "manifest.json",
                    manifest,
                    )

                staging.rename(destination)

                print(f"Completed: {destination}")

            except Exception as error:

                failures.append(source)

                write_json(
                    staging / "failure.json",
                    {
                        "source": source,
                        "error": str(error),
                    },
                    )

                print(f"FAILED: {error}")

    print("\n===== ACQUISITION SUMMARY =====")

    print(f"Successful: {len(selected) - len(failures)}")
    print(f"Failed: {len(failures)}")

    if failures:

        print(f"Failed sources: {', '.join(failures)}")

        raise SystemExit(1)


if __name__ == "__main__":
    main()