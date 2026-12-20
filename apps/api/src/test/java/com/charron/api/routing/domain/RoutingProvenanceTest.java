package com.charron.api.routing.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RoutingProvenanceTest {

    private static final Instant CALCULATED_AT =
            Instant.parse("2026-12-19T23:00:00Z");

    @Test
    void preservesProviderAndDatasetIdentity() {

        var provenance = new RoutingProvenance(
                "valhalla",
                Optional.of("3.9.3-266e7d5da"),
                Optional.of("colorado-2026-12-19"),
                CALCULATED_AT
        );

        assertEquals(
                "valhalla",
                provenance.provider()
        );

        assertEquals(
                Optional.of("3.9.3-266e7d5da"),
                provenance.providerVersion()
        );

        assertEquals(
                Optional.of("colorado-2026-12-19"),
                provenance.datasetReference()
        );

        assertEquals(
                CALCULATED_AT,
                provenance.calculatedAt()
        );
    }

    @Test
    void acceptsUnknownVersionAndDataset() {

        var provenance = new RoutingProvenance(
                "valhalla",
                Optional.empty(),
                Optional.empty(),
                CALCULATED_AT
        );

        assertTrue(
                provenance.providerVersion().isEmpty()
        );

        assertTrue(
                provenance.datasetReference().isEmpty()
        );
    }

    @Test
    void normalizesTextValues() {

        var provenance = new RoutingProvenance(
                " valhalla ",
                Optional.of(" 3.9.3 "),
                Optional.of(" colorado "),
                CALCULATED_AT
        );

        assertEquals(
                "valhalla",
                provenance.provider()
        );

        assertEquals(
                Optional.of("3.9.3"),
                provenance.providerVersion()
        );

        assertEquals(
                Optional.of("colorado"),
                provenance.datasetReference()
        );
    }

    @Test
    void rejectsBlankProvider() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoutingProvenance(
                        " ",
                        Optional.empty(),
                        Optional.empty(),
                        CALCULATED_AT
                )
        );
    }

    @Test
    void rejectsBlankDatasetReference() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoutingProvenance(
                        "valhalla",
                        Optional.empty(),
                        Optional.of(" "),
                        CALCULATED_AT
                )
        );
    }

    @Test
    void rejectsMissingCalculationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new RoutingProvenance(
                        "valhalla",
                        Optional.empty(),
                        Optional.empty(),
                        null
                )
        );
    }
}