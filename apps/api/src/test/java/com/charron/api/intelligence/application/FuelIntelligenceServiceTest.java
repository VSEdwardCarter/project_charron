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
                    "forecasts"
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