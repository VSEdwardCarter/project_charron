package com.charron.api.security.organization.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrganizationTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant UPDATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void createsValidOrganization() {

        Organization organization = createOrganization(
                "Example Logistics",
                OrganizationStatus.ACTIVE
        );

        assertEquals(ORGANIZATION_ID, organization.id());
        assertEquals("Example Logistics", organization.name());
        assertEquals(
                OrganizationStatus.ACTIVE,
                organization.status()
        );
        assertEquals(CREATED_AT, organization.createdAt());
        assertEquals(UPDATED_AT, organization.updatedAt());
        assertTrue(organization.isActive());
    }

    @Test
    void trimsOrganizationName() {

        Organization organization = createOrganization(
                "  Example Logistics  ",
                OrganizationStatus.ACTIVE
        );

        assertEquals("Example Logistics", organization.name());
    }

    @Test
    void rejectsMissingOrganizationId() {

        assertThrows(
                NullPointerException.class,
                () -> new Organization(
                        null,
                        "Example Logistics",
                        OrganizationStatus.ACTIVE,
                        CREATED_AT,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingOrganizationName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createOrganization(
                        null,
                        OrganizationStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsBlankOrganizationName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createOrganization(
                        "   ",
                        OrganizationStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsExcessiveOrganizationNameLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createOrganization(
                        "a".repeat(256),
                        OrganizationStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsMissingStatus() {

        assertThrows(
                NullPointerException.class,
                () -> createOrganization(
                        "Example Logistics",
                        null
                )
        );
    }

    @Test
    void rejectsMissingCreationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new Organization(
                        ORGANIZATION_ID,
                        "Example Logistics",
                        OrganizationStatus.ACTIVE,
                        null,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingUpdateTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new Organization(
                        ORGANIZATION_ID,
                        "Example Logistics",
                        OrganizationStatus.ACTIVE,
                        CREATED_AT,
                        null
                )
        );
    }

    @Test
    void rejectsUpdateBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new Organization(
                        ORGANIZATION_ID,
                        "Example Logistics",
                        OrganizationStatus.ACTIVE,
                        CREATED_AT,
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void permitsEqualCreationAndUpdateTimestamps() {

        assertDoesNotThrow(
                () -> new Organization(
                        ORGANIZATION_ID,
                        "Example Logistics",
                        OrganizationStatus.ACTIVE,
                        CREATED_AT,
                        CREATED_AT
                )
        );
    }

    @Test
    void suspendedOrganizationIsNotActive() {

        assertFalse(
                createOrganization(
                        "Example Logistics",
                        OrganizationStatus.SUSPENDED
                ).isActive()
        );
    }

    @Test
    void deactivatedOrganizationIsNotActive() {

        assertFalse(
                createOrganization(
                        "Example Logistics",
                        OrganizationStatus.DEACTIVATED
                ).isActive()
        );
    }

    private Organization createOrganization(
            String name,
            OrganizationStatus status
    ) {

        return new Organization(
                ORGANIZATION_ID,
                name,
                status,
                CREATED_AT,
                UPDATED_AT
        );
    }
}