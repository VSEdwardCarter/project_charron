package com.charron.api.security.organization.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrganizationRegistrationTest {

    private static final UUID REGISTRATION_ID =
            UUID.randomUUID();

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-04T12:00:00Z");

    @Test
    void createsValidRegistration() {

        OrganizationRegistration registration =
                createRegistration(
                        "USDOT",
                        "1234567",
                        "FMCSA",
                        CREATED_AT
                );

        assertEquals(REGISTRATION_ID, registration.id());
        assertEquals(ORGANIZATION_ID, registration.organizationId());
        assertEquals("USDOT", registration.registrationType());
        assertEquals("1234567", registration.registrationValue());
        assertEquals("FMCSA", registration.source());
        assertEquals(CREATED_AT, registration.createdAt());
        assertEquals(CREATED_AT, registration.updatedAt());
    }

    @Test
    void normalizesTypeSourceAndValue() {

        OrganizationRegistration registration =
                createRegistration(
                        " usdot ",
                        " 1234567 ",
                        " fmcsa ",
                        CREATED_AT
                );

        assertEquals("USDOT", registration.registrationType());
        assertEquals("1234567", registration.registrationValue());
        assertEquals("FMCSA", registration.source());
    }

    @Test
    void preservesRegistrationValueCapitalization() {

        OrganizationRegistration registration =
                createRegistration(
                        "CUSTOM",
                        "AbC123",
                        "MANUAL",
                        CREATED_AT
                );

        assertEquals("AbC123", registration.registrationValue());
    }

    @Test
    void permitsFutureRegistrationTypes() {

        OrganizationRegistration registration =
                createRegistration(
                        "STATE_REGISTRATION",
                        "202612345",
                        "STATE_REGISTRY",
                        CREATED_AT
                );

        assertEquals(
                "STATE_REGISTRATION",
                registration.registrationType()
        );

        assertEquals(
                "STATE_REGISTRY",
                registration.source()
        );
    }

    @Test
    void rejectsMissingRegistrationType() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createRegistration(
                        null,
                        "1234567",
                        "FMCSA",
                        CREATED_AT
                )
        );
    }

    @Test
    void rejectsBlankRegistrationValue() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createRegistration(
                        "USDOT",
                        " ",
                        "FMCSA",
                        CREATED_AT
                )
        );
    }

    @Test
    void rejectsMissingSource() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createRegistration(
                        "USDOT",
                        "1234567",
                        null,
                        CREATED_AT
                )
        );
    }

    @Test
    void rejectsExcessiveRegistrationTypeLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createRegistration(
                        "A".repeat(51),
                        "1234567",
                        "FMCSA",
                        CREATED_AT
                )
        );
    }

    @Test
    void rejectsExcessiveRegistrationValueLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createRegistration(
                        "USDOT",
                        "1".repeat(256),
                        "FMCSA",
                        CREATED_AT
                )
        );
    }

    @Test
    void rejectsExcessiveSourceLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createRegistration(
                        "USDOT",
                        "1234567",
                        "A".repeat(51),
                        CREATED_AT
                )
        );
    }

    @Test
    void rejectsUpdateBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createRegistration(
                        "USDOT",
                        "1234567",
                        "FMCSA",
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void rejectsMissingOrganizationId() {

        assertThrows(
                NullPointerException.class,
                () -> new OrganizationRegistration(
                        REGISTRATION_ID,
                        null,
                        "USDOT",
                        "1234567",
                        "FMCSA",
                        CREATED_AT,
                        CREATED_AT
                )
        );
    }

    private OrganizationRegistration createRegistration(
            String type,
            String value,
            String source,
            Instant updatedAt
    ) {

        return new OrganizationRegistration(
                REGISTRATION_ID,
                ORGANIZATION_ID,
                type,
                value,
                source,
                CREATED_AT,
                updatedAt
        );
    }
}