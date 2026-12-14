#!/usr/bin/env python3

import csv
import math
import re
import uuid

from pathlib import Path
from collections import Counter


SOURCE_SYSTEM = "US_CENSUS_GAZETTEER_2026"

DATA_ROOT = (
        Path.home()
        / "Desktop/Repos/charron-data/census"
)

SOURCE = (
        DATA_ROOT
        / "raw/2026_Gaz_place_national.txt"
)

OUTPUT = (
        DATA_ROOT
        / "processed/geographic_reference_locations.csv"
)

FIELDS = [
    "id",
    "name",
    "country_code",
    "state_province",
    "latitude",
    "longitude",
    "source_system",
    "source_reference",
]


def main():

    if not SOURCE.is_file():
        raise SystemExit(f"Missing source: {SOURCE}")

    records = []
    identifiers = set()
    counts = Counter()

    with SOURCE.open(encoding="utf-8-sig") as source:

        header = source.readline()
        delimiter = "|" if "|" in header else "\t"

        source.seek(0)

        reader = csv.DictReader(
            source,
            delimiter=delimiter
        )

        reader.fieldnames = [
            field.strip()
            for field in reader.fieldnames
        ]

        required = {
            "USPS",
            "GEOID",
            "NAME",
            "INTPTLAT",
            "INTPTLONG",
        }

        if not required.issubset(reader.fieldnames):
            raise ValueError("Required source fields missing")

        for row in reader:

            geoid = row["GEOID"].strip()
            state = row["USPS"].strip()
            name = row["NAME"].strip()

            latitude = float(row["INTPTLAT"])
            longitude = float(row["INTPTLONG"])

            if not re.fullmatch(r"[0-9]{7}", geoid):
                raise ValueError(f"Invalid GEOID: {geoid}")

            if geoid in identifiers:
                raise ValueError(f"Duplicate GEOID: {geoid}")

            if not re.fullmatch(r"[A-Z]{2}", state):
                raise ValueError(f"Invalid state code: {state}")

            if not name or len(name) > 255:
                raise ValueError(f"Invalid name: {name}")

            if not math.isfinite(latitude) or not -90 <= latitude <= 90:
                raise ValueError(f"Invalid latitude: {geoid}")

            if not math.isfinite(longitude) or not -180 <= longitude <= 180:
                raise ValueError(f"Invalid longitude: {geoid}")

            identifier = uuid.uuid5(
                uuid.NAMESPACE_URL,
                f"charron:geographic-reference:{SOURCE_SYSTEM}:{geoid}"
            )

            # Preserve Puerto Rico's distinct geographic country code.
            country = "PR" if state == "PR" else "US"

            records.append({
                "id": str(identifier),
                "name": name,
                "country_code": country,
                "state_province": state,
                "latitude": latitude,
                "longitude": longitude,
                "source_system": SOURCE_SYSTEM,
                "source_reference": geoid,
            })

            identifiers.add(geoid)
            counts[state] += 1

    if not records:
        raise ValueError("No geographic references produced")

    records.sort(
        key=lambda record: record["source_reference"]
    )

    OUTPUT.parent.mkdir(
        parents=True,
        exist_ok=True
    )

    with OUTPUT.open(
            "w",
            encoding="utf-8",
            newline=""
    ) as destination:

        writer = csv.DictWriter(
            destination,
            fieldnames=FIELDS,
            lineterminator="\n"
        )

        writer.writeheader()
        writer.writerows(records)

    print("Geographic reference preparation complete.")
    print(f"Source: {SOURCE}")
    print(f"Output: {OUTPUT}")
    print(f"Total records: {len(records):,}")
    print(f"Unique identifiers: {len(identifiers):,}")
    print(f"Colorado records: {counts['CO']:,}")
    print(f"Geographic jurisdictions: {len(counts)}")
    print(f"Output size: {OUTPUT.stat().st_size:,} bytes")


if __name__ == "__main__":
    main()