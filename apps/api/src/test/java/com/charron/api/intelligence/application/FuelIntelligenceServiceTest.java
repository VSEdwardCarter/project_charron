package com.charron.api.intelligence.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;

import java.security.MessageDigest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FuelIntelligenceServiceTest {

    private static final String IDENTIFIER =
            "a".repeat(64);

    private static final String AS_OF =
            "2026-12-22";

    private static final String SERIES =
            "EMD_EPD2D_PTE_NUS_DPG";

    private static final String GEOGRAPHY =
            "COUNTRY:US";

    private static final List<String> RESOURCES =
            List.of(
                    "publication",
                    "geographies",
                    "observations",
                    "forecasts",
                    "states"
            );

    private final JsonMapper mapper = new JsonMapper();

    @TempDir
    Path directory;

    @Test
    void missingConfigurationDoesNotPreventOperation() {

        var service = new FuelIntelligenceService(
                "",
                ""
        );

        assertTrue(
                service.findResource("publication")
                        .isEmpty()
        );
    }

    @Test
    void validPublicationProvidesEveryResource()
            throws Exception {

        var service = new FuelIntelligenceService(
                directory.toString(),
                createPublication()
        );

        for (String resource : RESOURCES) {

            assertTrue(
                    service.findResource(resource)
                            .isPresent(),
                    resource
            );
        }
    }

    @Test
    void incorrectManifestChecksumRejectsPublication()
            throws Exception {

        createPublication();

        var service = new FuelIntelligenceService(
                directory.toString(),
                "b".repeat(64)
        );

        assertUnavailable(service);
    }

    @Test
    void corruptedSectionRejectsEntirePublication()
            throws Exception {

        String manifestChecksum = createPublication();

        Files.writeString(
                directory.resolve("forecasts.json"),
                "{}"
        );

        var service = new FuelIntelligenceService(
                directory.toString(),
                manifestChecksum
        );

        assertUnavailable(service);
    }

    @Test
    void missingSectionRejectsEntirePublication()
            throws Exception {

        String manifestChecksum = createPublication();

        Files.delete(
                directory.resolve("observations.json")
        );

        var service = new FuelIntelligenceService(
                directory.toString(),
                manifestChecksum
        );

        assertUnavailable(service);
    }

    @Test
    void derivedStateResourceIncludesEveryJurisdiction()
            throws Exception {

        var service = new FuelIntelligenceService(
                directory.toString(),
                createPublication()
        );

        var document = mapper.readTree(
                service.findResource("states")
                        .orElseThrow()
        );

        assertEquals(
                51,
                document.path("jurisdictions").asInt()
        );

        assertEquals(
                102,
                document.path("records").asInt()
        );

        assertEquals(
                102,
                document.path("states").size()
        );

        for (var state : document.path("states")) {

            assertEquals(
                    4,
                    state.path("forecasts").size()
            );

            // The fixture contains national data only.
            // No artificial state or regional prices
            // should be generated.

            assertEquals(
                    "UNAVAILABLE",
                    state.path("observation")
                            .path("basis").asText()
            );

            assertTrue(
                    state.path("observation")
                            .path("price_usd_per_gallon")
                            .isNull()
            );
        }
    }

    @Test
    void unknownResourceIsRejected()
            throws Exception {

        var service = new FuelIntelligenceService(
                directory.toString(),
                createPublication()
        );

        assertFalse(
                FuelIntelligenceService.supportsResource(
                        "../publication"
                )
        );

        assertTrue(
                service.findResource("../publication")
                        .isEmpty()
        );
    }

    @Test
    void returnedContentCannotModifyCachedPublication()
            throws Exception {

        var service = new FuelIntelligenceService(
                directory.toString(),
                createPublication()
        );

        byte[] original = service.findResource(
                "publication"
        ).orElseThrow();

        byte[] expected = original.clone();

        original[0] = 0;

        assertArrayEquals(
                expected,
                service.findResource(
                        "publication"
                ).orElseThrow()
        );
    }

    @Test
    void loadedPublicationRemainsStable()
            throws Exception {

        var service = new FuelIntelligenceService(
                directory.toString(),
                createPublication()
        );

        byte[] original = service.findResource(
                "observations"
        ).orElseThrow();

        Files.writeString(
                directory.resolve("observations.json"),
                "{}"
        );

        assertArrayEquals(
                original,
                service.findResource(
                        "observations"
                ).orElseThrow()
        );
    }

    @Test
    void actualAnalyticalPublicationCanBeLoaded() {

        String publicationDirectory = System.getenv(
                "CHARRON_FUEL_TEST_PUBLICATION"
        );

        String manifestChecksum = System.getenv(
                "CHARRON_FUEL_TEST_MANIFEST_SHA256"
        );

        assumeTrue(
                publicationDirectory != null
                        && !publicationDirectory.isBlank()
                        && manifestChecksum != null
                        && !manifestChecksum.isBlank()
        );

        var service = new FuelIntelligenceService(
                publicationDirectory,
                manifestChecksum
        );

        for (String resource : RESOURCES) {

            assertTrue(
                    service.findResource(resource)
                            .isPresent(),
                    resource
            );
        }

        var states = mapper.readTree(
                service.findResource("states")
                        .orElseThrow()
        );

        var observations = mapper.readTree(
                service.findResource("observations")
                        .orElseThrow()
        );

        var forecasts = mapper.readTree(
                service.findResource("forecasts")
                        .orElseThrow()
        );

        assertEquals(
                51,
                states.path("jurisdictions").asInt()
        );

        assertEquals(
                102,
                states.path("records").asInt()
        );

        Map<String, tools.jackson.databind.JsonNode>
                observationIndex = new HashMap<>();

        for (var series : observations.path("series")) {

            if ("weekly".equals(
                    series.path("frequency").asText()
            )) {

                observationIndex.put(
                        series.path("source_series_id").asText(),
                        series
                );
            }
        }

        Map<String, tools.jackson.databind.JsonNode>
                forecastIndex = new HashMap<>();

        for (var forecast : forecasts.path("forecasts")) {

            if ("weekly".equals(
                    forecast.path("frequency").asText()
            )) {

                forecastIndex.put(
                        forecast.path("source_series_id").asText()
                                + ":"
                                + forecast.path("horizon").asInt(),
                        forecast
                );
            }
        }

        Map<String, Integer> coverage = new HashMap<>();

        int reconciledObservations = 0;

        int reconciledForecasts = 0;

        int unavailableForecasts = 0;

        for (var state : states.path("states")) {

            String product =
                    state.path("fuel_type").asText();

            var observation = state.path("observation");

            String basis = observation.path("basis").asText();

            coverage.merge(
                    product + ":" + basis,
                    1,
                    Integer::sum
            );

            assertEquals(
                    4,
                    state.path("forecasts").size()
            );

            if ("UNAVAILABLE".equals(basis)) {

                assertTrue(
                        observation.path(
                                "price_usd_per_gallon"
                        ).isNull()
                );

            } else {

                var series = observationIndex.get(
                        observation.path("source_series_id")
                                .asText()
                );

                assertNotNull(series);

                assertEquals(
                        product,
                        series.path("fuel_type").asText()
                );

                String observationDate =
                        observation.path("observation_date")
                                .asText();

                boolean matched = false;

                for (var original : series.path("observations")) {

                    if (observationDate.equals(
                            original.get(0).asText()
                    )) {

                        assertFalse(original.get(1).isNull());

                        assertEquals(
                                original.get(1).asDouble(),
                                observation.path(
                                        "price_usd_per_gallon"
                                ).asDouble(),
                                1e-9
                        );

                        matched = true;

                        break;
                    }
                }

                assertTrue(matched);

                reconciledObservations++;
            }

            for (var forecast : state.path("forecasts")) {

                if ("UNAVAILABLE".equals(
                        forecast.path("basis").asText()
                )) {

                    assertTrue(
                            forecast.path("forecast").isNull()
                    );

                    unavailableForecasts++;

                    continue;
                }

                String key =
                        forecast.path("source_series_id").asText()
                                + ":"
                                + forecast.path("horizon_weeks")
                                        .asInt();

                var original = forecastIndex.get(key);

                assertNotNull(original);

                assertEquals(
                        product,
                        original.path("fuel_type").asText()
                );

                assertEquals(
                        original.path("target_date").asText(),
                        forecast.path("target_date").asText()
                );

                assertEquals(
                        original,
                        forecast.path("forecast")
                );

                reconciledForecasts++;
            }

            if ("diesel".equals(product)
                    && List.of("AK", "HI").contains(
                            state.path("state_code").asText()
                    )) {

                assertEquals("UNAVAILABLE", basis);

                assertEquals(
                        "OUTSIDE_SURVEY_COVERAGE",
                        observation.path("unavailable_reason")
                                .asText()
                );

                for (var forecast : state.path("forecasts")) {

                    assertEquals(
                            "UNAVAILABLE",
                            forecast.path("basis").asText()
                    );
                }
            }
        }

        assertEquals(
                Map.of(
                        "diesel:STATE_AVERAGE", 1,
                        "diesel:REGIONAL_ESTIMATE", 48,
                        "diesel:UNAVAILABLE", 2,
                        "regular_gasoline:STATE_AVERAGE", 9,
                        "regular_gasoline:REGIONAL_ESTIMATE", 42
                ),
                coverage
        );

        assertEquals(100, reconciledObservations);

        assertEquals(400, reconciledForecasts);

        assertEquals(8, unavailableForecasts);
    }

    private static void assertUnavailable(
            FuelIntelligenceService service
    ) {

        for (String resource : RESOURCES) {

            assertTrue(
                    service.findResource(resource)
                            .isEmpty(),
                    resource
            );
        }
    }

    private String createPublication()
            throws Exception {

        Map<String, Object> geography =
                new HashMap<>();

        geography.put("geography_id", GEOGRAPHY);
        geography.put("parent_geography_id", null);
        geography.put("name", "United States");

        Map<String, Object> geographies = section(
                "geographies",
                1
        );

        geographies.put(
                "geographies",
                List.of(geography)
        );

        Map<String, Object> weekly = Map.of(
                "frequency", "weekly",
                "source_series_id", SERIES,
                "indicator_id", "weekly-diesel",
                "geography_id", GEOGRAPHY,
                "observation_count", 2,
                "missing_observations", 1,
                "observations", List.of(
                        Arrays.asList(
                                "2026-12-14",
                                null
                        ),
                        List.of(
                                "2026-12-21",
                                4.786
                        )
                )
        );

        Map<String, Object> monthly = Map.of(
                "frequency", "monthly",
                "source_series_id", SERIES,
                "indicator_id", "monthly-diesel",
                "geography_id", GEOGRAPHY,
                "observation_count", 1,
                "missing_observations", 0,
                "observations", List.of(
                        List.of(
                                "2026-11-01",
                                5.905
                        )
                )
        );

        Map<String, Object> observations = section(
                "observations",
                3
        );

        observations.put("series_count", 2);

        observations.put(
                "series",
                List.of(weekly, monthly)
        );

        Map<String, Object> forecasts = section(
                "forecasts",
                2
        );

        forecasts.put(
                "prediction_intervals_published",
                false
        );

        forecasts.put(
                "forecasts",
                List.of(
                        forecast(
                                "weekly",
                                "weekly-diesel",
                                4.786
                        ),
                        forecast(
                                "monthly",
                                "monthly-diesel",
                                5.905
                        )
                )
        );

        Map<String, Map<String, Object>> documents =
                Map.of(
                        "geographies", geographies,
                        "observations", observations,
                        "forecasts", forecasts
                );

        List<Map<String, Object>> inventory =
                new ArrayList<>();

        long totalBytes = 0;

        for (String name : List.of(
                "geographies",
                "observations",
                "forecasts"
        )) {

            Map<String, Object> document =
                    documents.get(name);

            String filename = name + ".json";

            byte[] content =
                    mapper.writeValueAsBytes(document);

            Files.write(
                    directory.resolve(filename),
                    content
            );

            totalBytes += content.length;

            inventory.add(
                    Map.of(
                            "section", name,
                            "file", filename,
                            "records", document.get("records"),
                            "bytes", content.length,
                            "sha256", checksum(content)
                    )
            );
        }

        Map<String, String> sources =
                new HashMap<>();

        for (String field : List.of(
                "operational_id",
                "operational_manifest_sha256",
                "weekly_normalization_id",
                "weekly_manifest_sha256",
                "monthly_normalization_id",
                "monthly_manifest_sha256",
                "steo_normalization_id",
                "steo_manifest_sha256",
                "selection_id",
                "evaluation_id",
                "evaluation_manifest_sha256"
        )) {

            sources.put(field, IDENTIFIER);
        }

        Map<String, Object> summary =
                Map.ofEntries(
                        Map.entry("sections", 3),
                        Map.entry("geographic_entities", 1),
                        Map.entry("weekly_series", 1),
                        Map.entry("monthly_series", 1),
                        Map.entry("weekly_observations", 2),
                        Map.entry("monthly_observations", 1),
                        Map.entry("total_observations", 3),
                        Map.entry("missing_observations", 1),
                        Map.entry("weekly_forecasts", 1),
                        Map.entry("monthly_forecasts", 1),
                        Map.entry("total_forecasts", 2),
                        Map.entry("payload_bytes", totalBytes)
                );

        Map<String, Object> manifest = Map.of(
                "publication_version", "1.0.0",
                "publication_type", "fuel_intelligence",
                "publication_id", IDENTIFIER,
                "geographic_scope", "US",
                "as_of_date", AS_OF,
                "sources", sources,
                "sections", inventory,
                "summary", summary
        );

        byte[] content = mapper.writeValueAsBytes(
                manifest
        );

        Files.write(
                directory.resolve("publication.json"),
                content
        );

        return checksum(content);
    }

    private static Map<String, Object> section(
            String name,
            int records
    ) {

        Map<String, Object> document =
                new HashMap<>();

        document.put("publication_version", "1.0.0");
        document.put("section", name);
        document.put("operational_id", IDENTIFIER);
        document.put("as_of_date", AS_OF);
        document.put("records", records);

        return document;
    }

    private static Map<String, Object> forecast(
            String frequency,
            String indicator,
            double price
    ) {

        return Map.of(
                "frequency", frequency,
                "source_series_id", SERIES,
                "indicator_id", indicator,
                "geography_id", GEOGRAPHY,
                "horizon", 1,
                "forecast_usd_per_gallon", price,
                "prediction_interval_available", false
        );
    }

    private static String checksum(byte[] content)
            throws Exception {

        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(content)
        );
    }
}