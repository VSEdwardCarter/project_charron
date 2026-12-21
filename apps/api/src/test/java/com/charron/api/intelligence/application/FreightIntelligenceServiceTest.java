package com.charron.api.intelligence.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;

import java.nio.file.Files;
import java.nio.file.Path;

import java.security.MessageDigest;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FreightIntelligenceServiceTest {

    private static final String IDENTIFIER =
            "a".repeat(64);

    @TempDir
    Path directory;

    @Test
    void missingConfigurationDoesNotPreventOperation() {

        FreightIntelligenceService service =
                new FreightIntelligenceService("", "");

        assertTrue(
                service.findResource("publication")
                        .isEmpty()
        );
    }

    @Test
    void validPublicationProvidesEveryResource()
            throws Exception {

        String checksum = createPublication();

        FreightIntelligenceService service =
                new FreightIntelligenceService(
                        directory.toString(),
                        checksum
                );

        for (String resource : List.of(
                "publication",
                "seasonal",
                "directional",
                "market-pressure",
                "gateways"
        )) {

            assertTrue(
                    service.findResource(resource)
                            .isPresent(),
                    resource
            );
        }
    }

    @Test
    void unknownResourcesAreRejected()
            throws Exception {

        FreightIntelligenceService service =
                new FreightIntelligenceService(
                        directory.toString(),
                        createPublication()
                );

        assertTrue(
                service.findResource("../publication.json")
                        .isEmpty()
        );

        assertTrue(
                service.findResource("unknown")
                        .isEmpty()
        );
    }

    @Test
    void incorrectManifestChecksumRejectsPublication()
            throws Exception {

        createPublication();

        FreightIntelligenceService service =
                new FreightIntelligenceService(
                        directory.toString(),
                        "b".repeat(64)
                );

        assertTrue(
                service.findResource("publication")
                        .isEmpty()
        );
    }

    @Test
    void corruptedSectionRejectsEntirePublication()
            throws Exception {

        String checksum = createPublication();

        Files.writeString(
                directory.resolve("seasonal.json"),
                "{}"
        );

        FreightIntelligenceService service =
                new FreightIntelligenceService(
                        directory.toString(),
                        checksum
                );

        assertTrue(
                service.findResource("seasonal")
                        .isEmpty()
        );

        assertTrue(
                service.findResource("directional")
                        .isEmpty()
        );
    }

    @Test
    void missingSectionRejectsEntirePublication()
            throws Exception {

        String checksum = createPublication();

        Files.delete(
                directory.resolve("gateways.json")
        );

        FreightIntelligenceService service =
                new FreightIntelligenceService(
                        directory.toString(),
                        checksum
                );

        assertTrue(
                service.findResource("publication")
                        .isEmpty()
        );
    }

    @Test
    void returnedContentCannotModifyCachedPublication()
            throws Exception {

        FreightIntelligenceService service =
                new FreightIntelligenceService(
                        directory.toString(),
                        createPublication()
                );

        byte[] original = service.findResource(
                "seasonal"
        ).orElseThrow();

        byte[] expected = original.clone();

        original[0] = 0;

        byte[] subsequent = service.findResource(
                "seasonal"
        ).orElseThrow();

        assertArrayEquals(
                expected,
                subsequent
        );
    }

    @Test
    void loadedPublicationRemainsStable()
            throws Exception {

        FreightIntelligenceService service =
                new FreightIntelligenceService(
                        directory.toString(),
                        createPublication()
                );

        byte[] original = service.findResource(
                "directional"
        ).orElseThrow();

        Files.writeString(
                directory.resolve("directional.json"),
                "{}"
        );

        assertArrayEquals(
                original,
                service.findResource("directional")
                        .orElseThrow()
        );
    }

    private String createPublication()
            throws Exception {

        Map<String, Integer> sections = Map.of(
                "seasonal", 4,
                "directional", 2,
                "market_pressure", 1,
                "gateways", 4
        );

        List<String> inventory =
                new ArrayList<>();

        long totalBytes = 0;

        long totalRecords = 0;

        long totalDatasets = 0;

        for (Map.Entry<String, Integer> entry
                : sections.entrySet()) {

            String section = entry.getKey();

            int count = entry.getValue();

            String filename = section.replace(
                    '_',
                    '-'
            ) + ".json";

            List<String> datasets =
                    new ArrayList<>();

            for (int index = 0; index < count; index++) {

                datasets.add(
                        """
                        "dataset_%d": {
                            "published_records": 1,
                            "records": [
                                {"value": 100}
                            ]
                        }
                        """.formatted(index)
                );
            }

            String document = """
                    {
                        "publication_version": "1.0.0",
                        "catalog_id": "%s",
                        "release_id": "%s",
                        "section": "%s",
                        "datasets": {
                            %s
                        }
                    }
                    """.formatted(
                    IDENTIFIER,
                    IDENTIFIER,
                    section,
                    String.join(",", datasets)
            );

            byte[] bytes = document.getBytes(
                    StandardCharsets.UTF_8
            );

            Files.write(
                    directory.resolve(filename),
                    bytes
            );

            inventory.add(
                    """
                    {
                        "section": "%s",
                        "file": "%s",
                        "datasets": %d,
                        "records": %d,
                        "bytes": %d,
                        "sha256": "%s"
                    }
                    """.formatted(
                            section,
                            filename,
                            count,
                            count,
                            bytes.length,
                            checksum(bytes)
                    )
            );

            totalBytes += bytes.length;

            totalRecords += count;

            totalDatasets += count;
        }

        String manifest = """
                {
                    "publication_version": "1.0.0",
                    "publication_id": "%s",
                    "catalog_id": "%s",
                    "release_id": "%s",
                    "recipe_fingerprint": "%s",
                    "sections": [
                        %s
                    ],
                    "summary": {
                        "sections": 4,
                        "source_products": %d,
                        "published_records": %d,
                        "payload_bytes": %d
                    }
                }
                """.formatted(
                IDENTIFIER,
                IDENTIFIER,
                IDENTIFIER,
                IDENTIFIER,
                String.join(",", inventory),
                totalDatasets,
                totalRecords,
                totalBytes
        );

        byte[] bytes = manifest.getBytes(
                StandardCharsets.UTF_8
        );

        Files.write(
                directory.resolve("publication.json"),
                bytes
        );

        return checksum(bytes);
    }

    private static String checksum(byte[] bytes)
            throws Exception {

        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(bytes)
        );
    }
}