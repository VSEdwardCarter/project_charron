package com.charron.api.intelligence.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;

import java.nio.file.Files;
import java.nio.file.Path;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import java.time.LocalDate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class FuelIntelligenceService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    FuelIntelligenceService.class
            );

    private static final String PUBLICATION_VERSION =
            "1.0.0";

    private static final int MAX_FILE_BYTES =
            8 * 1024 * 1024;

    private static final Map<String, String> SECTION_FILES =
            Map.of(
                    "geographies", "geographies.json",
                    "observations", "observations.json",
                    "forecasts", "forecasts.json"
            );

    private static final Set<String> AVAILABLE_RESOURCES =
            Set.of(
                    "publication",
                    "geographies",
                    "observations",
                    "forecasts",
                    "states"
            );

    private final String publicationDirectory;

    private final String expectedManifestChecksum;

    private final JsonMapper mapper = new JsonMapper();

    private volatile Map<String, byte[]> publication;

    public FuelIntelligenceService(
            @Value(
                    "${charron.intelligence.fuel.publication-directory:}"
            )
            String publicationDirectory,

            @Value(
                    "${charron.intelligence.fuel.manifest-sha256:}"
            )
            String expectedManifestChecksum
    ) {

        this.publicationDirectory =
                publicationDirectory.trim();

        this.expectedManifestChecksum =
                expectedManifestChecksum.trim();
    }

    public static boolean supportsResource(
            String resource
    ) {

        return resource != null
                && AVAILABLE_RESOURCES.contains(resource);
    }

    public Optional<byte[]> findResource(
            String resource
    ) {

        if (!supportsResource(resource)) {

            return Optional.empty();
        }

        byte[] content = loadPublication().get(resource);

        return content == null
                ? Optional.empty()
                : Optional.of(content.clone());
    }

    private Map<String, byte[]> loadPublication() {

        Map<String, byte[]> loaded = publication;

        if (loaded != null) {

            return loaded;
        }

        if (publicationDirectory.isBlank()) {

            return Map.of();
        }

        synchronized (this) {

            if (publication != null) {

                return publication;
            }

            try {

                publication = Map.copyOf(
                        readPublication()
                );

                return publication;

            } catch (IOException | RuntimeException exception) {

                LOGGER.warn(
                        "Fuel intelligence publication "
                                + "could not be loaded.",
                        exception
                );

                return Map.of();
            }
        }
    }

    private Map<String, byte[]> readPublication()
            throws IOException {

        requireChecksum(
                expectedManifestChecksum,
                "Configured manifest checksum"
        );

        Path directory = Path.of(
                publicationDirectory
        ).toAbsolutePath().normalize();

        require(
                Files.isDirectory(directory),
                "Fuel publication directory unavailable"
        );

        byte[] manifestBytes = readBounded(
                directory.resolve("publication.json")
        );

        require(
                checksum(manifestBytes)
                        .equals(expectedManifestChecksum),
                "Fuel publication manifest checksum mismatch"
        );

        JsonNode manifest = mapper.readTree(
                manifestBytes
        );

        require(
                manifest != null && manifest.isObject(),
                "Invalid fuel publication manifest"
        );

        require(
                PUBLICATION_VERSION.equals(
                        requiredText(
                                manifest,
                                "publication_version"
                        )
                ),
                "Unsupported fuel publication version"
        );

        require(
                "fuel_intelligence".equals(
                        requiredText(
                                manifest,
                                "publication_type"
                        )
                ),
                "Unexpected publication type"
        );

        require(
                "US".equals(
                        requiredText(
                                manifest,
                                "geographic_scope"
                        )
                ),
                "Unsupported geographic scope"
        );

        String publicationId = requiredText(
                manifest,
                "publication_id"
        );

        requireChecksum(
                publicationId,
                "Publication ID"
        );

        String asOf = requiredText(
                manifest,
                "as_of_date"
        );

        LocalDate.parse(asOf);

        JsonNode sources = manifest.path("sources");

        require(
                sources.isObject(),
                "Missing fuel source lineage"
        );

        String operationalId = requiredText(
                sources,
                "operational_id"
        );

        validateSourceIdentifiers(sources);

        JsonNode sections = manifest.path("sections");

        require(
                sections.isArray()
                        && sections.size()
                        == SECTION_FILES.size(),
                "Unexpected fuel publication sections"
        );

        Map<String, byte[]> resources =
                new HashMap<>();

        Map<String, JsonNode> documents =
                new HashMap<>();

        resources.put(
                "publication",
                manifestBytes
        );

        long totalBytes = 0;

        for (JsonNode entry : sections) {

            String section = requiredText(
                    entry,
                    "section"
            );

            String filename = SECTION_FILES.get(section);

            require(
                    filename != null,
                    "Unknown fuel publication section"
            );

            require(
                    filename.equals(
                            requiredText(entry, "file")
                    ),
                    "Unexpected fuel section filename"
            );

            require(
                    !resources.containsKey(section),
                    "Duplicate fuel publication section"
            );

            String expectedChecksum = requiredText(
                    entry,
                    "sha256"
            );

            requireChecksum(
                    expectedChecksum,
                    "Section checksum"
            );

            byte[] content = readBounded(
                    directory.resolve(filename)
            );

            require(
                    content.length
                            == requiredCount(entry, "bytes"),
                    "Fuel section size mismatch"
            );

            require(
                    checksum(content).equals(expectedChecksum),
                    "Fuel section checksum mismatch: " + section
            );

            JsonNode document = mapper.readTree(content);

            require(
                    document != null && document.isObject(),
                    "Invalid fuel section document"
            );

            require(
                    PUBLICATION_VERSION.equals(
                            requiredText(
                                    document,
                                    "publication_version"
                            )
                    ),
                    "Fuel section version mismatch"
            );

            require(
                    section.equals(
                            requiredText(document, "section")
                    ),
                    "Fuel section identity mismatch"
            );

            require(
                    operationalId.equals(
                            requiredText(
                                    document,
                                    "operational_id"
                            )
                    ),
                    "Mixed operational forecast releases"
            );

            require(
                    asOf.equals(
                            requiredText(
                                    document,
                                    "as_of_date"
                            )
                    ),
                    "Fuel section effective date mismatch"
            );

            require(
                    requiredCount(document, "records")
                            == requiredCount(entry, "records"),
                    "Fuel section record count mismatch"
            );

            resources.put(section, content);

            documents.put(section, document);

            totalBytes += content.length;
        }

        JsonNode summary = manifest.path("summary");

        require(
                requiredCount(summary, "sections")
                        == SECTION_FILES.size(),
                "Fuel publication section count mismatch"
        );

        require(
                requiredCount(summary, "payload_bytes")
                        == totalBytes,
                "Fuel publication payload size mismatch"
        );

        require(
                resources.size() == SECTION_FILES.size() + 1
                        && resources.containsKey("publication")
                        && resources.keySet().containsAll(
                                SECTION_FILES.keySet()
                        ),
                "Incomplete fuel publication"
        );

        validateDocuments(
                documents,
                summary
        );

        byte[] stateIntelligence =
                mapper.writeValueAsBytes(
                        StateFuelIntelligenceBuilder.build(
                                manifest,
                                documents
                        )
                );

        require(
                stateIntelligence.length <= MAX_FILE_BYTES,
                "Derived state intelligence exceeds size limit"
        );

        resources.put("states", stateIntelligence);

        require(
                resources.keySet().equals(AVAILABLE_RESOURCES),
                "Incomplete fuel intelligence resources"
        );

        LOGGER.info(
                "Loaded fuel intelligence publication {}.",
                publicationId
        );

        return resources;
    }

    private static void validateSourceIdentifiers(
            JsonNode sources
    ) {

        Set<String> fields = Set.of(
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
        );

        for (String field : fields) {

            requireChecksum(
                    requiredText(sources, field),
                    field
            );
        }
    }

    private static void validateDocuments(
            Map<String, JsonNode> documents,
            JsonNode summary
    ) {

        JsonNode geographyDocument =
                documents.get("geographies");

        JsonNode observationDocument =
                documents.get("observations");

        JsonNode forecastDocument =
                documents.get("forecasts");

        JsonNode geographies =
                geographyDocument.path("geographies");

        require(
                geographies.isArray()
                        && geographies.size() > 0,
                "Invalid fuel geographic inventory"
        );

        Set<String> geographyIds = new HashSet<>();

        for (JsonNode geography : geographies) {

            require(
                    geographyIds.add(
                            requiredText(
                                    geography,
                                    "geography_id"
                            )
                    ),
                    "Duplicate fuel geography"
            );
        }

        require(
                geographies.size()
                        == requiredCount(
                        geographyDocument,
                        "records"
                )
                        && geographies.size()
                        == requiredCount(
                        summary,
                        "geographic_entities"
                ),
                "Fuel geography count mismatch"
        );

        for (JsonNode geography : geographies) {

            JsonNode parent = geography.path(
                    "parent_geography_id"
            );

            require(
                    parent.isNull()
                            || (
                            parent.isString()
                                    && geographyIds.contains(
                                    parent.asString()
                            )
                    ),
                    "Unresolved fuel geographic parent"
            );
        }

        JsonNode series =
                observationDocument.path("series");

        require(
                series.isArray() && series.size() > 0,
                "Invalid fuel series inventory"
        );

        Map<String, JsonNode> seriesByKey =
                new HashMap<>();

        long weeklySeries = 0;

        long monthlySeries = 0;

        long weeklyObservations = 0;

        long monthlyObservations = 0;

        long missingObservations = 0;

        for (JsonNode item : series) {

            String frequency = requiredText(
                    item,
                    "frequency"
            );

            require(
                    frequency.equals("weekly")
                            || frequency.equals("monthly"),
                    "Invalid fuel series frequency"
            );

            String key = seriesKey(item);

            require(
                    seriesByKey.putIfAbsent(key, item) == null,
                    "Duplicate fuel observation series"
            );

            require(
                    geographyIds.contains(
                            requiredText(item, "geography_id")
                    ),
                    "Unknown fuel observation geography"
            );

            JsonNode observations =
                    item.path("observations");

            require(
                    observations.isArray()
                            && observations.size() > 0,
                    "Invalid fuel observation history"
            );

            require(
                    observations.size()
                            == requiredCount(
                            item,
                            "observation_count"
                    ),
                    "Fuel observation count mismatch"
            );

            long missing = 0;

            for (JsonNode observation : observations) {

                require(
                        observation.isArray()
                                && observation.size() == 2
                                && observation.get(0).isString(),
                        "Invalid fuel observation format"
                );

                JsonNode price = observation.get(1);

                if (price.isNull()) {

                    missing++;

                } else {

                    require(
                            price.isNumber()
                                    && Double.isFinite(
                                    price.asDouble()
                            )
                                    && price.asDouble() > 0,
                            "Invalid observed fuel price"
                    );
                }
            }

            require(
                    missing == requiredCount(
                            item,
                            "missing_observations"
                    ),
                    "Missing fuel observation count mismatch"
            );

            missingObservations += missing;

            if (frequency.equals("weekly")) {

                weeklySeries++;

                weeklyObservations += observations.size();

            } else {

                monthlySeries++;

                monthlyObservations += observations.size();
            }
        }

        long totalObservations =
                weeklyObservations + monthlyObservations;

        require(
                series.size()
                        == requiredCount(
                        observationDocument,
                        "series_count"
                ),
                "Fuel series count mismatch"
        );

        require(
                weeklySeries
                        == requiredCount(summary, "weekly_series")
                        && monthlySeries
                        == requiredCount(summary, "monthly_series"),
                "Frequency series count mismatch"
        );

        require(
                weeklyObservations
                        == requiredCount(
                        summary,
                        "weekly_observations"
                )
                        && monthlyObservations
                        == requiredCount(
                        summary,
                        "monthly_observations"
                ),
                "Frequency observation count mismatch"
        );

        require(
                totalObservations
                        == requiredCount(
                        summary,
                        "total_observations"
                )
                        && totalObservations
                        == requiredCount(
                        observationDocument,
                        "records"
                ),
                "Total fuel observation count mismatch"
        );

        require(
                missingObservations
                        == requiredCount(
                        summary,
                        "missing_observations"
                ),
                "Missing historical price count mismatch"
        );

        require(
                forecastDocument.path(
                        "prediction_intervals_published"
                ).isBoolean()
                        && !forecastDocument.path(
                        "prediction_intervals_published"
                ).asBoolean(),
                "Unsupported fuel prediction intervals"
        );

        JsonNode forecasts =
                forecastDocument.path("forecasts");

        require(
                forecasts.isArray()
                        && forecasts.size() > 0,
                "Invalid fuel forecast inventory"
        );

        Set<String> forecastKeys = new HashSet<>();

        long weeklyForecasts = 0;

        long monthlyForecasts = 0;

        for (JsonNode forecast : forecasts) {

            String frequency = requiredText(
                    forecast,
                    "frequency"
            );

            String key = seriesKey(forecast);

            JsonNode source = seriesByKey.get(key);

            require(
                    source != null,
                    "Forecast references unknown fuel series"
            );

            require(
                    requiredText(
                            forecast,
                            "indicator_id"
                    ).equals(
                            requiredText(
                                    source,
                                    "indicator_id"
                            )
                    ),
                    "Forecast indicator mismatch"
            );

            require(
                    requiredText(
                            forecast,
                            "geography_id"
                    ).equals(
                            requiredText(
                                    source,
                                    "geography_id"
                            )
                    ),
                    "Forecast geography mismatch"
            );

            long horizon = requiredCount(
                    forecast,
                    "horizon"
            );

            require(
                    horizon > 0,
                    "Invalid fuel forecast horizon"
            );

            require(
                    forecastKeys.add(
                            key + ":" + horizon
                    ),
                    "Duplicate fuel forecast"
            );

            JsonNode price = forecast.path(
                    "forecast_usd_per_gallon"
            );

            require(
                    price.isNumber()
                            && Double.isFinite(
                            price.asDouble()
                    )
                            && price.asDouble() > 0,
                    "Invalid forecast fuel price"
            );

            JsonNode interval = forecast.path(
                    "prediction_interval_available"
            );

            require(
                    interval.isBoolean()
                            && !interval.asBoolean(),
                    "Unexpected forecast prediction interval"
            );

            if (frequency.equals("weekly")) {

                weeklyForecasts++;

            } else {

                monthlyForecasts++;
            }
        }

        require(
                weeklyForecasts
                        == requiredCount(
                        summary,
                        "weekly_forecasts"
                )
                        && monthlyForecasts
                        == requiredCount(
                        summary,
                        "monthly_forecasts"
                ),
                "Frequency forecast count mismatch"
        );

        require(
                forecasts.size()
                        == requiredCount(
                        summary,
                        "total_forecasts"
                )
                        && forecasts.size()
                        == requiredCount(
                        forecastDocument,
                        "records"
                ),
                "Total fuel forecast count mismatch"
        );
    }

    private static String seriesKey(JsonNode node) {

        return requiredText(node, "frequency")
                + ":"
                + requiredText(node, "source_series_id");
    }

    private static byte[] readBounded(Path path)
            throws IOException {

        require(
                Files.isRegularFile(path),
                "Missing fuel publication file: "
                        + path.getFileName()
        );

        try (InputStream input =
                     Files.newInputStream(path)) {

            byte[] content = input.readNBytes(
                    MAX_FILE_BYTES + 1
            );

            require(
                    content.length > 0
                            && content.length <= MAX_FILE_BYTES,
                    "Invalid fuel publication file size"
            );

            return content;
        }
    }

    private static String requiredText(
            JsonNode node,
            String field
    ) {

        JsonNode value = node.path(field);

        require(
                value.isString()
                        && !value.asString().isBlank(),
                "Missing publication field: " + field
        );

        return value.asString();
    }

    private static long requiredCount(
            JsonNode node,
            String field
    ) {

        JsonNode value = node.path(field);

        require(
                value.isIntegralNumber()
                        && value.canConvertToLong()
                        && value.asLong() >= 0,
                "Invalid publication count: " + field
        );

        return value.asLong();
    }

    private static void requireChecksum(
            String value,
            String field
    ) {

        require(
                value.matches("[a-f0-9]{64}"),
                "Invalid " + field
        );
    }

    private static String checksum(byte[] content) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            return HexFormat.of().formatHex(
                    digest.digest(content)
            );

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 unavailable",
                    exception
            );
        }
    }

    private static void require(
            boolean condition,
            String message
    ) {

        if (!condition) {

            throw new IllegalStateException(message);
        }
    }
}