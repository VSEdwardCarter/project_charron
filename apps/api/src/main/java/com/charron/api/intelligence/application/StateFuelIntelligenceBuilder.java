package com.charron.api.intelligence.application;

import com.charron.api.intelligence.domain.StateFuelPriceResolver;
import com.charron.api.intelligence.domain.StateFuelPriceResolver.FuelProduct;
import com.charron.api.intelligence.domain.StateFuelPriceResolver.Resolution;

import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class StateFuelIntelligenceBuilder {

    private static final List<Integer> WEEKLY_HORIZONS =
            List.of(1, 4, 12, 26);

    private StateFuelIntelligenceBuilder() {
    }

    static Map<String, Object> build(
            JsonNode manifest,
            Map<String, JsonNode> documents
    ) {

        Map<String, JsonNode> geographies =
                new HashMap<>();

        for (JsonNode geography :
                documents.get("geographies").path("geographies")) {

            geographies.put(
                    geography.path("geography_id").asText(),
                    geography
            );
        }

        Map<FuelProduct, Map<String, SourceSeries>> sources =
                new EnumMap<>(FuelProduct.class);

        for (FuelProduct product : FuelProduct.values()) {

            sources.put(product, new HashMap<>());
        }

        Map<String, SourceSeries> seriesIndex =
                new HashMap<>();

        LocalDate latestWeek = null;

        for (JsonNode series :
                documents.get("observations").path("series")) {

            if (!"weekly".equals(
                    series.path("frequency").asText()
            )) {

                continue;
            }

            JsonNode observations =
                    series.path("observations");

            for (JsonNode observation : observations) {

                LocalDate date = LocalDate.parse(
                        observation.get(0).asText()
                );

                if (latestWeek == null
                        || date.isAfter(latestWeek)) {

                    latestWeek = date;
                }
            }

            JsonNode geography =
                    geographies.get(
                            series.path("geography_id").asText()
                    );

            if (geography == null) {

                throw new IllegalStateException(
                        "Unknown fuel geography"
                );
            }

            String sourceCode =
                    geography.path("source_code").asText();

            // Metropolitan and national observations are
            // not representative state-level prices.

            if (!sourceCode.matches(
                    "S[A-Z]{2}|R(?:1[0XYZ]|20|30|40|50|5XCA)"
            )) {

                continue;
            }

            FuelProduct product =
                    identifyProduct(
                            series.path("fuel_type").asText()
                    );

            String seriesId =
                    series.path("source_series_id").asText();

            SourceSeries source =
                    new SourceSeries(
                            sourceCode,
                            seriesId,
                            geography,
                            series,
                            new HashMap<>()
                    );

            if (sources.get(product).putIfAbsent(
                    sourceCode,
                    source
            ) != null) {

                throw new IllegalStateException(
                        "Duplicate weekly fuel reporting series"
                );
            }

            if (seriesIndex.putIfAbsent(
                    seriesId,
                    source
            ) != null) {

                throw new IllegalStateException(
                        "Duplicate fuel series identifier"
                );
            }
        }

        for (JsonNode forecast :
                documents.get("forecasts").path("forecasts")) {

            if (!"weekly".equals(
                    forecast.path("frequency").asText()
            )) {

                continue;
            }

            SourceSeries source =
                    seriesIndex.get(
                            forecast.path("source_series_id").asText()
                    );

            if (source == null) {

                continue;
            }

            if (!source.geography()
                    .path("geography_id").asText()
                    .equals(
                            forecast.path("geography_id").asText()
                    )) {

                throw new IllegalStateException(
                        "Forecast geography mismatch"
                );
            }

            int horizon = forecast.path("horizon").asInt();

            if (!WEEKLY_HORIZONS.contains(horizon)) {

                continue;
            }

            if (source.forecasts().putIfAbsent(
                    horizon,
                    forecast
            ) != null) {

                throw new IllegalStateException(
                        "Duplicate weekly forecast horizon"
                );
            }
        }

        List<String> states =
                StateFuelPriceResolver.supportedStates()
                        .stream()
                        .sorted()
                        .toList();

        List<Map<String, Object>> records =
                new ArrayList<>();

        for (FuelProduct product : FuelProduct.values()) {

            Map<String, SourceSeries> productSources =
                    sources.get(product);

            Map<String, JsonNode> availableObservations =
                    availableObservations(
                            productSources,
                            latestWeek
                    );

            Map<Integer, Map<String, JsonNode>>
                    availableForecasts = new HashMap<>();

            for (int horizon : WEEKLY_HORIZONS) {

                availableForecasts.put(
                        horizon,
                        availableForecasts(
                                productSources,
                                latestWeek,
                                horizon
                        )
                );
            }

            for (String state : states) {

                Resolution observationResolution =
                        StateFuelPriceResolver.resolve(
                                state,
                                product,
                                availableObservations.keySet()
                        );

                Map<String, Object> record =
                        new LinkedHashMap<>();

                record.put("state_code", state);

                record.put(
                        "fuel_type",
                        product.sourceValue()
                );

                record.put(
                        "observation",
                        buildObservation(
                                observationResolution,
                                productSources,
                                availableObservations,
                                latestWeek
                        )
                );

                List<Map<String, Object>> forecasts =
                        new ArrayList<>();

                for (int horizon : WEEKLY_HORIZONS) {

                    Map<String, JsonNode> candidates =
                            availableForecasts.get(horizon);

                    Resolution forecastResolution =
                            StateFuelPriceResolver.resolve(
                                    state,
                                    product,
                                    candidates.keySet()
                            );

                    forecasts.add(
                            buildForecast(
                                    forecastResolution,
                                    productSources,
                                    candidates,
                                    latestWeek,
                                    horizon
                            )
                    );
                }

                record.put("forecasts", forecasts);

                records.add(record);
            }
        }

        Map<String, Object> result =
                new LinkedHashMap<>();

        result.put(
                "section",
                "states"
        );

        result.put(
                "publication_version",
                manifest.path("publication_version").asText()
        );

        result.put(
                "source_publication_id",
                manifest.path("publication_id").asText()
        );

        result.put(
                "operational_id",
                manifest.path("sources")
                        .path("operational_id")
                        .asText()
        );

        result.put(
                "as_of_date",
                manifest.path("as_of_date").asText()
        );

        result.put(
                "resolution_version",
                StateFuelPriceResolver.REFERENCE_VERSION
        );

        result.put(
                "geographic_reference_uri",
                StateFuelPriceResolver.REFERENCE_URI
        );

        result.put(
                "latest_weekly_observation",
                latestWeek == null
                        ? null
                        : latestWeek.toString()
        );

        result.put(
                "jurisdictions",
                states.size()
        );

        result.put(
                "records",
                records.size()
        );

        result.put(
                "states",
                records
        );

        return result;
    }

    private static FuelProduct identifyProduct(
            String value
    ) {

        for (FuelProduct product : FuelProduct.values()) {

            if (product.sourceValue().equals(value)) {

                return product;
            }
        }

        throw new IllegalStateException(
                "Unsupported fuel product: " + value
        );
    }

    private static Map<String, JsonNode> availableObservations(
            Map<String, SourceSeries> sources,
            LocalDate latestWeek
    ) {

        Map<String, JsonNode> available =
                new HashMap<>();

        if (latestWeek == null) {

            return available;
        }

        for (SourceSeries source : sources.values()) {

            for (JsonNode observation :
                    source.series().path("observations")) {

                if (latestWeek.toString().equals(
                        observation.get(0).asText()
                ) && validPrice(observation.get(1))) {

                    available.put(
                            source.sourceCode(),
                            observation
                    );

                    break;
                }
            }
        }

        return available;
    }

    private static Map<String, JsonNode> availableForecasts(
            Map<String, SourceSeries> sources,
            LocalDate latestWeek,
            int horizon
    ) {

        Map<String, JsonNode> available =
                new HashMap<>();

        if (latestWeek == null) {

            return available;
        }

        String target =
                latestWeek.plusWeeks(horizon).toString();

        for (SourceSeries source : sources.values()) {

            JsonNode forecast =
                    source.forecasts().get(horizon);

            if (forecast != null
                    && target.equals(
                    forecast.path("target_date").asText()
            )
                    && validPrice(
                    forecast.path("forecast_usd_per_gallon")
            )) {

                available.put(
                        source.sourceCode(),
                        forecast
                );
            }
        }

        return available;
    }

    private static Map<String, Object> buildObservation(
            Resolution resolution,
            Map<String, SourceSeries> sources,
            Map<String, JsonNode> candidates,
            LocalDate latestWeek
    ) {

        Map<String, Object> result =
                buildResolution(resolution, sources);

        result.put(
                "observation_date",
                latestWeek == null
                        ? null
                        : latestWeek.toString()
        );

        JsonNode observation =
                resolution.available()
                        ? candidates.get(resolution.sourceCode())
                        : null;

        result.put(
                "price_usd_per_gallon",
                observation == null
                        ? null
                        : observation.get(1).asDouble()
        );

        return result;
    }

    private static Map<String, Object> buildForecast(
            Resolution resolution,
            Map<String, SourceSeries> sources,
            Map<String, JsonNode> candidates,
            LocalDate latestWeek,
            int horizon
    ) {

        Map<String, Object> result =
                buildResolution(resolution, sources);

        result.put("horizon_weeks", horizon);

        result.put(
                "target_date",
                latestWeek == null
                        ? null
                        : latestWeek.plusWeeks(horizon).toString()
        );

        result.put(
                "forecast",
                resolution.available()
                        ? candidates.get(resolution.sourceCode())
                        : null
        );

        return result;
    }

    private static Map<String, Object> buildResolution(
            Resolution resolution,
            Map<String, SourceSeries> sources
    ) {

        Map<String, Object> result =
                new LinkedHashMap<>();

        result.put(
                "basis",
                resolution.basis().name()
        );

        result.put(
                "source_code",
                resolution.sourceCode()
        );

        result.put(
                "unavailable_reason",
                resolution.unavailableReason() == null
                        ? null
                        : resolution.unavailableReason().name()
        );

        SourceSeries source =
                resolution.available()
                        ? sources.get(resolution.sourceCode())
                        : null;

        result.put(
                "source_series_id",
                source == null
                        ? null
                        : source.seriesId()
        );

        result.put(
                "source_geography_id",
                source == null
                        ? null
                        : source.geography()
                        .path("geography_id").asText()
        );

        result.put(
                "source_area_name",
                source == null
                        ? null
                        : source.geography()
                        .path("name").asText()
        );

        result.put(
                "source_release_id",
                source == null
                        ? null
                        : source.series()
                        .path("source_release_id").asText()
        );

        return result;
    }

    private static boolean validPrice(JsonNode value) {

        if (value == null || !value.isNumber()) {

            return false;
        }

        double price = value.asDouble();

        return Double.isFinite(price)
                && price > 0;
    }

    private record SourceSeries(

            String sourceCode,

            String seriesId,

            JsonNode geography,

            JsonNode series,

            Map<Integer, JsonNode> forecasts

    ) {
    }
}