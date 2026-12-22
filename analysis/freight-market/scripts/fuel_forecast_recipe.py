import json

from dataclasses import asdict, dataclass
from datetime import date

from source_catalog import fingerprint


RECIPE_CONTRACT_VERSION = "1.0.0"

METHODOLOGY_VERSION = "1.0.0"


def require(condition, message):

    if not condition:
        raise ValueError(message)


@dataclass(frozen=True)
class FuelForecastRecipe:

    development_start: date
    development_end: date

    calibration_start: date
    calibration_end: date

    evaluation_start: date
    evaluation_end: date

    observation_cutoff: date

    horizons_weeks: tuple[int, ...] = (1, 4, 12, 26)

    moving_average_windows: tuple[int, ...] = (4, 12)

    smoothing_alphas: tuple[float, ...] = (0.2, 0.5)

    seasonal_period_weeks: int = 52

    minimum_history_weeks: int = 104

    nominal_interval_coverage: float = 0.90

    minimum_calibration_observations: int = 30

    primary_selection_metric: str = "mae"

    def __post_init__(self):

        dates = (
            self.development_start,
            self.development_end,
            self.calibration_start,
            self.calibration_end,
            self.evaluation_start,
            self.evaluation_end,
            self.observation_cutoff,
        )

        require(
            all(type(value) is date for value in dates),
            "Recipe dates must be date objects",
        )

        require(
            all(value.weekday() == 0 for value in dates),
            "Recipe dates must align to weekly Mondays",
        )

        require(
            self.development_start
            <= self.development_end
            < self.calibration_start
            <= self.calibration_end
            < self.evaluation_start
            <= self.evaluation_end
            <= self.observation_cutoff,
            "Invalid temporal evaluation partition",
        )

        require(
            bool(self.horizons_weeks)
            and all(
                type(value) is int and value > 0
                for value in self.horizons_weeks
            ),
            "Invalid forecast horizons",
        )

        require(
            tuple(sorted(set(self.horizons_weeks)))
            == self.horizons_weeks,
            "Forecast horizons must be unique and ordered",
        )

        require(
            bool(self.moving_average_windows)
            and all(
                type(value) is int and value > 0
                for value in self.moving_average_windows
            ),
            "Invalid moving average windows",
        )

        require(
            tuple(sorted(set(self.moving_average_windows)))
            == self.moving_average_windows,
            "Moving average windows must be unique and ordered",
        )

        require(
            bool(self.smoothing_alphas)
            and all(
                0 < alpha <= 1
                for alpha in self.smoothing_alphas
            ),
            "Invalid exponential smoothing parameters",
        )

        require(
            tuple(sorted(set(self.smoothing_alphas)))
            == self.smoothing_alphas,
            "Smoothing parameters must be unique and ordered",
        )

        require(
            type(self.seasonal_period_weeks) is int
            and self.seasonal_period_weeks > 0,
            "Invalid seasonal period",
        )

        require(
            max(self.horizons_weeks)
            <= self.seasonal_period_weeks,
            "Forecast horizon exceeds seasonal reference period",
        )

        require(
            type(self.minimum_history_weeks) is int
            and self.minimum_history_weeks >= max(
                self.seasonal_period_weeks,
                *self.moving_average_windows,
            ),
            "Insufficient minimum historical context",
        )

        require(
            0 < self.nominal_interval_coverage < 1,
            "Invalid nominal prediction interval coverage",
        )

        require(
            type(self.minimum_calibration_observations) is int
            and self.minimum_calibration_observations >= 30,
            "Insufficient calibration observation requirement",
        )

        require(
            self.primary_selection_metric == "mae",
            "Unsupported primary model selection metric",
        )

    def periods(self):

        return {
            "development": (
                self.development_start,
                self.development_end,
            ),
            "calibration": (
                self.calibration_start,
                self.calibration_end,
            ),
            "evaluation": (
                self.evaluation_start,
                self.evaluation_end,
            ),
        }

    def models(self):

        models = [
            {
                "model_id": "naive",
                "method": "last_observation",
            }
        ]

        for window in self.moving_average_windows:

            models.append({
                "model_id": f"moving_average_{window}",
                "method": "moving_average",
                "window_weeks": window,
            })

        for alpha in self.smoothing_alphas:

            models.append({
                "model_id": (
                    f"exponential_smoothing_{alpha:g}"
                ),
                "method": "exponential_smoothing",
                "alpha": alpha,
            })

        models.append({
            "model_id": (
                f"seasonal_naive_{self.seasonal_period_weeks}"
            ),
            "method": "seasonal_naive",
            "seasonal_period_weeks":
                self.seasonal_period_weeks,
        })

        return models

    def snapshot(self):

        configuration = {
            name: (
                value.isoformat()
                if isinstance(value, date)
                else value
            )
            for name, value in asdict(self).items()
        }

        return {
            "recipe_contract_version":
                RECIPE_CONTRACT_VERSION,

            "methodology_version":
                METHODOLOGY_VERSION,

            "configuration": configuration,

            "models": self.models(),

            "validation_policy": {
                "method": "rolling_origin",
                "temporal_partition":
                    "origin_and_target_within_same_partition",
                "comparison_cohort":
                    "common_eligible_observations",
                "missing_actuals": "exclude_from_scoring",
                "missing_history":
                    "model_specific_causal_handling",
                "model_selection":
                    "development_period_only",
                "selection_tiebreakers": [
                    "rmse",
                    "model_id",
                ],
                "uncertainty_calibration":
                    "calibration_period_only",
                "final_evaluation":
                    "held_out_evaluation_period_only",
                "historical_vintage_status":
                    "retrospective_snapshot",
            },
        }

    def fingerprint(self):

        return fingerprint(self.snapshot())


DEFAULT_RECIPE = FuelForecastRecipe(
    development_start=date(2020, 1, 6),
    development_end=date(2022, 12, 26),

    calibration_start=date(2023, 1, 2),
    calibration_end=date(2024, 12, 30),

    evaluation_start=date(2025, 1, 6),
    evaluation_end=date(2026, 12, 21),

    observation_cutoff=date(2026, 12, 21),
)


def main():

    recipe = DEFAULT_RECIPE

    print("===== CHARRON FUEL FORECAST RECIPE =====")

    print(f"Recipe fingerprint: {recipe.fingerprint()}")

    print(
        json.dumps(
            recipe.snapshot(),
            indent=2,
            sort_keys=True,
        )
    )

    print("\n===== FUEL FORECAST RECIPE VALIDATION PASSED =====")


if __name__ == "__main__":
    main()
