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

import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class FreightIntelligenceService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    FreightIntelligenceService.class
            );

    private static final Set<String> SUPPORTED_PUBLICATION_VERSIONS =
            Set.of(
                    "1.0.0",
                    "1.1.0",
                    "1.2.0"
            );

    private static final int MAX_FILE_BYTES =
            8 * 1024 * 1024;

    private static final Map<String, String> SECTION_FILES =
            Map.of(
                    "seasonal", "seasonal.json",
                    "directional", "directional.json",
                    "market_pressure", "market-pressure.json",
                    "gateways", "gateways.json"
            );

    private static final Map<String, Map<String, Integer>>
            VERSION_DATASET_COUNTS = Map.of(
                    "1.0.0", Map.of(
                            "seasonal", 4,
                            "directional", 2,
                            "market_pressure", 1,
                            "gateways", 4
                    ),
                    "1.1.0", Map.of(
                            "seasonal", 5,
                            "directional", 3,
                            "market_pressure", 1,
                            "gateways", 4
                    ),
                    "1.2.0", Map.of(
                            "seasonal", 5,
                            "directional", 4,
                            "market_pressure", 1,
                            "gateways", 4
                    )
            );

    private static final Set<String> AVAILABLE_RESOURCES =
            Set.of(
                    "publication",
                    "seasonal",
                    "directional",
                    "market-pressure",
                    "gateways"
            );

    private final String publicationDirectory;

    private final String expectedManifestChecksum;

    private final JsonMapper mapper = new JsonMapper();

    private volatile Map<String, byte[]> publication;

    public FreightIntelligenceService(
            @Value(
                    "${charron.intelligence.freight.publication-directory:}"
            )
            String publicationDirectory,

            @Value(
                    "${charron.intelligence.freight.manifest-sha256:}"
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

        return AVAILABLE_RESOURCES.contains(resource);
    }

    public Optional<byte[]> findResource(
            String resource
    ) {

        if (!supportsResource(resource)) {

            return Optional.empty();
        }

        Map<String, byte[]> loaded =
                loadPublication();

        byte[] content = loaded.get(resource);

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

                Map<String, byte[]> validated =
                        readPublication();

                publication = Map.copyOf(validated);

                return publication;

            } catch (IOException | RuntimeException exception) {

                LOGGER.warn(
                        "Freight intelligence publication "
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
                "Publication directory unavailable"
        );

        byte[] manifestBytes = readBounded(
                directory.resolve("publication.json")
        );

        require(
                checksum(manifestBytes)
                        .equals(expectedManifestChecksum),
                "Publication manifest checksum mismatch"
        );

        JsonNode manifest = mapper.readTree(
                manifestBytes
        );

        require(
                manifest != null && manifest.isObject(),
                "Invalid publication manifest"
        );

        String publicationVersion = requiredText(
                manifest,
                "publication_version"
        );

        require(
                SUPPORTED_PUBLICATION_VERSIONS.contains(
                        publicationVersion
                ),
                "Unsupported publication version"
        );

        Map<String, Integer> expectedDatasetCounts =
                VERSION_DATASET_COUNTS.get(
                        publicationVersion
                );

        String publicationId = requiredText(
                manifest,
                "publication_id"
        );

        String catalogId = requiredText(
                manifest,
                "catalog_id"
        );

        String releaseId = requiredText(
                manifest,
                "release_id"
        );

        requireChecksum(
                publicationId,
                "Publication ID"
        );

        requireChecksum(
                catalogId,
                "Catalog ID"
        );

        requireChecksum(
                releaseId,
                "Release ID"
        );

        requireChecksum(
                requiredText(
                        manifest,
                        "recipe_fingerprint"
                ),
                "Recipe fingerprint"
        );

        JsonNode sections = manifest.path("sections");

        require(
                sections.isArray()
                        && sections.size()
                        == SECTION_FILES.size(),
                "Unexpected publication sections"
        );

        Map<String, byte[]> resources =
                new HashMap<>();

        resources.put(
                "publication",
                manifestBytes
        );

        long totalRecords = 0;

        long totalBytes = 0;

        long totalDatasets = 0;

        for (JsonNode entry : sections) {

            String section = requiredText(
                    entry,
                    "section"
            );

            String filename = SECTION_FILES.get(
                    section
            );

            require(
                    filename != null,
                    "Unknown publication section"
            );

            require(
                    filename.equals(
                            requiredText(entry, "file")
                    ),
                    "Unexpected section filename"
            );

            String resourceName = section.replace(
                    '_',
                    '-'
            );

            require(
                    !resources.containsKey(resourceName),
                    "Duplicate publication section"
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
                    "Section size mismatch"
            );

            require(
                    checksum(content)
                            .equals(expectedChecksum),
                    "Section checksum mismatch: " + section
            );

            JsonNode document = mapper.readTree(
                    content
            );

            require(
                    document != null && document.isObject(),
                    "Invalid section document"
            );

            require(
                    publicationVersion.equals(
                            requiredText(
                                    document,
                                    "publication_version"
                            )
                    ),
                    "Section version mismatch"
            );

            require(
                    catalogId.equals(
                            requiredText(
                                    document,
                                    "catalog_id"
                            )
                    ),
                    "Section catalog mismatch"
            );

            require(
                    releaseId.equals(
                            requiredText(
                                    document,
                                    "release_id"
                            )
                    ),
                    "Section release mismatch"
            );

            require(
                    section.equals(
                            requiredText(
                                    document,
                                    "section"
                            )
                    ),
                    "Section identity mismatch"
            );

            JsonNode datasets = document.path(
                    "datasets"
            );

            require(
                    datasets.isObject(),
                    "Invalid section datasets"
            );

            require(
                    datasets.size()
                            == expectedDatasetCounts.get(section),
                    "Unexpected section dataset count"
            );

            require(
                    datasets.size()
                            == requiredCount(
                            entry,
                            "datasets"
                    ),
                    "Manifest dataset count mismatch"
            );

            long sectionRecords = 0;

            for (JsonNode dataset : datasets) {

                JsonNode records = dataset.path(
                        "records"
                );

                require(
                        records.isArray(),
                        "Invalid dataset records"
                );

                require(
                        records.size()
                                == requiredCount(
                                dataset,
                                "published_records"
                        ),
                        "Dataset record count mismatch"
                );

                sectionRecords += records.size();
            }

            require(
                    sectionRecords
                            == requiredCount(
                            entry,
                            "records"
                    ),
                    "Section record count mismatch"
            );

            resources.put(
                    resourceName,
                    content
            );

            totalRecords += sectionRecords;

            totalDatasets += datasets.size();

            totalBytes += content.length;
        }

        JsonNode summary = manifest.path("summary");

        require(
                requiredCount(summary, "sections")
                        == SECTION_FILES.size(),
                "Publication section count mismatch"
        );

        require(
                requiredCount(summary, "source_products")
                        == totalDatasets,
                "Publication product count mismatch"
        );

        require(
                requiredCount(summary, "published_records")
                        == totalRecords,
                "Publication record count mismatch"
        );

        require(
                requiredCount(summary, "payload_bytes")
                        == totalBytes,
                "Publication payload size mismatch"
        );

        require(
                resources.keySet()
                        .equals(AVAILABLE_RESOURCES),
                "Incomplete publication"
        );

        LOGGER.info(
                "Loaded freight intelligence publication {} "
                        + "with {} records across {} datasets.",
                publicationId,
                totalRecords,
                totalDatasets
        );

        return resources;
    }

    private static byte[] readBounded(Path path)
            throws IOException {

        require(
                Files.isRegularFile(path),
                "Missing publication file: "
                        + path.getFileName()
        );

        try (InputStream input =
                     Files.newInputStream(path)) {

            byte[] content = input.readNBytes(
                    MAX_FILE_BYTES + 1
            );

            require(
                    content.length <= MAX_FILE_BYTES,
                    "Publication file exceeds size limit"
            );

            require(
                    content.length > 0,
                    "Empty publication file"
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
                value.isTextual()
                        && !value.asText().isBlank(),
                "Missing publication field: " + field
        );

        return value.asText();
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