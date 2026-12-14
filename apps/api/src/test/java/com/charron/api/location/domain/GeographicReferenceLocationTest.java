package com.charron.api.location.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GeographicReferenceLocationTest {

    private static final UUID ID =
            UUID.randomUUID();

    private static final GeographicCoordinates COORDINATES =
            new GeographicCoordinates(
                    39.7392,
                    -104.9903
            );

    @Test
    void createsValidGeographicReference() {

        GeographicReferenceLocation location =
                validLocation();

        assertEquals(ID, location.id());
        assertEquals("Denver", location.name());
        assertEquals("US", location.countryCode());
        assertEquals("Colorado", location.stateProvince());
        assertEquals(COORDINATES, location.coordinates());
        assertEquals("TEST", location.sourceSystem());
        assertEquals("DENVER-001", location.sourceReference());
    }

    @Test
    void normalizesTextFields() {

        GeographicReferenceLocation location =
                new GeographicReferenceLocation(
                        ID,
                        " Denver ",
                        " US ",
                        " Colorado ",
                        COORDINATES,
                        " TEST ",
                        " DENVER-001 "
                );

        assertEquals("Denver", location.name());
        assertEquals("US", location.countryCode());
        assertEquals("Colorado", location.stateProvince());
        assertEquals("TEST", location.sourceSystem());
        assertEquals("DENVER-001", location.sourceReference());
    }

    @Test
    void permitsMissingStateProvince() {

        GeographicReferenceLocation location =
                new GeographicReferenceLocation(
                        ID,
                        "Denver",
                        "US",
                        null,
                        COORDINATES,
                        "TEST",
                        "DENVER-001"
                );

        assertNull(location.stateProvince());
    }

    @Test
    void normalizesBlankStateProvinceToNull() {

        GeographicReferenceLocation location =
                new GeographicReferenceLocation(
                        ID,
                        "Denver",
                        "US",
                        "   ",
                        COORDINATES,
                        "TEST",
                        "DENVER-001"
                );

        assertNull(location.stateProvince());
    }

    @Test
    void rejectsMissingId() {

        assertThrows(
                NullPointerException.class,
                () -> new GeographicReferenceLocation(
                        null,
                        "Denver",
                        "US",
                        "Colorado",
                        COORDINATES,
                        "TEST",
                        "DENVER-001"
                )
        );
    }

    @Test
    void rejectsMissingCoordinates() {

        assertThrows(
                NullPointerException.class,
                () -> new GeographicReferenceLocation(
                        ID,
                        "Denver",
                        "US",
                        "Colorado",
                        null,
                        "TEST",
                        "DENVER-001"
                )
        );
    }

    @Test
    void rejectsMissingOrBlankName() {

        for (String name : new String[]{
                null, "", "   "
        }) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeographicReferenceLocation(
                            ID,
                            name,
                            "US",
                            "Colorado",
                            COORDINATES,
                            "TEST",
                            "DENVER-001"
                    )
            );
        }
    }

    @Test
    void rejectsInvalidCountryCodes() {

        for (String country : new String[]{
                null, "", "U", "USA", "us", "12", "U1"
        }) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeographicReferenceLocation(
                            ID,
                            "Denver",
                            country,
                            "Colorado",
                            COORDINATES,
                            "TEST",
                            "DENVER-001"
                    )
            );
        }
    }

    @Test
    void rejectsMissingSourceSystem() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicReferenceLocation(
                        ID,
                        "Denver",
                        "US",
                        "Colorado",
                        COORDINATES,
                        null,
                        "DENVER-001"
                )
        );
    }

    @Test
    void rejectsMissingSourceReference() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicReferenceLocation(
                        ID,
                        "Denver",
                        "US",
                        "Colorado",
                        COORDINATES,
                        "TEST",
                        " "
                )
        );
    }

    @Test
    void acceptsMaximumFieldLengths() {

        assertDoesNotThrow(() ->
                new GeographicReferenceLocation(
                        ID,
                        "N".repeat(255),
                        "US",
                        "S".repeat(100),
                        COORDINATES,
                        "T".repeat(100),
                        "R".repeat(255)
                )
        );
    }

    @Test
    void rejectsExcessiveNameLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicReferenceLocation(
                        ID,
                        "N".repeat(256),
                        "US",
                        "Colorado",
                        COORDINATES,
                        "TEST",
                        "DENVER-001"
                )
        );
    }

    @Test
    void rejectsExcessiveStateProvinceLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicReferenceLocation(
                        ID,
                        "Denver",
                        "US",
                        "S".repeat(101),
                        COORDINATES,
                        "TEST",
                        "DENVER-001"
                )
        );
    }

    @Test
    void rejectsExcessiveSourceSystemLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicReferenceLocation(
                        ID,
                        "Denver",
                        "US",
                        "Colorado",
                        COORDINATES,
                        "T".repeat(101),
                        "DENVER-001"
                )
        );
    }

    @Test
    void rejectsExcessiveSourceReferenceLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicReferenceLocation(
                        ID,
                        "Denver",
                        "US",
                        "Colorado",
                        COORDINATES,
                        "TEST",
                        "R".repeat(256)
                )
        );
    }

    @Test
    void geographicReferencesHaveValueEquality() {

        assertEquals(
                validLocation(),
                validLocation()
        );
    }

    private GeographicReferenceLocation validLocation() {

        return new GeographicReferenceLocation(
                ID,
                "Denver",
                "US",
                "Colorado",
                COORDINATES,
                "TEST",
                "DENVER-001"
        );
    }
}