import argparse
import re

from datetime import date, datetime
from html.parser import HTMLParser
from pathlib import PurePosixPath
from urllib.parse import urljoin, urlsplit

import requests

from steo_fuel_workbook import next_month


ARCHIVE_INDEX_URL = (
    "https://www.eia.gov/outlooks/steo/outlook.php"
)

CONTRACT_VERSION = "1.0.0"

WORKBOOK_PATTERN = re.compile(
    r"((?:jan|feb|mar|apr|may|jun|jul|aug|"
    r"sep|oct|nov|dec)\d{2})_base\.xlsx$",
    re.IGNORECASE,
)

DATE_PATTERN = re.compile(
    r"\b\d{1,2}/\d{1,2}/\d{4}\b"
)


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def parse_issue_month(value):

    require(
        re.fullmatch(r"\d{4}-\d{2}", value),
        "Month must use YYYY-MM format",
    )

    return date.fromisoformat(
        value + "-01"
    )


class ArchiveTableParser(HTMLParser):

    def __init__(self):

        super().__init__(convert_charrefs=True)

        self.active_rows = []
        self.rows = []

    def handle_starttag(self, tag, attrs):

        if tag == "tr":

            self.active_rows.append({
                "text": [],
                "links": [],
            })

        elif tag == "a" and self.active_rows:

            href = dict(attrs).get("href")

            if href:

                self.active_rows[-1]["links"].append(
                    href
                )

    def handle_data(self, data):

        if self.active_rows:

            cleaned = " ".join(
                data.split()
            )

            if cleaned:

                self.active_rows[-1]["text"].append(
                    cleaned
                )

    def handle_endtag(self, tag):

        if tag == "tr" and self.active_rows:

            self.rows.append(
                self.active_rows.pop()
            )


def parse_archive_index(html, start, end):

    require(
        start.day == 1
        and end.day == 1
        and start <= end,
        "Invalid archive issue month range",
    )

    parser = ArchiveTableParser()

    parser.feed(html)
    parser.close()

    releases = {}

    for row in parser.rows:

        row_text = " ".join(row["text"])

        for href in set(row["links"]):

            url = urljoin(
                ARCHIVE_INDEX_URL,
                href,
            )

            parsed = urlsplit(url)

            filename = PurePosixPath(
                parsed.path
            ).name

            match = WORKBOOK_PATTERN.fullmatch(
                filename
            )

            if match is None:

                continue

            issue_month = datetime.strptime(
                match.group(1),
                "%b%y",
            ).date()

            if not start <= issue_month <= end:

                continue

            require(
                parsed.scheme == "https"
                and parsed.hostname in {
                    "www.eia.gov",
                    "eia.gov",
                }
                and parsed.path.startswith(
                    "/outlooks/steo/archives/"
                ),
                "Unexpected STEO workbook source URL",
            )

            dates = set(
                DATE_PATTERN.findall(row_text)
            )

            require(
                len(dates) == 1,
                f"Ambiguous release date: {filename}",
            )

            release_date = datetime.strptime(
                dates.pop(),
                "%m/%d/%Y",
            ).date()

            require(
                release_date.replace(day=1)
                == issue_month,
                f"Release month mismatch: {filename}",
            )

            record = {
                "issue_month": issue_month.isoformat(),
                "release_date": release_date.isoformat(),
                "filename": filename,
                "source_uri": url,
            }

            existing = releases.get(issue_month)

            require(
                existing is None or existing == record,
                f"Conflicting STEO archive release: {issue_month}",
            )

            releases[issue_month] = record

    expected = []

    current = start

    while current <= end:

        expected.append(current)

        current = next_month(current)

    missing = [
        period.isoformat()
        for period in expected
        if period not in releases
    ]

    require(
        not missing,
        f"Missing STEO archive releases: {missing}",
    )

    return [
        releases[period]
        for period in expected
    ]


def fetch_archive_index(session, start, end):

    try:

        response = session.get(
            ARCHIVE_INDEX_URL,
            timeout=(30, 90),
            allow_redirects=False,
        )

    except requests.RequestException as exc:

        raise RuntimeError(
            f"STEO archive request failed: "
            f"{type(exc).__name__}"
        ) from None

    require(
        response.status_code == 200,
        f"STEO archive HTTP status: {response.status_code}",
    )

    return parse_archive_index(
        response.text,
        start,
        end,
    )


def main():

    parser = argparse.ArgumentParser(
        description=(
            "Discover historical STEO forecast releases"
        ),
    )

    parser.add_argument(
        "--start",
        type=parse_issue_month,
        required=True,
    )

    parser.add_argument(
        "--end",
        type=parse_issue_month,
        required=True,
    )

    args = parser.parse_args()

    with requests.Session() as session:

        releases = fetch_archive_index(
            session,
            args.start,
            args.end,
        )

    print("===== STEO ARCHIVE RELEASE INVENTORY =====")

    for record in releases:

        print(
            f'{record["issue_month"]} | '
            f'{record["release_date"]} | '
            f'{record["filename"]}'
        )

    print(f"\nTotal releases: {len(releases)}")

    print("\n===== STEO ARCHIVE INDEX VALIDATION PASSED =====")


if __name__ == "__main__":
    main()
