package com.charron.api.location.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OperationalLocationTest {

    private static final UUID LOCATION_ID =
            UUID.randomUUID();

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID REFERENCE_ID =
            UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-01T12:00:00Z");

    private static final GeographicCoordinates COORDINATES =
            new GeographicCoordinates(
                    39.7392,
                    -104.9903
            );

    @Test
    void createsCompleteOperationalLocation() {

        var location = new OperationalLocation(
                LOCATION_ID,
                ORGANIZATION_ID,
                REFERENCE_ID,
                "Denver Distribution Center",
                LocationType.DISTRIBUTION_CENTER,
                "100 Example Street",
                "Building A",
                "Denver",
                "CO",
                "80201",
                "US",
                COORDINATES,
                CoordinateSource.USER_PROVIDED,
                CREATED_AT,
                CREATED_AT
        );

        assertEquals(LOCATION_ID, location.id());
        assertEquals(ORGANIZATION_ID, location.organizationId());
        assertEquals(REFERENCE_ID, location.geographicReferenceId());

        assertEquals(
                "Denver Distribution Center",
                location.name()
        );

        assertEquals(
                LocationType.DISTRIBUTION_CENTER,
                location.locationType()
        );

        assertEquals("100 Example Street", location.streetAddress());
        assertEquals("Building A", location.streetAddressLine2());
        assertEquals("Denver", location.city());
        assertEquals("CO", location.stateProvince());
        assertEquals("80201", location.postalCode());
        assertEquals("US", location.countryCode());
        assertEquals(COORDINATES, location.coordinates());

        assertEquals(
                CoordinateSource.USER_PROVIDED,
                location.coordinateSource()
        );

        assertEquals(CREATED_AT, location.createdAt());
        assertEquals(CREATED_AT, location.updatedAt());
    }

    @Test
    void supportsLocationsWithoutConventionalAddresses() {

        var location = location(
                "Remote Staging Area",
                null,
                null,
                null,
                null,
                null,
                "US",
                CREATED_AT
        );

        assertNull(location.geographicReferenceId());
        assertNull(location.streetAddress());
        assertNull(location.streetAddressLine2());
        assertNull(location.city());
        assertNull(location.stateProvince());
        assertNull(location.postalCode());

        assertEquals(COORDINATES, location.coordinates());
    }

    @Test
    void normalizesTextFields() {

        var location = location(
                "  Remote Staging Area  ",
                "  Example Street  ",
                "   ",
                "  Denver  ",
                "  CO  ",
                "  08021  ",
                "  US  ",
                CREATED_AT
        );

        assertEquals("Remote Staging Area", location.name());
        assertEquals("Example Street", location.streetAddress());
        assertNull(location.streetAddressLine2());
        assertEquals("Denver", location.city());
        assertEquals("CO", location.stateProvince());
        assertEquals("08021", location.postalCode());
        assertEquals("US", location.countryCode());
    }

    @Test
    void supportsInternationalPostalCodes() {

        var location = location(
                "International Location",
                null,
                null,
                null,
                null,
                "SW1A 1AA",
                "GB",
                CREATED_AT
        );

        assertEquals("SW1A 1AA", location.postalCode());
        assertEquals("GB", location.countryCode());
    }

    @Test
    void rejectsMissingOrBlankNames() {

        for (String name : new String[]{null, "", "   "}) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> location(
                            name,
                            null,
                            null,
                            null,
                            null,
                            null,
                            "US",
                            CREATED_AT
                    )
            );
        }
    }

    @Test
    void rejectsInvalidCountryCodes() {

        for (String country : new String[]{
                null, "", "U", "USA", "us", "U1", "12"
        }) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> location(
                            "Location",
                            null,
                            null,
                            null,
                            null,
                            null,
                            country,
                            CREATED_AT
                    )
            );
        }
    }

    @Test
    void acceptsMaximumSupportedTextLengths() {

        var location = location(
                "A".repeat(255),
                "A".repeat(255),
                "A".repeat(255),
                "A".repeat(150),
                "A".repeat(100),
                "A".repeat(30),
                "US",
                CREATED_AT
        );

        assertEquals(255, location.name().length());
        assertEquals(255, location.streetAddress().length());
        assertEquals(255, location.streetAddressLine2().length());
        assertEquals(150, location.city().length());
        assertEquals(100, location.stateProvince().length());
        assertEquals(30, location.postalCode().length());
    }

    @Test
    void rejectsExcessiveTextLengths() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> location(
                                "A".repeat(256),
                                null, null, null, null, null,
                                "US", CREATED_AT
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> location(
                                "Location",
                                "A".repeat(256),
                                null, null, null, null,
                                "US", CREATED_AT
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> location(
                                "Location",
                                null,
                                "A".repeat(256),
                                null, null, null,
                                "US", CREATED_AT
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> location(
                                "Location",
                                null, null,
                                "A".repeat(151),
                                null, null,
                                "US", CREATED_AT
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> location(
                                "Location",
                                null, null, null,
                                "A".repeat(101),
                                null,
                                "US", CREATED_AT
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> location(
                                "Location",
                                null, null, null, null,
                                "A".repeat(31),
                                "US", CREATED_AT
                        )
                )
        );
    }

    @Test
    void rejectsUpdateTimestampBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> location(
                        "Location",
                        null, null, null, null, null,
                        "US",
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void acceptsUpdateTimestampAfterCreation() {

        Instant updatedAt = CREATED_AT.plusSeconds(60);

        var location = location(
                "Location",
                null, null, null, null, null,
                "US",
                updatedAt
        );

        assertEquals(CREATED_AT, location.createdAt());
        assertEquals(updatedAt, location.updatedAt());
    }

    @Test
    void rejectsMissingRequiredDomainValues() {

        assertAll(
                () -> assertThrows(
                        NullPointerException.class,
                        () -> requiredValues(
                                null,
                                ORGANIZATION_ID,
                                LocationType.STAGING_AREA,
                                COORDINATES,
                                CoordinateSource.USER_PROVIDED,
                                CREATED_AT,
                                CREATED_AT
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> requiredValues(
                                LOCATION_ID,
                                null,
                                LocationType.STAGING_AREA,
                                COORDINATES,
                                CoordinateSource.USER_PROVIDED,
                                CREATED_AT,
                                CREATED_AT
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> requiredValues(
                                LOCATION_ID,
                                ORGANIZATION_ID,
                                null,
                                COORDINATES,
                                CoordinateSource.USER_PROVIDED,
                                CREATED_AT,
                                CREATED_AT
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> requiredValues(
                                LOCATION_ID,
                                ORGANIZATION_ID,
                                LocationType.STAGING_AREA,
                                null,
                                CoordinateSource.USER_PROVIDED,
                                CREATED_AT,
                                CREATED_AT
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> requiredValues(
                                LOCATION_ID,
                                ORGANIZATION_ID,
                                LocationType.STAGING_AREA,
                                COORDINATES,
                                null,
                                CREATED_AT,
                                CREATED_AT
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> requiredValues(
                                LOCATION_ID,
                                ORGANIZATION_ID,
                                LocationType.STAGING_AREA,
                                COORDINATES,
                                CoordinateSource.USER_PROVIDED,
                                null,
                                CREATED_AT
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> requiredValues(
                                LOCATION_ID,
                                ORGANIZATION_ID,
                                LocationType.STAGING_AREA,
                                COORDINATES,
                                CoordinateSource.USER_PROVIDED,
                                CREATED_AT,
                                null
                        )
                )
        );
    }

    @Test
    void supportsEveryLocationTypeAndCoordinateSource() {

        for (LocationType type : LocationType.values()) {

            for (CoordinateSource source
                    : CoordinateSource.values()) {

                var location = requiredValues(
                        LOCATION_ID,
                        ORGANIZATION_ID,
                        type,
                        COORDINATES,
                        source,
                        CREATED_AT,
                        CREATED_AT
                );

                assertEquals(type, location.locationType());
                assertEquals(source, location.coordinateSource());
            }
        }
    }

    private OperationalLocation location(
            String name,
            String streetAddress,
            String streetAddressLine2,
            String city,
            String stateProvince,
            String postalCode,
            String countryCode,
            Instant updatedAt
    ) {

        return new OperationalLocation(
                LOCATION_ID,
                ORGANIZATION_ID,
                null,
                name,
                LocationType.STAGING_AREA,
                streetAddress,
                streetAddressLine2,
                city,
                stateProvince,
                postalCode,
                countryCode,
                COORDINATES,
                CoordinateSource.USER_PROVIDED,
                CREATED_AT,
                updatedAt
        );
    }

    private OperationalLocation requiredValues(
            UUID id,
            UUID organizationId,
            LocationType type,
            GeographicCoordinates coordinates,
            CoordinateSource source,
            Instant createdAt,
            Instant updatedAt
    ) {

        return new OperationalLocation(
                id,
                organizationId,
                null,
                "Test Location",
                type,
                null,
                null,
                null,
                null,
                null,
                "US",
                coordinates,
                source,
                createdAt,
                updatedAt
        );
    }
}