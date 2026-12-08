package com.charron.api.security.organization.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrganizationProfileTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-04T12:00:00Z");

    @Test
    void createsValidProfile() {

        OrganizationProfile profile = createProfile(
                "Example Logistics LLC",
                "US",
                CREATED_AT
        );

        assertEquals(ORGANIZATION_ID, profile.organizationId());
        assertEquals("Example Logistics LLC", profile.legalName());
        assertEquals("US", profile.countryCode());
        assertEquals(CREATED_AT, profile.createdAt());
        assertEquals(CREATED_AT, profile.updatedAt());
    }

    @Test
    void normalizesLegalNameAndCountryCode() {

        OrganizationProfile profile = createProfile(
                "  Example Logistics LLC  ",
                " us ",
                CREATED_AT
        );

        assertEquals("Example Logistics LLC", profile.legalName());
        assertEquals("US", profile.countryCode());
    }

    @Test
    void rejectsNullLegalName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createProfile(null, "US", CREATED_AT)
        );
    }

    @Test
    void rejectsBlankLegalName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createProfile("   ", "US", CREATED_AT)
        );
    }

    @Test
    void rejectsExcessiveLegalNameLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createProfile(
                        "A".repeat(256),
                        "US",
                        CREATED_AT
                )
        );
    }

    @Test
    void rejectsInvalidCountryCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createProfile("Example", "ZZ", CREATED_AT)
        );
    }

    @Test
    void rejectsMissingCountryCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createProfile("Example", null, CREATED_AT)
        );
    }

    @Test
    void rejectsInvalidCountryCodeLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createProfile("Example", "USA", CREATED_AT)
        );
    }

    @Test
    void rejectsUpdateBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createProfile(
                        "Example",
                        "US",
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void permitsMissingOptionalAttributes() {

        OrganizationProfile profile = createProfile(
                "Example",
                "US",
                CREATED_AT
        );

        assertNull(profile.dbaName());
        assertNull(profile.businessStructure());
        assertNull(profile.streetAddress());
        assertNull(profile.streetAddressLine2());
        assertNull(profile.city());
        assertNull(profile.stateProvince());
        assertNull(profile.postalCode());
        assertNull(profile.businessPhone());
        assertNull(profile.businessEmail());
        assertNull(profile.website());
    }

    @Test
    void normalizesBlankOptionalAttributes() {

        OrganizationProfile profile = new OrganizationProfile(
                ORGANIZATION_ID,
                "Example Logistics",
                " ",
                " ",
                "US",
                " ",
                " ",
                " ",
                " ",
                " ",
                " ",
                " ",
                " ",
                CREATED_AT,
                CREATED_AT
        );

        assertNull(profile.dbaName());
        assertNull(profile.businessStructure());
        assertNull(profile.streetAddress());
        assertNull(profile.streetAddressLine2());
        assertNull(profile.city());
        assertNull(profile.stateProvince());
        assertNull(profile.postalCode());
        assertNull(profile.businessPhone());
        assertNull(profile.businessEmail());
        assertNull(profile.website());
    }

    @Test
    void rejectsMissingOrganizationId() {

        assertThrows(
                NullPointerException.class,
                () -> new OrganizationProfile(
                        null,
                        "Example",
                        null,
                        null,
                        "US",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        CREATED_AT,
                        CREATED_AT
                )
        );
    }

    private OrganizationProfile createProfile(
            String legalName,
            String countryCode,
            Instant updatedAt
    ) {

        return new OrganizationProfile(
                ORGANIZATION_ID,
                legalName,
                null,
                null,
                countryCode,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                CREATED_AT,
                updatedAt
        );
    }
}