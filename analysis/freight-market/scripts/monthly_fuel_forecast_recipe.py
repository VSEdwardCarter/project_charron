import json

from dataclasses import asdict, dataclass
from datetime import date

from fuel_forecast_recipe import (
    DEFAULT_RECIPE as WEEKLY_RECIPE,
)

from source_catalog import fingerprint


RECIPE_CONTRACT_VERSION = "1.0.0"

METHODOLOGY_VERSION = "1.0.0"


def require(condition, message):

    if not condition:

        raise ValueError(message)


def shift_month(period, offset):

    require(
        type(period) is date and period.day == 1,
        "Expected first-of-month date",
    )

    require(
        type(offset) is int,
        "Month offset must be an integer",
    )

    index = (
        period.year * 12
        + period.month - 1
        + offset
    )

    year, month = divmod(index, 12)

    return date(
        year,
        month + 1,
        1,
    )


def month_difference(start, end):

    require(
        type(start) is date
        and type(end) is date
        and start.day == 1
        and end.day == 1,
        "Expected first-of-month dates",
    )

    return (
        (end.year - start.year) * 12
        + end.month
        - start.month
    )


@dataclass(frozen=True)
class MonthlyFuelForecastRecipe:

    development_start: date
    development_end: date

    calibration_start: date
    calibration_end: date

    evaluation_start: date
    evaluation_end: date

    observation_cutoff: date

    horizons_months: tuple[int, ...] = (
        1,
        3,
        6,
        12,
    )

    moving_average_windows_months: tuple[int, ...] = (
        3,
        6,
    )

    smoothing_alphas: tuple[float, ...] = (
        0.2,
        0.5,
    )

    seasonal_period_months: int = 12

    history_months: int = 24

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
            all(
                type(value) is date
                and value.day == 1
                for value in dates
            ),
            "Recipe dates must align to calendar months",
        )

        require(
            self.development_start
            <= self.development_end
            < self.calibration_start
            <= self.calibration_end
            < self.evaluation_start
            <= self.evaluation_end
            <= self.observation_cutoff,
            "Invalid monthly evaluation partition",
        )

        require(
            bool(self.horizons_months)
            and all(
                type(value) is int and value > 0
                for value in self.horizons_months
            ),
            "Invalid monthly forecast horizons",
        )

        require(
            tuple(sorted(set(self.horizons_months)))
            == self.horizons_months,
            "Monthly horizons must be unique and ordered",
        )

        require(
            bool(self.moving_average_windows_months)
            and all(
                type(value) is int and value > 0
                for value in
                self.moving_average_windows_months
            ),
            "Invalid monthly moving average windows",
        )

        require(
            tuple(sorted(set(
                self.moving_average_windows_months
            ))) == self.moving_average_windows_months,
            "Moving average windows must be unique and ordered",
        )

        require(
            bool(self.smoothing_alphas)
            and all(
                0 < value <= 1
                for value in self.smoothing_alphas
            ),
            "Invalid monthly smoothing parameters",
        )

        require(
            tuple(sorted(set(self.smoothing_alphas)))
            == self.smoothing_alphas,
            "Smoothing parameters must be unique and ordered",
        )

        require(
            type(self.seasonal_period_months) is int
            and self.seasonal_period_months > 0,
            "Invalid monthly seasonal period",
        )

        require(
            type(self.history_months) is int
            and self.history_months >= max(
                self.seasonal_period_months,
                *self.moving_average_windows_months,
            ),
            "Insufficient monthly historical context",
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
            "Unsupported primary selection metric",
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

        models = [{
            "model_id": "naive",
            "method": "last_observation",
        }]

        for window in self.moving_average_windows_months:

            models.append({
                "model_id": f"moving_average_{window}m",
                "method": "moving_average",
                "window_months": window,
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
                f"seasonal_naive_{self.seasonal_period_months}m"
            ),
            "method": "seasonal_naive",
            "seasonal_period_months":
                self.seasonal_period_months,
        })

        models.append({
            "model_id": "eia_steo",
            "method": "published_forecast",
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
                "method":
                    "rolling_publication_vintage",

                "historical_vintage_status":
                    "archived_source_vintage",

                "historical_information":
                    "same_workbook_historical_observations",

                "history_window":
                    "fixed_trailing_months",

                "horizon_definition":
                    "target_month_minus_issue_month",

                "statistical_lead_definition":
                    "target_month_minus_last_historical_month",

                "seasonal_extension":
                    "repeat_last_observed_season",

                "temporal_partition":
                    "issue_and_target_within_same_partition",

                "comparison_cohort":
                    "common_eligible_observations",

                "nowcasts":
                    "excluded_from_future_month_assessment",

                "missing_actuals":
                    "exclude_from_scoring",

                "missing_history":
                    "exclude_incomplete_required_history",

                "actual_observations":
                    "published_monthly_eia_retail_prices",

                "actual_vintage_status":
                    "retrospective_observation_snapshot",

                "model_selection":
                    "development_period_only",

                "selection_tiebreakers": [
                    "rmse",
                    "model_id",
                ],

                "uncertainty_calibration":
                    "calibration_period_only",

                "insufficient_calibration":
                    "do_not_publish_prediction_interval",

                "final_evaluation":
                    "held_out_evaluation_period_only",
            },
        }

    def fingerprint(self):

        return fingerprint(
            self.snapshot()
        )

    def expected_comparison_origins(self, partition):

        start, end = self.periods()[partition]

        months = month_difference(
            start,
            end,
        ) + 1

        return {
            horizon: max(0, months - horizon)
            for horizon in self.horizons_months
        }


MONTHLY_OBSERVATION_CUTOFF = shift_month(
    WEEKLY_RECIPE.observation_cutoff.replace(day=1),
    -1,
)


DEFAULT_MONTHLY_RECIPE = MonthlyFuelForecastRecipe(

    development_start=(
        WEEKLY_RECIPE.development_start.replace(day=1)
    ),

    development_end=(
        WEEKLY_RECIPE.development_end.replace(day=1)
    ),

    calibration_start=(
        WEEKLY_RECIPE.calibration_start.replace(day=1)
    ),

    calibration_end=(
        WEEKLY_RECIPE.calibration_end.replace(day=1)
    ),

    evaluation_start=(
        WEEKLY_RECIPE.evaluation_start.replace(day=1)
    ),

    evaluation_end=min(
        WEEKLY_RECIPE.evaluation_end.replace(day=1),
        MONTHLY_OBSERVATION_CUTOFF,
    ),

    observation_cutoff=MONTHLY_OBSERVATION_CUTOFF,
)


def main():

    recipe = DEFAULT_MONTHLY_RECIPE

    print("===== CHARRON MONTHLY FUEL FORECAST RECIPE =====")

    print(f"Recipe fingerprint: {recipe.fingerprint()}")

    print(
        json.dumps(
            recipe.snapshot(),
            indent=2,
            sort_keys=True,
        )
    )

    print("\n===== EXPECTED COMPARISON ORIGINS =====")

    for partition in recipe.periods():

        print(f"\nPartition: {partition}")

        for horizon, count in (
            recipe.expected_comparison_origins(
                partition
            ).items()
        ):

            print(
                f"{horizon:2d}-month horizon: "
                f"{count:3d} origins per fuel type"
            )

    print("\n===== MONTHLY FORECAST RECIPE VALIDATION PASSED =====")


if __name__ == "__main__":
    main()
