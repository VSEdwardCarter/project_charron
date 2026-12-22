import calendar
import math
import re

from datetime import date, datetime
from decimal import Decimal, InvalidOperation

from openpyxl import load_workbook


CONTRACT_VERSION = "1.1.0"

FUEL_SERIES = {
    "MGRARUS": {
        "fuel_type": "regular_gasoline",
        "observation_series_id":
            "EMM_EPMR_PTE_NUS_DPG",
        "label_prefix": "Gasoline Regular Grade",
    },

    "DSRTUUS": {
        "fuel_type": "diesel",
        "observation_series_id":
            "EMD_EPD2D_PTE_NUS_DPG",
        "label_prefix": "On-highway Diesel Fuel",
    },
}


def require(condition, message):

    if not condition:
        raise RuntimeError(message)


def text(value):

    return (
        str(value).strip()
        if value is not None
        else ""
    )


def parse_month(value):

    if isinstance(value, float) and value.is_integer():

        value = int(value)

    value = str(value)

    require(
        re.fullmatch(r"\d{6}", value),
        "Invalid STEO monthly period",
    )

    return datetime.strptime(
        value,
        "%Y%m",
    ).date()


def next_month(period):

    if period.month == 12:

        return date(period.year + 1, 1, 1)

    return date(
        period.year,
        period.month + 1,
        1,
    )


def find_fuel_rows(sheet):

    rows = {}

    observed_series = set()

    unit_section = None
    price_section = None

    for row_number in range(1, sheet.max_row + 1):

        code = text(
            sheet.cell(row_number, 1).value
        )

        label = text(
            sheet.cell(row_number, 2).value
        )

        if not code:

            if label.startswith("U.S. Liquid Fuels"):

                unit_section = label

                price_section = None

            elif label == "Retail Prices Including Taxes":

                price_section = label

            elif label.startswith(
                (
                    "Refiner Prices",
                    "Natural Gas",
                    "U.S. Electricity",
                )
            ):

                price_section = None

        canonical_code = code.removesuffix("_$")

        if canonical_code not in FUEL_SERIES:

            continue

        require(
            canonical_code not in observed_series,
            f"Duplicate STEO series: {code}",
        )

        require(
            label.startswith(
                FUEL_SERIES[canonical_code]["label_prefix"]
            ),
            f"Unexpected fuel series description: {code}",
        )

        expected_unit_section = (
            "U.S. Liquid Fuels (dollars per gallon)"
            if code.endswith("_$")
            else "U.S. Liquid Fuels (cents per gallon)"
        )

        require(
            unit_section == expected_unit_section,
            f"Unexpected fuel series unit: {code}",
        )

        require(
            price_section
            == "Retail Prices Including Taxes",
            f"Unexpected fuel pricing section: {code}",
        )

        rows[code] = row_number

        observed_series.add(canonical_code)

    require(
        observed_series == set(FUEL_SERIES),
        "Missing required STEO retail fuel series",
    )

    return rows


def read_periods(
    dates_sheet,
    price_sheet,
    last_historical,
):

    require(
        text(dates_sheet["B11"].value)
        == "AAAA_DATEX or AAAA_YEAR",
        "Unexpected STEO monthly header",
    )

    require(
        text(dates_sheet["B13"].value)
        == "Historical",
        "Unexpected STEO historical flag header",
    )

    periods = []

    previous = None
    active_year = None

    for column in range(
        3,
        price_sheet.max_column + 1,
    ):

        raw_period = dates_sheet.cell(
            11,
            column,
        ).value

        if raw_period is None:

            continue

        period = parse_month(raw_period)

        if previous is not None:

            require(
                period == next_month(previous),
                "Noncontiguous STEO monthly periods",
            )

        previous = period

        year_value = price_sheet.cell(
            3,
            column,
        ).value

        if year_value is not None:

            active_year = int(year_value)

        month_label = text(
            price_sheet.cell(
                4,
                column,
            ).value
        )

        require(
            active_year == period.year
            and month_label.lower()
            == calendar.month_abbr[period.month].lower(),
            "STEO date and price table alignment mismatch",
        )

        historical = dates_sheet.cell(
            13,
            column,
        ).value

        require(
            historical in (0, 1),
            "Invalid STEO historical indicator",
        )

        require(
            bool(historical)
            == (period <= last_historical),
            "STEO historical boundary mismatch",
        )

        periods.append({
            "column": column,
            "period": period,
            "historical": bool(historical),
        })

    require(
        bool(periods),
        "No monthly STEO periods found",
    )

    return periods


def normalize_price(value, source_unit):

    require(
        source_unit in {
            "cents_per_gallon",
            "usd_per_gallon",
        },
        "Unsupported STEO fuel price unit",
    )

    if value is None or text(value) in {"", "-"}:

        return None, None, None

    require(
        not isinstance(value, bool),
        "Invalid STEO fuel price",
    )

    try:

        original = Decimal(str(value))

    except (InvalidOperation, ValueError):

        raise RuntimeError(
            "Non-numeric STEO fuel price"
        ) from None

    require(
        original.is_finite() and original > 0,
        "Invalid STEO fuel price",
    )

    if source_unit == "cents_per_gallon":

        cents = original
        dollars = original / Decimal("100")

    else:

        dollars = original
        cents = original * Decimal("100")

    converted = (
        float(original),
        float(cents),
        float(dollars),
    )

    require(
        all(math.isfinite(value) for value in converted),
        "Invalid converted STEO fuel price",
    )

    return converted


def read_workbook(source):

    workbook = load_workbook(
        source,
        data_only=True,
    )

    try:

        require(
            {"Dates", "2tab"}.issubset(
                workbook.sheetnames
            ),
            "Required STEO worksheets are missing",
        )

        dates_sheet = workbook["Dates"]
        price_sheet = workbook["2tab"]

        require(
            text(dates_sheet["A1"].value)
            == "Forecast Month -",
            "Unexpected STEO forecast month label",
        )

        require(
            text(dates_sheet["A7"].value)
            == "Last Historical Month---",
            "Unexpected STEO historical month label",
        )

        issue_month = datetime.strptime(
            text(dates_sheet["D1"].value),
            "%B %Y",
        ).date()

        last_historical = parse_month(
            dates_sheet["D7"].value
        )

        require(
            last_historical < issue_month,
            "STEO historical month exceeds forecast boundary",
        )

        periods = read_periods(
            dates_sheet,
            price_sheet,
            last_historical,
        )

        fuel_rows = find_fuel_rows(price_sheet)

        forecasts = []

        for entry in periods:

            if entry["historical"]:

                continue

            target = entry["period"]

            require(
                target >= issue_month,
                "Forecast target precedes STEO issue month",
            )

            for code, row_number in sorted(
                fuel_rows.items()
            ):

                cell = price_sheet.cell(
                    row_number,
                    entry["column"],
                )

                canonical_code = code.removesuffix("_$")

                source_unit = (
                    "usd_per_gallon"
                    if code.endswith("_$")
                    else "cents_per_gallon"
                )

                original, cents, dollars = normalize_price(
                    cell.value,
                    source_unit,
                )

                forecasts.append({
                    "issue_month":
                        issue_month.isoformat(),

                    "target_month":
                        target.isoformat(),

                    "forecast_type": (
                        "nowcast"
                        if target == issue_month
                        else "future_month"
                    ),

                    "source_series_id": code,

                    "observation_series_id":
                        FUEL_SERIES[canonical_code][
                            "observation_series_id"
                        ],

                    "fuel_type":
                        FUEL_SERIES[canonical_code]["fuel_type"],

                    "geographic_scope": "US",

                    "source_price_value":
                        original,

                    "source_price_unit":
                        source_unit,

                    "source_price_cents_per_gallon":
                        cents,

                    "forecast_usd_per_gallon":
                        dollars,

                    "source_sheet": price_sheet.title,

                    "source_cell": cell.coordinate,

                    "historical_flag": 0,

                    "quality_flags": (
                        ["MISSING_FUEL_FORECAST"]
                        if dollars is None
                        else []
                    ),
                })

        require(
            bool(forecasts),
            "No STEO fuel forecasts were extracted",
        )

        keys = {
            (
                row["issue_month"],
                row["target_month"],
                row["source_series_id"],
            )
            for row in forecasts
        }

        require(
            len(keys) == len(forecasts),
            "Duplicate STEO forecast observations",
        )

        completion = text(
            dates_sheet["D2"].value
        ) or None

        return {
            "contract_version": CONTRACT_VERSION,
            "issue_month": issue_month.isoformat(),
            "last_historical_month":
                last_historical.isoformat(),
            "modeling_completion": completion,
            "forecasts": forecasts,
        }

    finally:

        workbook.close()
