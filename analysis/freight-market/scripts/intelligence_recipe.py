from __future__ import annotations

import hashlib
import json

from dataclasses import asdict, dataclass
from types import MappingProxyType


RECIPE_CONTRACT_VERSION = "1.0.0"


ASSESSMENT_METHODOLOGIES = MappingProxyType({
    "agricultural_volume": "1.0.0",
    "agricultural_rates": "1.0.0",
    "structural_freight": "1.0.0",
    "international_gateways": "1.0.0",
    "cross_border": "1.0.0",
    "market_indicators": "1.0.0",
    "agricultural_evidence": "1.0.1",
    "cross_border_agriculture": "1.0.0",
    "directional_freight": "1.0.0",
    "market_pressure": "1.0.0",
    "seasonal_reliability": "1.0.0",
})


BASELINE_ASSESSMENTS = frozenset({
    "agricultural_volume",
    "cross_border",
    "agricultural_evidence",
    "cross_border_agriculture",
    "seasonal_reliability",
})


def require(condition, message):

    if not condition:
        raise ValueError(message)


@dataclass(frozen=True)
class IntelligenceRecipe:

    historical_start_year: int

    recent_start_year: int
    baseline_end_year: int

    price_reference_year: int

    market_through_year: int
    market_through_month: int

    structural_recent_start_year: int
    structural_recent_end_year: int

    structural_reference_dataset: str
    structural_benchmark_dataset: str
    structural_benchmark_year: int

    minimum_baseline_years: int = 3

    def __post_init__(self):

        year_fields = (
            self.historical_start_year,
            self.recent_start_year,
            self.baseline_end_year,
            self.price_reference_year,
            self.market_through_year,
            self.structural_recent_start_year,
            self.structural_recent_end_year,
            self.structural_benchmark_year,
        )

        require(
            all(
                type(year) is int
                and 1900 <= year <= 9999
                for year in year_fields
            ),
            "Recipe years must be valid integers.",
        )

        require(
            type(self.market_through_month) is int
            and 1 <= self.market_through_month <= 12,
            "Market cutoff month must be between 1 and 12.",
        )

        require(
            type(self.minimum_baseline_years) is int
            and self.minimum_baseline_years >= 3,
            "At least three baseline years are required.",
        )

        require(
            self.historical_start_year
            <= self.recent_start_year
            <= self.baseline_end_year,
            "Invalid agricultural baseline period.",
        )

        require(
            self.baseline_years
            >= self.minimum_baseline_years,
            "Insufficient configured baseline years.",
        )

        require(
            (
                self.market_through_year,
                self.market_through_month,
            )
            >= (
                self.baseline_end_year,
                12,
            ),
            "Market cutoff cannot precede "
            "the completed seasonal baseline.",
        )

        require(
            self.historical_start_year
            <= self.price_reference_year
            <= self.baseline_end_year,
            "Price reference year must fall "
            "within the historical baseline.",
        )

        require(
            self.historical_start_year
            <= self.structural_recent_start_year
            <= self.structural_recent_end_year
            <= self.market_through_year,
            "Invalid structural freight comparison period.",
        )

        require(
            self.historical_start_year
            <= self.structural_benchmark_year
            <= self.market_through_year,
            "Invalid structural benchmark year.",
        )

        require(
            self.structural_reference_dataset
            in {"FAF5", "FAF6"},
            "Unsupported structural reference dataset.",
        )

        require(
            self.structural_benchmark_dataset
            in {"FAF5", "FAF6"},
            "Unsupported structural benchmark dataset.",
        )

        require(
            self.structural_reference_dataset
            != self.structural_benchmark_dataset,
            "Reference and benchmark datasets "
            "must remain distinct.",
        )

    @property
    def name(self):

        return (
            f"freight-intelligence-"
            f"{self.recent_start_year}-"
            f"{self.baseline_end_year}"
        )

    @property
    def baseline_years(self):

        return (
            self.baseline_end_year
            - self.recent_start_year
            + 1
        )

    @property
    def baseline_label(self):

        return (
            f"recent-{self.recent_start_year}"
            f"-{self.baseline_end_year}"
        )

    @property
    def market_cutoff(self):

        return (
            f"{self.market_through_year}"
            f"-{self.market_through_month:02d}"
        )

    def methodology(self, assessment):

        require(
            assessment in ASSESSMENT_METHODOLOGIES,
            f"Unknown assessment: {assessment}",
        )

        return ASSESSMENT_METHODOLOGIES[
            assessment
        ]

    def assessment_version(self, assessment):

        methodology = self.methodology(
            assessment
        )

        version = f"v{methodology}"

        if assessment in BASELINE_ASSESSMENTS:

            return (
                f"{self.baseline_label}"
                f"-{version}"
            )

        if assessment == "market_pressure":

            return (
                f"{self.baseline_label}"
                f"-through-{self.market_cutoff}"
                f"-{version}"
            )

        if assessment == "market_indicators":

            return (
                f"reference-{self.price_reference_year}"
                f"-{version}"
            )

        return version

    def assessment_versions(self):

        return {
            assessment: self.assessment_version(
                assessment
            )
            for assessment in (
                ASSESSMENT_METHODOLOGIES
            )
        }

    def snapshot(self):

        return {
            "recipe_contract_version": (
                RECIPE_CONTRACT_VERSION
            ),
            "name": self.name,
            "configuration": asdict(self),
            "assessment_methodologies": dict(
                ASSESSMENT_METHODOLOGIES
            ),
            "assessment_versions": (
                self.assessment_versions()
            ),
        }

    def fingerprint(self):

        payload = json.dumps(
            self.snapshot(),
            sort_keys=True,
            separators=(",", ":"),
            ensure_ascii=False,
            allow_nan=False,
        ).encode("utf-8")

        return hashlib.sha256(
            payload
        ).hexdigest()


DEFAULT_RECIPE = IntelligenceRecipe(
    historical_start_year=2020,

    recent_start_year=2023,
    baseline_end_year=2025,

    price_reference_year=2023,

    market_through_year=2026,
    market_through_month=11,

    structural_recent_start_year=2023,
    structural_recent_end_year=2024,

    structural_reference_dataset="FAF5",
    structural_benchmark_dataset="FAF6",
    structural_benchmark_year=2022,

    minimum_baseline_years=3,
)


def main():

    recipe = DEFAULT_RECIPE

    print("===== CHARRON INTELLIGENCE RECIPE =====")

    print(
        f"Recipe contract: "
        f"{RECIPE_CONTRACT_VERSION}"
    )

    print(f"Recipe: {recipe.name}")

    print(
        f"Fingerprint: "
        f"{recipe.fingerprint()}"
    )

    print("\n===== PROCESSING CONFIGURATION =====")

    for name, value in asdict(recipe).items():

        print(
            f"{name:40s} {value}"
        )

    print("\n===== SELECTED ASSESSMENT VERSIONS =====")

    for name, version in (
        recipe.assessment_versions().items()
    ):

        print(
            f"{name:30s} {version}"
        )

    print(
        "\n===== INTELLIGENCE RECIPE "
        "VALIDATION COMPLETE ====="
    )


if __name__ == "__main__":
    main()
