from datetime import date

from fuel_forecast_models import (
    exponential_smoothing,
    last_observation,
    moving_average,
    seasonal_naive,
    validate_history,
)

from monthly_fuel_forecast_recipe import (
    DEFAULT_MONTHLY_RECIPE,
    month_difference,
    require,
    shift_month,
)


def prepare_history(
    history,
    last_historical_month,
    recipe,
):

    require(
        type(last_historical_month) is date
        and last_historical_month.day == 1,
        "Invalid last historical month",
    )

    for period in history:

        require(
            type(period) is date
            and period.day == 1,
            "Invalid monthly history period",
        )

        require(
            period <= last_historical_month,
            "Future observation found in historical input",
        )

    periods = [
        shift_month(
            last_historical_month,
            offset,
        )
        for offset in range(
            1 - recipe.history_months,
            1,
        )
    ]

    values = validate_history([
        history.get(period)
        for period in periods
    ])

    if any(value is None for value in values):

        return None

    return values


def forecast_candidates(
    history,
    issue_month,
    last_historical_month,
    published_forecasts,
    horizons=None,
    recipe=DEFAULT_MONTHLY_RECIPE,
):

    historical_lag = month_difference(
        last_historical_month,
        issue_month,
    )

    require(
        historical_lag > 0,
        "Historical information must precede issue month",
    )

    if horizons is None:

        horizons = recipe.horizons_months

    horizons = tuple(horizons)

    require(
        bool(horizons)
        and len(set(horizons)) == len(horizons)
        and all(
            type(horizon) is int
            and horizon in recipe.horizons_months
            for horizon in horizons
        ),
        "Unsupported or repeated monthly forecast horizon",
    )

    values = prepare_history(
        history,
        last_historical_month,
        recipe,
    )

    # Incomplete history makes the comparison origin
    # ineligible for all candidate models.

    if values is None:

        return None

    models = recipe.models()

    level_forecasts = {}

    for model in models:

        model_id = model["model_id"]
        method = model["method"]

        if method == "last_observation":

            level_forecasts[model_id] = (
                last_observation(values)
            )

        elif method == "moving_average":

            level_forecasts[model_id] = (
                moving_average(
                    values,
                    model["window_months"],
                )
            )

        elif method == "exponential_smoothing":

            level_forecasts[model_id] = (
                exponential_smoothing(
                    values,
                    model["alpha"],
                )
            )

        else:

            require(
                method in {
                    "seasonal_naive",
                    "published_forecast",
                },
                f"Unsupported monthly forecast method: {method}",
            )

    expected_models = {
        model["model_id"]
        for model in models
    }

    forecasts = {}

    for horizon in horizons:

        target = shift_month(
            issue_month,
            horizon,
        )

        statistical_lead = month_difference(
            last_historical_month,
            target,
        )

        require(
            statistical_lead
            == historical_lag + horizon,
            "Inconsistent monthly forecast lead",
        )

        candidates = dict(level_forecasts)

        for model in models:

            model_id = model["model_id"]
            method = model["method"]

            if method == "seasonal_naive":

                seasonal_period = (
                    model["seasonal_period_months"]
                )

                # Repeat the last observed seasonal cycle
                # when lead time exceeds one full season.

                seasonal_lead = (
                    (statistical_lead - 1)
                    % seasonal_period
                ) + 1

                candidates[model_id] = seasonal_naive(
                    values,
                    seasonal_lead,
                    seasonal_period,
                )

            elif method == "published_forecast":

                # Missing EIA forecasts remain unavailable.
                # No statistical fallback is substituted.

                published = published_forecasts.get(
                    target
                )

                candidates[model_id] = validate_history([
                    published
                ])[0]

        require(
            set(candidates) == expected_models,
            "Incomplete monthly forecast model inventory",
        )

        validated = validate_history(
            candidates.values()
        )

        forecasts[horizon] = dict(
            zip(
                candidates.keys(),
                validated,
            )
        )

    return forecasts
