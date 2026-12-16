#!/usr/bin/env python3

"""
Generate a deterministic synthetic Colorado logistics dataset.

All commercial identities, facilities, equipment and shipments
are synthetic.

US Census geographic reference locations provide geographic
anchors only.

The generator does not connect to a database, assign organization
ownership, generate routes or create movement records.
"""

import argparse
import csv
import hashlib
import random
import uuid

from collections import Counter
from datetime import date, datetime, time, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo


DATA_ROOT = Path.home() / "Desktop/Repos/charron-data"

DEFAULT_SOURCE = (
        DATA_ROOT
        / "census/processed/geographic_reference_locations.csv"
)

DEFAULT_OUTPUT = DATA_ROOT / "synthetic/colorado-distribution"

TIMEZONE = ZoneInfo("America/Denver")

DEFAULT_SEED = 2027

SHIPMENT_COUNT = 5000
PLANNING_DAYS = 90

NAMESPACE = uuid.uuid5(
    uuid.NAMESPACE_URL,
    "charron:synthetic:colorado-distribution:v1"
)


# ============================================================
# Distribution network
# ============================================================

REGIONS = {
    "DEN": {
        "hub": "Denver city",
        "customers": {
            "Denver city": 12,
            "Aurora city": 9,
            "Lakewood city": 5,
            "Arvada city": 4,
            "Westminster city": 4,
            "Thornton city": 4,
            "Centennial city": 4,
            "Littleton city": 3,
            "Englewood city": 2,
            "Castle Rock town": 2,
            "Grand Junction city": 1,
        },
    },
    "COS": {
        "hub": "Colorado Springs city",
        "customers": {
            "Colorado Springs city": 16,
            "Pueblo city": 8,
            "Fountain city": 3,
            "Monument town": 3,
        },
    },
    "FTC": {
        "hub": "Fort Collins city",
        "customers": {
            "Fort Collins city": 7,
            "Greeley city": 5,
            "Loveland city": 4,
            "Windsor town": 2,
            "Longmont city": 2,
        },
    },
}


# ============================================================
# Equipment profiles
#
# Dimensions: millimeters
# Weights: kilograms, converted to grams during generation
# ============================================================

EQUIPMENT_PROFILES = (
    {
        "category": "TRACTOR",
        "name": "Tractor",
        "count": 5,
        "exterior": (7000, 2500, 3900),
        "empty_kg": 8200,
        "gross_kg": 23000,
        "payload_kg": None,
        "cargo_space": None,
    },
    {
        "category": "TRAILER",
        "name": "Dry Van Trailer",
        "count": 5,
        "exterior": (16150, 2590, 4100),
        "empty_kg": 6500,
        "gross_kg": 30000,
        "payload_kg": 20000,
        "cargo_space": (16000, 2450, 2700),
    },
    {
        "category": "STRAIGHT_TRUCK",
        "name": "Box Truck",
        "count": 7,
        "exterior": (9000, 2500, 3650),
        "empty_kg": 7000,
        "gross_kg": 12000,
        "payload_kg": 5000,
        "cargo_space": (7300, 2400, 2500),
    },
    {
        "category": "CARGO_VAN",
        "name": "Cargo Van",
        "count": 3,
        "exterior": (6500, 2050, 2700),
        "empty_kg": 2600,
        "gross_kg": 3500,
        "payload_kg": 900,
        "cargo_space": (3500, 1750, 1800),
    },
)


# ============================================================
# Cargo profiles
#
# Each profile produces ten distinct catalog entries.
# ============================================================

CARGO_PROFILES = (
    {
        "name": "Packaged Retail Goods",
        "code": "RET",
        "unit": "CARTON",
        "dimensions": (600, 400, 400),
        "weight_kg": (8, 25),
    },
    {
        "name": "Office Supplies",
        "code": "OFF",
        "unit": "CARTON",
        "dimensions": (500, 400, 350),
        "weight_kg": (5, 20),
    },
    {
        "name": "Industrial Components",
        "code": "IND",
        "unit": "CRATE",
        "dimensions": (800, 600, 600),
        "weight_kg": (40, 120),
    },
    {
        "name": "Consumer Products",
        "code": "CON",
        "unit": "PALLET",
        "dimensions": (1200, 1000, 1100),
        "weight_kg": (120, 350),
    },
    {
        "name": "Commercial Supplies",
        "code": "COM",
        "unit": "PALLET",
        "dimensions": (1200, 1000, 1300),
        "weight_kg": (200, 450),
    },
)


# ============================================================
# Utility functions
# ============================================================

def record_id(entity, reference):

    return str(
        uuid.uuid5(
            NAMESPACE,
            f"{entity}:{reference}"
        )
    )


def grams(kilograms):

    if kilograms is None:
        return None

    return kilograms * 1000


def require(condition, message):

    if not condition:
        raise ValueError(message)


def timestamp(day, hour):

    return datetime.combine(
        day,
        time(hour),
        tzinfo=TIMEZONE
    ).isoformat()


def municipality_name(name):

    for suffix in (" city", " town", " CDP"):

        if name.endswith(suffix):
            return name[:-len(suffix)]

    return name


# ============================================================
# Geographic reference loading
# ============================================================

def load_geographic_references(source):

    required_names = set()

    for region in REGIONS.values():

        required_names.add(region["hub"])
        required_names.update(region["customers"])

    references = {}

    with source.open(
            encoding="utf-8",
            newline=""
    ) as stream:

        for row in csv.DictReader(stream):

            if row["country_code"] != "US":
                continue

            if row["state_province"] != "CO":
                continue

            if row["name"] not in required_names:
                continue

            name = row["name"]

            require(
                name not in references,
                f"Duplicate Colorado geographic reference: {name}"
            )

            uuid.UUID(row["id"])

            references[name] = row

    missing = required_names - references.keys()

    require(
        not missing,
        "Missing geographic references: "
        + ", ".join(sorted(missing))
    )

    return references


# ============================================================
# Operational locations
# ============================================================

def create_location(
        rng,
        reference,
        geographic_reference,
        name,
        location_type
):

    # Small synthetic offsets around the Census representative
    # point. These are not verified street addresses.

    latitude = round(
        float(geographic_reference["latitude"])
        + rng.uniform(-0.012, 0.012),
        6
    )

    longitude = round(
        float(geographic_reference["longitude"])
        + rng.uniform(-0.012, 0.012),
        6
    )

    return {
        "id": record_id("location", reference),
        "geographic_reference_id": geographic_reference["id"],
        "name": name,
        "location_type": location_type,
        "street_address": None,
        "city": municipality_name(
            geographic_reference["name"]
        ),
        "state_province": "CO",
        "country_code": "US",
        "latitude": latitude,
        "longitude": longitude,
        "coordinate_source": "SYNTHETIC",
    }


def generate_locations(rng, references):

    locations = []
    customers = []
    hubs = {}

    customer_number = 0

    for region_code, region in REGIONS.items():

        hub_reference = references[region["hub"]]

        hub = create_location(
            rng,
            f"HUB-{region_code}",
            hub_reference,
            f"Synthetic {region_code} Distribution Center",
            "DISTRIBUTION_CENTER"
        )

        locations.append(hub)

        hubs[region_code] = hub

        for city, count in region["customers"].items():

            for _ in range(count):

                customer_number += 1

                reference = f"CUST-{customer_number:04d}"

                location = create_location(
                    rng,
                    reference,
                    references[city],
                    f"Synthetic Customer {reference}",
                    "CUSTOMER_SITE"
                )

                locations.append(location)

                # Stable customer characteristics create
                # recurring demand rather than uniform noise.

                customers.append({
                    "location_id": location["id"],
                    "region": region_code,
                    "city": location["city"],
                    "demand_weight": rng.uniform(0.5, 2.0),
                    "preferred_weekday": rng.randrange(5),
                    "size": rng.choices(
                        ["SMALL", "MEDIUM", "LARGE"],
                        weights=[50, 35, 15],
                        k=1
                    )[0],
                    "preferred_window": rng.choice([
                        (9, 12),
                        (10, 14),
                        (12, 16),
                        (13, 17),
                    ]),
                })

    return locations, customers, hubs


# ============================================================
# Equipment
# ============================================================

def generate_equipment():

    equipment = []
    specifications = []
    cargo_spaces = []

    number = 0

    for profile in EQUIPMENT_PROFILES:

        for _ in range(profile["count"]):

            number += 1

            reference = f"EQ-{number:03d}"

            equipment_id = record_id(
                "equipment",
                reference
            )

            equipment.append({
                "id": equipment_id,
                "name": (
                    f"Synthetic {profile['name']} {reference}"
                ),
                "category": profile["category"],
                "vin": None,
            })

            length, width, height = profile["exterior"]

            specifications.append({
                "equipment_id": equipment_id,
                "length_mm": length,
                "width_mm": width,
                "height_mm": height,
                "weight_specifications_present": "true",
                "empty_weight_grams": grams(
                    profile["empty_kg"]
                ),
                "gross_weight_rating_grams": grams(
                    profile["gross_kg"]
                ),
                "rated_payload_capacity_grams": grams(
                    profile["payload_kg"]
                ),
            })

            if profile["cargo_space"] is None:
                continue

            length, width, height = profile["cargo_space"]

            cargo_spaces.append({
                "id": record_id(
                    "equipment-cargo-space",
                    reference
                ),
                "equipment_id": equipment_id,
                "name": "Primary Cargo Space",
                "space_type": "ENCLOSED",
                "usable_length_mm": length,
                "usable_width_mm": width,
                "usable_height_mm": height,
            })

    return equipment, specifications, cargo_spaces


# ============================================================
# Cargo catalog
# ============================================================

def cargo_handling(profile, index):

    # Illustrative synthetic specifications only.
    # These values are not manufacturer-certified capacities.
    #
    # Do not consume random numbers here. Existing shipment
    # demand and cargo weights must remain reproducible.

    profiles = {
        "RET": (
            "CARTON", "true", "false",
            "true", 60, "false", "ROTATABLE_UPRIGHT"
        ),
        "OFF": (
            "CARTON", "true", "false",
            "true", 40, "false", "ROTATABLE_UPRIGHT"
        ),
        "IND": (
            "CRATED", "true", "false",
            "true", 350, "false", "FIXED_UPRIGHT"
        ),
        "CON": (
            "PALLETIZED", "false", "true",
            "true", 500, "false", "ROTATABLE_UPRIGHT"
        ),
        "COM": (
            "PALLETIZED", "false", "true",
            "false", 0, "true", "FIXED_UPRIGHT"
        ),
    }

    (
        packaging,
        enclosed,
        palletized,
        stackable,
        supported_kg,
        floor_required,
        orientation,
    ) = profiles[profile["code"]]

    # Non-load-bearing cargo that may be placed above
    # explicitly approved supporting cargo.

    if index in (7, 8):

        stackable = "false"
        supported_kg = 0
        floor_required = "false"

    # Floor-required cargo with fixed orientation.

    if index == 9:

        stackable = "false"
        supported_kg = 0
        floor_required = "true"
        orientation = "FIXED_UPRIGHT"

    # Partially classified cargo retains known packaging,
    # but has no asserted handling permissions.

    if index == 10:

        stackable = None
        supported_kg = None
        floor_required = None
        orientation = "UNKNOWN"

    # Include fully unclassified cargo in the catalog.

    if profile["code"] == "OFF" and index == 10:

        packaging = "UNKNOWN"
        enclosed = None
        palletized = None

    return {
        "packaging_type": packaging,
        "packaging_enclosed": enclosed,
        "packaging_palletized": palletized,
        "stackable": stackable,
        "max_supported_weight_grams": grams(supported_kg),
        "floor_placement_required": floor_required,
        "orientation_policy": orientation,
    }


def generate_cargo(rng):

    cargo = []
    cargo_units = {}

    for profile in CARGO_PROFILES:

        for index in range(1, 11):

            reference = (
                f"{profile['code']}-{index:03d}"
            )

            cargo_id = record_id("cargo", reference)

            length, width, height = profile["dimensions"]

            minimum, maximum = profile["weight_kg"]

            weight = rng.randint(minimum, maximum)

            cargo.append({
                "id": cargo_id,
                "name": (
                    f"{profile['name']} {reference}"
                ),
                "reference": reference,
                "description": (
                    f"Synthetic {profile['unit'].lower()} "
                    f"of {profile['name'].lower()}"
                ),
                "weight_grams": grams(weight),
                "length_mm": length,
                "width_mm": width,
                "height_mm": height,
                **cargo_handling(profile, index),
            })

            cargo_units[cargo_id] = profile["unit"]

    return cargo, cargo_units


# ============================================================
# Shipment demand
# ============================================================

def assign_customer_cargo_preferences(
        rng,
        customers,
        cargo,
        cargo_units
):

    for customer in customers:

        size = customer["size"]

        if size == "SMALL":

            eligible = [
                item["id"]
                for item in cargo
                if cargo_units[item["id"]] == "CARTON"
            ]

        elif size == "MEDIUM":

            eligible = [
                item["id"]
                for item in cargo
                if cargo_units[item["id"]] != "PALLET"
            ]

        else:

            eligible = [
                item["id"]
                for item in cargo
            ]

        customer["cargo_preferences"] = rng.sample(
            eligible,
            8
        )


def quantity_for(rng, unit, customer_size):

    if unit == "PALLET":
        return rng.randint(1, 4)

    if unit == "CRATE":
        return rng.randint(1, 6)

    if customer_size == "LARGE":
        return rng.randint(6, 20)

    if customer_size == "MEDIUM":
        return rng.randint(3, 12)

    return rng.randint(1, 8)


def generate_shipments(
        rng,
        start_date,
        customers,
        hubs,
        cargo,
        cargo_units
):

    shipments = []
    shipment_cargo = []

    assign_customer_cargo_preferences(
        rng,
        customers,
        cargo,
        cargo_units
    )

    operating_days = [
        start_date + timedelta(days=offset)
        for offset in range(PLANNING_DAYS)
        if (
                start_date + timedelta(days=offset)
        ).weekday() < 5
    ]

    daily_count, remainder = divmod(
        SHIPMENT_COUNT,
        len(operating_days)
    )

    shipment_number = 0

    for day_index, day in enumerate(operating_days):

        demand_count = daily_count + (
            1 if day_index < remainder else 0
        )

        require(
            demand_count <= len(customers),
            "Daily demand exceeds available customers"
        )

        def customer_priority(customer):

            weight = customer["demand_weight"]

            if day.weekday() == customer["preferred_weekday"]:
                weight *= 2.0

            return rng.random() ** (1.0 / weight)

        selected = sorted(
            customers,
            key=customer_priority,
            reverse=True
        )[:demand_count]

        for customer in selected:

            shipment_number += 1

            reference = f"SHP-{shipment_number:06d}"

            shipment_id = record_id(
                "shipment",
                reference
            )

            window_start, window_end = (
                customer["preferred_window"]
            )

            # Western Colorado demand receives a later
            # delivery window because of longer distances.

            if customer["city"] == "Grand Junction":
                window_start, window_end = 13, 17

            shipments.append({
                "id": shipment_id,
                "reference": reference,
                "origin_location_id": hubs[
                    customer["region"]
                ]["id"],
                "destination_location_id": customer[
                    "location_id"
                ],
                "available_for_pickup_at": timestamp(
                    day, 6
                ),
                "delivery_window_start": timestamp(
                    day, window_start
                ),
                "delivery_window_end": timestamp(
                    day, window_end
                ),
                "status": "PENDING",
            })

            line_count = rng.choices(
                [1, 2, 3],
                weights=[45, 35, 20],
                k=1
            )[0]

            selected_cargo = rng.sample(
                customer["cargo_preferences"],
                line_count
            )

            for line_number, cargo_id in enumerate(
                    selected_cargo,
                    start=1
            ):

                shipment_cargo.append({
                    "id": record_id(
                        "shipment-cargo",
                        f"{reference}-{line_number}"
                    ),
                    "shipment_id": shipment_id,
                    "cargo_id": cargo_id,
                    "quantity": quantity_for(
                        rng,
                        cargo_units[cargo_id],
                        customer["size"]
                    ),
                })

    return shipments, shipment_cargo


# ============================================================
# Dataset validation
# ============================================================

def unique_ids(records, field="id"):

    identifiers = {
        record[field]
        for record in records
    }

    require(
        len(identifiers) == len(records),
        f"Duplicate identifiers detected in {field}"
    )

    for identifier in identifiers:
        uuid.UUID(identifier)

    return identifiers


def validate_dataset(dataset, references):

    locations = dataset["operational_locations"]
    equipment = dataset["equipment"]
    specifications = dataset["equipment_specifications"]
    cargo_spaces = dataset["equipment_cargo_spaces"]
    cargo = dataset["cargo"]
    shipments = dataset["shipments"]
    lines = dataset["shipment_cargo"]

    expected_counts = {
        "operational_locations": 103,
        "equipment": 20,
        "equipment_specifications": 20,
        "equipment_cargo_spaces": 15,
        "cargo": 50,
        "shipments": 5000,
    }

    for name, expected in expected_counts.items():

        require(
            len(dataset[name]) == expected,
            f"Unexpected record count: {name}"
        )

    require(
        5000 <= len(lines) <= 15000,
        "Unexpected shipment cargo count"
    )

    location_ids = unique_ids(locations)
    equipment_ids = unique_ids(equipment)
    cargo_ids = unique_ids(cargo)
    shipment_ids = unique_ids(shipments)

    unique_ids(lines)
    unique_ids(cargo_spaces)

    specification_ids = unique_ids(
        specifications,
        "equipment_id"
    )

    require(
        specification_ids == equipment_ids,
        "Equipment specification coverage mismatch"
    )

    reference_ids = {
        reference["id"]
        for reference in references.values()
    }

    location_types = {
        row["id"]: row["location_type"]
        for row in locations
    }

    for location in locations:

        require(
            location["geographic_reference_id"]
            in reference_ids,
            "Invalid geographic reference"
        )

        require(
            -90 <= location["latitude"] <= 90,
            "Invalid latitude"
        )

        require(
            -180 <= location["longitude"] <= 180,
            "Invalid longitude"
        )

    for specification in specifications:

        empty = specification["empty_weight_grams"]
        gross = specification["gross_weight_rating_grams"]
        payload = specification["rated_payload_capacity_grams"]

        require(
            0 <= empty <= gross,
            "Invalid equipment weight"
        )

        if payload is not None:

            require(
                0 <= payload <= gross - empty,
                "Invalid rated payload"
            )

    for space in cargo_spaces:

        require(
            space["equipment_id"] in equipment_ids,
            "Invalid cargo space equipment reference"
        )

        require(
            all(
                space[field] > 0
                for field in (
                    "usable_length_mm",
                    "usable_width_mm",
                    "usable_height_mm"
                )
            ),
            "Invalid cargo space dimensions"
        )

    for item in cargo:

        require(
            all(
                item[field] > 0
                for field in (
                    "weight_grams",
                    "length_mm",
                    "width_mm",
                    "height_mm"
                )
            ),
            "Invalid cargo specifications"
        )

        require(
            item["packaging_type"] in {
                "UNKNOWN",
                "UNPACKAGED",
                "PALLETIZED",
                "CRATED",
                "CARTON",
                "CONTAINERIZED",
                "DRUM",
                "BAGGED",
                "OTHER",
            },
            "Invalid cargo packaging type"
        )

        require(
            item["orientation_policy"] in {
                "UNKNOWN",
                "FIXED_UPRIGHT",
                "ROTATABLE_UPRIGHT",
            },
            "Invalid cargo orientation policy"
        )

        for field in (
                "packaging_enclosed",
                "packaging_palletized",
                "stackable",
                "floor_placement_required"
        ):

            require(
                item[field] in ("true", "false", None),
                f"Invalid cargo boolean: {field}"
            )

        capacity = item["max_supported_weight_grams"]

        if capacity is not None:

            require(
                capacity >= 0,
                "Negative cargo load-bearing capacity"
            )

            require(
                capacity == 0
                or item["stackable"] == "true",
                "Positive load-bearing capacity requires stackability"
            )

    for shipment in shipments:

        origin = shipment["origin_location_id"]
        destination = shipment["destination_location_id"]

        require(
            origin in location_ids
            and destination in location_ids,
            "Invalid shipment location"
        )

        require(
            origin != destination,
            "Identical shipment origin and destination"
        )

        require(
            location_types[origin]
            == "DISTRIBUTION_CENTER",
            "Invalid shipment origin type"
        )

        require(
            location_types[destination]
            == "CUSTOMER_SITE",
            "Invalid shipment destination type"
        )

        pickup = datetime.fromisoformat(
            shipment["available_for_pickup_at"]
        )

        start = datetime.fromisoformat(
            shipment["delivery_window_start"]
        )

        end = datetime.fromisoformat(
            shipment["delivery_window_end"]
        )

        require(
            pickup < start < end,
            "Invalid shipment delivery window"
        )

    line_counts = Counter()
    associations = set()

    for line in lines:

        require(
            line["shipment_id"] in shipment_ids,
            "Invalid shipment cargo parent"
        )

        require(
            line["cargo_id"] in cargo_ids,
            "Invalid cargo catalog reference"
        )

        require(
            line["quantity"] > 0,
            "Invalid shipment cargo quantity"
        )

        association = (
            line["shipment_id"],
            line["cargo_id"]
        )

        require(
            association not in associations,
            "Duplicate cargo type within shipment"
        )

        associations.add(association)

        line_counts[line["shipment_id"]] += 1

    require(
        set(line_counts) == shipment_ids,
        "Shipment without cargo detected"
    )

    require(
        all(
            1 <= count <= 3
            for count in line_counts.values()
        ),
        "Invalid shipment composition"
    )

    print("Dataset validation passed.")


# ============================================================
# Dataset output
# ============================================================

def write_dataset(dataset, output):

    output.mkdir(
        parents=True,
        exist_ok=True
    )

    total_records = 0
    total_bytes = 0

    for name, records in dataset.items():

        path = output / f"{name}.csv"

        with path.open(
                "w",
                encoding="utf-8",
                newline=""
        ) as stream:

            writer = csv.DictWriter(
                stream,
                fieldnames=list(records[0].keys()),
                lineterminator="\n"
            )

            writer.writeheader()
            writer.writerows(records)

        size = path.stat().st_size

        checksum = hashlib.sha256(
            path.read_bytes()
        ).hexdigest()

        total_records += len(records)
        total_bytes += size

        print(
            f"{name}: "
            f"{len(records):,} records, "
            f"{size:,} bytes"
        )

        print(f"  SHA256: {checksum}")

    print(f"\nTotal records: {total_records:,}")

    print(
        f"Total CSV storage: "
        f"{total_bytes / (1024 * 1024):.2f} MiB"
    )

    print(f"Output directory: {output}")


# ============================================================
# Main
# ============================================================

def main():

    parser = argparse.ArgumentParser(
        description=(
            "Generate synthetic Colorado logistics demand."
        )
    )

    parser.add_argument(
        "--source",
        type=Path,
        default=DEFAULT_SOURCE
    )

    parser.add_argument(
        "--output",
        type=Path,
        default=DEFAULT_OUTPUT
    )

    parser.add_argument(
        "--seed",
        type=int,
        default=DEFAULT_SEED
    )

    parser.add_argument(
        "--start-date",
        type=date.fromisoformat,
        required=True
    )

    args = parser.parse_args()

    rng = random.Random(args.seed)

    print("CHARRON synthetic logistics generation")
    print(f"Seed: {args.seed}")
    print(f"Start date: {args.start_date}")
    print(f"Planning horizon: {PLANNING_DAYS} days")
    print()

    references = load_geographic_references(
        args.source
    )

    locations, customers, hubs = generate_locations(
        rng,
        references
    )

    equipment, specifications, cargo_spaces = (
        generate_equipment()
    )

    cargo, cargo_units = generate_cargo(rng)

    shipments, shipment_cargo = generate_shipments(
        rng,
        args.start_date,
        customers,
        hubs,
        cargo,
        cargo_units
    )

    dataset = {
        "operational_locations": locations,
        "equipment": equipment,
        "equipment_specifications": specifications,
        "equipment_cargo_spaces": cargo_spaces,
        "cargo": cargo,
        "shipments": shipments,
        "shipment_cargo": shipment_cargo,
    }

    validate_dataset(dataset, references)

    write_dataset(dataset, args.output)

    print("\nSynthetic logistics generation completed.")


if __name__ == "__main__":
    main()