import math

from fuel_forecast_recipe import DEFAULT_RECIPE


def require(condition, message):

    if not condition:
        raise ValueError(message)


def validate_history(history):

    values = []

    for value in history:

        if value is None:

            values.append(None)

            continue

        require(
            not isinstance(value, bool),
            "Boolean values are not valid fuel prices",
        )

        price = float(value)

        require(
            math.isfinite(price) and price > 0,
            "Invalid historical fuel price",
        )

        values.append(price)

    return values


def last_observation(history):

    for value in reversed(history):

        if value is not None:

            return value

    return None


def moving_average(history, window_weeks):

    require(
        type(window_weeks) is int
        and window_weeks > 0,
        "Invalid moving average window",
    )

    if len(history) < window_weeks:

        return None

    window = history[-window_weeks:]

    if any(value is None for value in window):

        return None

    return math.fsum(window) / window_weeks


def exponential_smoothing(history, alpha):

    require(
        0 < alpha <= 1,
        "Invalid smoothing parameter",
    )

    level = None

    for value in history:

        if value is None:

            continue

        if level is None:

            level = value

        else:

            level = (
                alpha * value
                + (1 - alpha) * level
            )

    return level


def seasonal_naive(
    history,
    horizon_weeks,
    seasonal_period_weeks,
):

    require(
        type(horizon_weeks) is int
        and horizon_weeks > 0,
        "Invalid forecast horizon",
    )

    require(
        type(seasonal_period_weeks) is int
        and seasonal_period_weeks > 0,
        "Invalid seasonal reference period",
    )

    require(
        horizon_weeks <= seasonal_period_weeks,
        "Seasonal reference would require future observations",
    )

    origin_index = len(history) - 1

    reference_index = (
        origin_index
        + horizon_weeks
        - seasonal_period_weeks
    )

    if reference_index < 0:

        return None

    require(
        reference_index <= origin_index,
        "Seasonal forecast references future observations",
    )

    return history[reference_index]


def forecast_candidates(
    history,
    horizons=None,
    recipe=DEFAULT_RECIPE,
):

    values = validate_history(history)

    require(
        len(values) >= recipe.minimum_history_weeks,
        "Insufficient historical forecasting context",
    )

    if horizons is None:

        horizons = recipe.horizons_weeks

    horizons = tuple(horizons)

    require(
        bool(horizons)
        and len(set(horizons)) == len(horizons)
        and all(
            type(horizon) is int
            and horizon in recipe.horizons_weeks
            for horizon in horizons
        ),
        "Unsupported or repeated forecast horizon",
    )

    level_forecasts = {}

    models = recipe.models()

    # Level-based forecasts remain constant across horizons.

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
                    model["window_weeks"],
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
                method == "seasonal_naive",
                f"Unsupported forecast method: {method}",
            )

    forecasts = {}

    for horizon in horizons:

        candidates = dict(level_forecasts)

        for model in models:

            if model["method"] != "seasonal_naive":

                continue

            candidates[model["model_id"]] = (
                seasonal_naive(
                    values,
                    horizon,
                    model["seasonal_period_weeks"],
                )
            )

        require(
            set(candidates) == {
                model["model_id"]
                for model in models
            },
            "Incomplete forecast model inventory",
        )

        for forecast in candidates.values():

            require(
                forecast is None
                or (
                    math.isfinite(forecast)
                    and forecast > 0
                ),
                "Invalid generated fuel price forecast",
            )

        forecasts[horizon] = candidates

    return forecasts
