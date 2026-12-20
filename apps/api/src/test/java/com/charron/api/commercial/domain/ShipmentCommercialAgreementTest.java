package com.charron.api.commercial.domain;

import com.charron.api.cargo.domain.*;
import com.charron.api.location.domain.*;
import com.charron.api.shipment.domain.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentCommercialAgreementTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID ORIGIN_ID =
            UUID.randomUUID();

    private static final UUID DESTINATION_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-20T12:00:00Z");

    private static final ShipmentCargo LINE =
            new ShipmentCargo(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    10
            );

    private static CommercialMoney money(
            String currency,
            String amount
    ) {

        return new CommercialMoney(
                currency,
                new BigDecimal(amount)
        );
    }

    private static Cargo cargo() {

        return new Cargo(
                LINE.cargoId(),
                "Packaged produce",
                "PRODUCE-001",
                "Commercial produce shipment"
        );
    }

    private static OperationalLocation location(
            UUID organizationId,
            UUID locationId,
            String name
    ) {

        return new OperationalLocation(

                locationId,

                organizationId,

                null,

                name,

                LocationType.WAREHOUSE,

                "100 Example Street",

                null,

                "Denver",

                "CO",

                "80202",

                "US",

                new GeographicCoordinates(
                        39.7392,
                        -104.9903
                ),

                CoordinateSource.USER_PROVIDED,

                NOW,

                NOW
        );
    }

    private static Shipment shipment() {

        return new Shipment(

                UUID.randomUUID(),

                ORGANIZATION_ID,

                "LOAD-123",

                ORIGIN_ID,

                DESTINATION_ID,

                NOW.plusSeconds(3600),

                NOW.plusSeconds(7200),

                NOW.plusSeconds(14400),

                ShipmentStatus.PENDING,

                3,

                List.of(LINE),

                NOW,

                NOW
        );
    }

    private static CommercialShipmentSnapshot snapshot() {

        return CommercialShipmentSnapshot.capture(

                shipment(),

                location(
                        ORGANIZATION_ID,
                        ORIGIN_ID,
                        "Origin warehouse"
                ),

                location(
                        ORGANIZATION_ID,
                        DESTINATION_ID,
                        "Destination warehouse"
                ),

                List.of(
                        CommercialCargoSnapshot.capture(
                                LINE,
                                cargo()
                        )
                )
        );
    }

    private static CommercialTerms terms() {

        return new CommercialTerms(

                CommercialTerms.SourceType.RATE_CONFIRMATION,

                CommercialTerms.Status.AGREED,

                CommercialTerms.CompensationDirection.RECEIVABLE,

                "RC-123",

                null,

                null,

                "USD",

                money("USD", "1850"),

                "Net 30",

                null,

                null,

                null,

                null
        );
    }

    private static CommercialPartySnapshot party(
            CommercialPartyRole role,
            int ordinal
    ) {

        return new CommercialPartySnapshot(

                UUID.randomUUID(),

                role,

                ordinal,

                null,

                new CommercialPartyIdentity(
                        "Example Company LLC",
                        "US",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                )
        );
    }

    private static CommercialCompensation component(
            int ordinal,
            String currency,
            String amount
    ) {

        return new CommercialCompensation(

                UUID.randomUUID(),

                ordinal,

                CommercialCompensation.ComponentType.LINEHAUL,

                null,

                money(currency, amount)
        );
    }

    private static ShipmentCommercialAgreement agreement(

            CommercialShipmentSnapshot snapshot,

            List<CommercialPartySnapshot> parties,

            List<CommercialCompensation> compensation

    ) {

        return new ShipmentCommercialAgreement(

                UUID.randomUUID(),

                ORGANIZATION_ID,

                1,

                snapshot,

                terms(),

                parties,

                compensation,

                USER_ID,

                NOW
        );
    }

    @Test
    void capturesShipmentAndDemandRevision() {

        var snapshot = snapshot();

        var agreement = agreement(
                snapshot,
                List.of(),
                List.of()
        );

        assertEquals(
                snapshot.shipment().id(),
                agreement.shipmentId()
        );

        assertEquals(3, agreement.shipmentDemandRevision());

        assertEquals(1, agreement.agreementRevision());

        assertEquals(1, snapshot.schemaVersion());

        assertEquals("LOAD-123", snapshot.shipment().reference());

        assertEquals(10, snapshot.cargo().getFirst().line().quantity());
    }

    @Test
    void preservesCargoAfterCatalogModification() {

        Cargo original = cargo();

        original.setPackaging(
                new CargoPackaging(null, true, true)
        );

        var snapshot = CommercialCargoSnapshot.capture(
                LINE,
                original
        );

        original.setName("Updated cargo name");

        original.setReference("UPDATED-REFERENCE");

        original.setDescription("Updated description");

        original.setPackaging(CargoPackaging.unknown());

        assertEquals("Packaged produce", snapshot.name());

        assertEquals("PRODUCE-001", snapshot.reference());

        assertEquals(
                "Commercial produce shipment",
                snapshot.description()
        );

        assertEquals(
                Boolean.TRUE,
                snapshot.packaging().enclosed()
        );

        assertEquals(
                Boolean.TRUE,
                snapshot.packaging().palletized()
        );
    }

    @Test
    void preservesUnknownCargoMeasurements() {

        var snapshot = CommercialCargoSnapshot.capture(
                LINE,
                cargo()
        );

        assertNull(snapshot.measurements());

        assertNull(snapshot.packaging().palletized());

        assertNull(snapshot.handlingConstraints().stackable());
    }

    @Test
    void rejectsMismatchedCargoIdentity() {

        Cargo other = new Cargo(
                UUID.randomUUID(),
                "Unrelated cargo",
                null,
                null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> CommercialCargoSnapshot.capture(
                        LINE,
                        other
                )
        );
    }

    @Test
    void rejectsMissingCargoSnapshot() {

        var valid = snapshot();

        assertThrows(
                IllegalArgumentException.class,
                () -> CommercialShipmentSnapshot.capture(
                        valid.shipment(),
                        valid.origin(),
                        valid.destination(),
                        List.of()
                )
        );
    }

    @Test
    void rejectsChangedCargoQuantity() {

        var valid = snapshot();

        var changedLine = new ShipmentCargo(
                LINE.id(),
                LINE.cargoId(),
                99
        );

        var changedCargo = CommercialCargoSnapshot.capture(
                changedLine,
                cargo()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> CommercialShipmentSnapshot.capture(
                        valid.shipment(),
                        valid.origin(),
                        valid.destination(),
                        List.of(changedCargo)
                )
        );
    }

    @Test
    void rejectsDuplicateCargoSnapshots() {

        var valid = snapshot();

        var cargo = valid.cargo().getFirst();

        assertThrows(
                IllegalArgumentException.class,
                () -> CommercialShipmentSnapshot.capture(
                        valid.shipment(),
                        valid.origin(),
                        valid.destination(),
                        List.of(cargo, cargo)
                )
        );
    }

    @Test
    void rejectsLocationFromAnotherOrganization() {

        var valid = snapshot();

        var unrelatedOrigin = location(
                UUID.randomUUID(),
                ORIGIN_ID,
                "Unrelated origin"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> CommercialShipmentSnapshot.capture(
                        valid.shipment(),
                        unrelatedOrigin,
                        valid.destination(),
                        valid.cargo()
                )
        );
    }

    @Test
    void rejectsIncorrectOriginLocation() {

        var valid = snapshot();

        var incorrectOrigin = location(
                ORGANIZATION_ID,
                UUID.randomUUID(),
                "Incorrect origin"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> CommercialShipmentSnapshot.capture(
                        valid.shipment(),
                        incorrectOrigin,
                        valid.destination(),
                        valid.cargo()
                )
        );
    }

    @Test
    void rejectsUnsupportedSnapshotVersion() {

        var valid = snapshot();

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommercialShipmentSnapshot(
                        999,
                        valid.shipment(),
                        valid.origin(),
                        valid.destination(),
                        valid.cargo()
                )
        );
    }

    @Test
    void preservesIndependentCommercialPartyRoles() {

        var agreement = agreement(

                snapshot(),

                List.of(
                        party(CommercialPartyRole.BROKER, 1),
                        party(CommercialPartyRole.CUSTOMER, 1),
                        party(CommercialPartyRole.CARRIER, 1)
                ),

                List.of()
        );

        assertEquals(3, agreement.parties().size());
    }

    @Test
    void rejectsDuplicatePartyRoleAndOrdinal() {

        assertThrows(
                IllegalArgumentException.class,
                () -> agreement(

                        snapshot(),

                        List.of(
                                party(CommercialPartyRole.BROKER, 1),
                                party(CommercialPartyRole.BROKER, 1)
                        ),

                        List.of()
                )
        );
    }

    @Test
    void rejectsDuplicatePartyIdentity() {

        var party = party(
                CommercialPartyRole.BROKER,
                1
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> agreement(
                        snapshot(),
                        List.of(party, party),
                        List.of()
                )
        );
    }

    @Test
    void rejectsDuplicateCompensationOrdinal() {

        assertThrows(
                IllegalArgumentException.class,
                () -> agreement(

                        snapshot(),

                        List.of(),

                        List.of(
                                component(1, "USD", "100"),
                                component(1, "USD", "200")
                        )
                )
        );
    }

    @Test
    void rejectsDuplicateCompensationIdentity() {

        var component = component(
                1,
                "USD",
                "1500"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> agreement(
                        snapshot(),
                        List.of(),
                        List.of(component, component)
                )
        );
    }

    @Test
    void rejectsCompensationCurrencyMismatch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> agreement(

                        snapshot(),

                        List.of(),

                        List.of(
                                component(1, "CAD", "100")
                        )
                )
        );
    }

    @Test
    void preservesAgreedTotalIndependentlyOfComponents() {

        var agreement = agreement(

                snapshot(),

                List.of(),

                List.of(
                        component(1, "USD", "1500")
                )
        );

        assertEquals(
                money("USD", "1850"),
                agreement.terms().agreedTotal()
        );

        assertEquals(
                money("USD", "1500"),
                agreement.compensation().getFirst().money()
        );
    }

    @Test
    void rejectsAgreementOrganizationMismatch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ShipmentCommercialAgreement(

                        UUID.randomUUID(),

                        UUID.randomUUID(),

                        1,

                        snapshot(),

                        terms(),

                        List.of(),

                        List.of(),

                        USER_ID,

                        NOW
                )
        );
    }

    @Test
    void rejectsNonPositiveAgreementRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ShipmentCommercialAgreement(

                        UUID.randomUUID(),

                        ORGANIZATION_ID,

                        0,

                        snapshot(),

                        terms(),

                        List.of(),

                        List.of(),

                        USER_ID,

                        NOW
                )
        );
    }

    @Test
    void defensivelyCopiesAgreementCollections() {

        var parties =
                new ArrayList<CommercialPartySnapshot>();

        var compensation =
                new ArrayList<CommercialCompensation>();

        parties.add(
                party(CommercialPartyRole.BROKER, 1)
        );

        compensation.add(
                component(1, "USD", "1500")
        );

        var agreement = agreement(
                snapshot(),
                parties,
                compensation
        );

        parties.clear();

        compensation.clear();

        assertEquals(1, agreement.parties().size());

        assertEquals(1, agreement.compensation().size());

        assertThrows(
                UnsupportedOperationException.class,
                () -> agreement.parties().clear()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> agreement.compensation().clear()
        );
    }

    @Test
    void defensivelyCopiesCargoSnapshots() {

        var valid = snapshot();

        var cargo = new ArrayList<>(valid.cargo());

        var captured = CommercialShipmentSnapshot.capture(
                valid.shipment(),
                valid.origin(),
                valid.destination(),
                cargo
        );

        cargo.clear();

        assertEquals(1, captured.cargo().size());

        assertThrows(
                UnsupportedOperationException.class,
                () -> captured.cargo().clear()
        );
    }
}