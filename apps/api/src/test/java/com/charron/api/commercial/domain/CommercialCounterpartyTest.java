package com.charron.api.commercial.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommercialCounterpartyTest {

    private static final Instant CREATED =
            Instant.parse("2026-12-20T12:00:00Z");

    private static CommercialPartyIdentity identity(
            String name
    ) {

        return new CommercialPartyIdentity(
                name,
                "US",
                "00123456",
                "9876543",
                "Example Contact",
                "dispatch@example.com",
                "555-0100",
                "100 Example Street"
        );
    }

    @Test
    void preservesCommercialIdentity() {

        var identity = identity(
                "Example Freight Brokerage LLC"
        );

        assertEquals(
                "Example Freight Brokerage LLC",
                identity.companyName()
        );

        assertEquals("US", identity.countryCode());

        assertEquals("00123456", identity.mcNumber());

        assertEquals("9876543", identity.dotNumber());
    }

    @Test
    void normalizesSurroundingWhitespace() {

        var identity = new CommercialPartyIdentity(
                "  Example Transportation LLC  ",
                " us ",
                " 123456 ",
                null,
                "   ",
                null,
                null,
                null
        );

        assertEquals(
                "Example Transportation LLC",
                identity.companyName()
        );

        assertEquals("US", identity.countryCode());

        assertEquals("123456", identity.mcNumber());

        assertNull(identity.contactName());
    }

    @Test
    void supportsIncompleteCompanyInformation() {

        var identity = new CommercialPartyIdentity(
                "Example Grocery Distribution",
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );

        assertNull(identity.countryCode());

        assertNull(identity.mcNumber());

        assertNull(identity.dotNumber());

        assertNull(identity.billingAddress());
    }

    @Test
    void rejectsMissingCompanyName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity(null)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> identity("   ")
        );
    }

    @Test
    void rejectsExcessiveCompanyNameLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> identity("A".repeat(251))
        );
    }

    @Test
    void rejectsInvalidCountryCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommercialPartyIdentity(
                        "Example Company",
                        "U1",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void rejectsInvalidRegistrationNumber() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommercialPartyIdentity(
                        "Example Company",
                        "US",
                        "12ABC45",
                        null,
                        null,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void createsOrganizationOwnedCounterparty() {

        UUID organizationId = UUID.randomUUID();

        var counterparty = new CommercialCounterparty(
                UUID.randomUUID(),
                organizationId,
                "BROKER-001",
                identity("Example Brokerage LLC"),
                null,
                CREATED,
                CREATED
        );

        assertEquals(
                organizationId,
                counterparty.organizationId()
        );

        assertEquals(
                "BROKER-001",
                counterparty.reference()
        );

        assertEquals(
                "Example Brokerage LLC",
                counterparty.identity().companyName()
        );
    }

    @Test
    void rejectsCounterpartyWithoutOrganization() {

        assertThrows(
                NullPointerException.class,
                () -> new CommercialCounterparty(
                        UUID.randomUUID(),
                        null,
                        null,
                        identity("Example Company"),
                        null,
                        CREATED,
                        CREATED
                )
        );
    }

    @Test
    void rejectsInvalidUpdateTimestamp() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommercialCounterparty(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        null,
                        identity("Example Company"),
                        null,
                        CREATED,
                        CREATED.minusSeconds(1)
                )
        );
    }

    @Test
    void supportsUnregisteredCommercialParty() {

        var party = new CommercialPartySnapshot(
                UUID.randomUUID(),
                CommercialPartyRole.BROKER,
                1,
                null,
                identity("Example Brokerage LLC")
        );

        assertNull(party.counterpartyId());

        assertEquals(
                CommercialPartyRole.BROKER,
                party.role()
        );
    }

    @Test
    void preservesHistoricalCompanyIdentity() {

        UUID counterpartyId = UUID.randomUUID();

        var original = new CommercialCounterparty(
                counterpartyId,
                UUID.randomUUID(),
                "BROKER-001",
                identity("Original Company LLC"),
                null,
                CREATED,
                CREATED
        );

        var snapshot = new CommercialPartySnapshot(
                UUID.randomUUID(),
                CommercialPartyRole.BROKER,
                1,
                original.id(),
                original.identity()
        );

        var updated = new CommercialCounterparty(
                original.id(),
                original.organizationId(),
                original.reference(),
                identity("Renamed Company LLC"),
                null,
                original.createdAt(),
                CREATED.plusSeconds(60)
        );

        assertEquals(
                updated.id(),
                snapshot.counterpartyId()
        );

        assertEquals(
                "Original Company LLC",
                snapshot.identity().companyName()
        );

        assertEquals(
                "Renamed Company LLC",
                updated.identity().companyName()
        );
    }

    @Test
    void rejectsNonPositivePartyOrdinal() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommercialPartySnapshot(
                        UUID.randomUUID(),
                        CommercialPartyRole.CARRIER,
                        0,
                        null,
                        identity("Example Carrier LLC")
                )
        );
    }

    @Test
    void rejectsMissingCommercialRole() {

        assertThrows(
                NullPointerException.class,
                () -> new CommercialPartySnapshot(
                        UUID.randomUUID(),
                        null,
                        1,
                        null,
                        identity("Example Company")
                )
        );
    }
}