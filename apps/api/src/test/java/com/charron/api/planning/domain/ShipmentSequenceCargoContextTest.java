package com.charron.api.planning.domain;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceCargoContextTest {

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID SHARED_CARGO =
            UUID.randomUUID();

    private static final ShipmentGeographicSequence
            CONSOLIDATED =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private static final ShipmentGeographicSequence
            SEQUENTIAL =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY;

    // ========================================================
    // Supported transportation sequences
    // ========================================================

    @ParameterizedTest
    @EnumSource(ShipmentGeographicSequence.class)
    void derivesCargoQuantitiesForEverySupportedSequence(

            ShipmentGeographicSequence geographicSequence

    ) {

        var fixture = fixture(geographicSequence);

        var context = fixture.derive();

        List<Long> expectedQuantities =
                switch (geographicSequence) {

                    case FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY ->
                            List.of(10L, 25L, 15L, 0L);

                    case FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY ->
                            List.of(10L, 25L, 10L, 0L);

                    case SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY ->
                            List.of(15L, 25L, 15L, 0L);

                    case SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY ->
                            List.of(15L, 25L, 10L, 0L);

                    case FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY ->
                            List.of(10L, 0L, 15L, 0L);

                    case SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY ->
                            List.of(15L, 0L, 10L, 0L);
                };

        assertSame(
                fixture.sequence(),
                context.sequence()
        );

        assertEquals(
                4,
                context.stops().size()
        );

        assertEquals(

                expectedQuantities,

                context.stops().stream()

                        .map(stop ->
                                stop.cargoAfter()
                                        .knownCargoQuantity()
                        )

                        .toList()
        );

        assertTrue(
                context.stops().getFirst()
                        .cargoBefore().isEmpty()
        );

        assertTrue(
                context.stops().getLast()
                        .cargoAfter().isEmpty()
        );

        for (int i = 0;
             i < context.stops().size() - 1;
             i++) {

            assertEquals(

                    context.stops().get(i)
                            .cargoAfter(),

                    context.stops().get(i + 1)
                            .cargoBefore()
            );
        }

        for (var stop : context.stops()) {

            assertTrue(
                    stop.cargoBefore()
                            .hasCompleteCargoComposition()
            );

            assertTrue(
                    stop.cargoAfter()
                            .hasCompleteCargoComposition()
            );
        }
    }

    // ========================================================
    // Cargo ownership
    // ========================================================

    @Test
    void preservesSeparateShipmentsWithSharedCargoType() {

        var fixture = fixture(CONSOLIDATED);

        var context = fixture.derive();

        var state = context.stop(SECOND_PICKUP)
                .cargoAfter();

        assertEquals(
                2,
                state.cargoLines().size()
        );

        assertEquals(
                25L,
                state.knownCargoQuantity()
        );

        UUID firstId = fixture.first().id();

        UUID secondId = fixture.second().id();

        assertEquals(
                Set.of(firstId, secondId),
                state.shipmentsAboard()
        );

        var firstLine = state.cargoForShipment(firstId)
                .getFirst();

        var secondLine = state.cargoForShipment(secondId)
                .getFirst();

        assertEquals(
                SHARED_CARGO,
                firstLine.cargoId()
        );

        assertEquals(
                SHARED_CARGO,
                secondLine.cargoId()
        );

        assertEquals(
                10,
                firstLine.quantity()
        );

        assertEquals(
                15,
                secondLine.quantity()
        );

        assertEquals(
                fixture.first().cargo().getFirst().id(),
                firstLine.shipmentCargoId()
        );

        assertEquals(
                fixture.second().cargo().getFirst().id(),
                secondLine.shipmentCargoId()
        );

        assertNotEquals(
                firstLine.shipmentCargoId(),
                secondLine.shipmentCargoId()
        );
    }

    @Test
    void deliveryRemovesOnlyCargoOwnedByDeliveredShipment() {

        var fixture = fixture(CONSOLIDATED);

        var state = fixture.derive()

                .stop(FIRST_DELIVERY)

                .cargoAfter();

        assertEquals(

                Set.of(fixture.second().id()),

                state.shipmentsAboard()
        );

        assertTrue(

                state.cargoForShipment(
                        fixture.first().id()
                ).isEmpty()
        );

        assertEquals(
                1,
                state.cargoLines().size()
        );

        assertEquals(
                15L,
                state.knownCargoQuantity()
        );

        assertEquals(

                fixture.second().cargo().getFirst(),

                state.cargoLines().getFirst()
                        .shipmentCargo()
        );
    }

    @Test
    void sequentialTransportationRecoversEntirePlannedCapacity() {

        var fixture = fixture(SEQUENTIAL);

        var context = fixture.derive();

        var emptyState = context.stop(FIRST_DELIVERY)
                .cargoAfter();

        assertTrue(emptyState.isEmpty());

        assertTrue(
                emptyState.hasCompleteCargoComposition()
        );

        assertTrue(
                emptyState.cargoLines().isEmpty()
        );

        assertEquals(
                0L,
                emptyState.knownCargoQuantity()
        );

        assertEquals(

                emptyState,

                context.stop(SECOND_PICKUP)
                        .cargoBefore()
        );
    }

    // ========================================================
    // Unspecified cargo composition
    // ========================================================

    @Test
    void shipmentWithoutCargoCompositionIsNotAnEmptyLoad() {

        var fixture = fixture(CONSOLIDATED);

        Shipment unspecified = shipment(

                fixture.sequence().firstShipment(),

                List.of()
        );

        var context = ShipmentSequenceCargoContext.derive(

                fixture.sequence(),

                unspecified,

                fixture.second()
        );

        var state = context.stop(FIRST_PICKUP)
                .cargoAfter();

        assertFalse(state.isEmpty());

        assertFalse(
                state.hasCompleteCargoComposition()
        );

        assertEquals(

                Set.of(unspecified.id()),

                state.shipmentsWithoutCargoComposition()
        );

        assertTrue(
                state.cargoLines().isEmpty()
        );

        assertEquals(
                0L,
                state.knownCargoQuantity()
        );
    }

    @Test
    void retainsKnownCargoWhenOtherShipmentCompositionIsUnknown() {

        var fixture = fixture(CONSOLIDATED);

        Shipment unspecified = shipment(

                fixture.sequence().firstShipment(),

                List.of()
        );

        var context = ShipmentSequenceCargoContext.derive(

                fixture.sequence(),

                unspecified,

                fixture.second()
        );

        var combined = context.stop(SECOND_PICKUP)
                .cargoAfter();

        assertFalse(
                combined.hasCompleteCargoComposition()
        );

        assertEquals(
                15L,
                combined.knownCargoQuantity()
        );

        assertEquals(
                1,
                combined.cargoLines().size()
        );

        assertEquals(

                Set.of(unspecified.id()),

                combined.shipmentsWithoutCargoComposition()
        );

        var remaining = context.stop(FIRST_DELIVERY)
                .cargoAfter();

        assertTrue(
                remaining.hasCompleteCargoComposition()
        );

        assertEquals(
                15L,
                remaining.knownCargoQuantity()
        );

        assertTrue(
                remaining.shipmentsWithoutCargoComposition()
                        .isEmpty()
        );
    }

    // ========================================================
    // Large cargo quantities
    // ========================================================

    @Test
    void supportsAggregateQuantitiesBeyondIntegerRange() {

        var fixture = fixture(CONSOLIDATED);

        var first = shipment(

                fixture.sequence().firstShipment(),

                List.of(cargo(Integer.MAX_VALUE))
        );

        var second = shipment(

                fixture.sequence().secondShipment(),

                List.of(cargo(Integer.MAX_VALUE))
        );

        var context = ShipmentSequenceCargoContext.derive(

                fixture.sequence(),

                first,

                second
        );

        assertEquals(

                2L * Integer.MAX_VALUE,

                context.stop(SECOND_PICKUP)

                        .cargoAfter()

                        .knownCargoQuantity()
        );
    }

    // ========================================================
    // Snapshot consistency
    // ========================================================

    @Test
    void rejectsIncorrectShipmentIdentity() {

        var fixture = fixture(CONSOLIDATED);

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceCargoContext.derive(

                        fixture.sequence(),

                        fixture.second(),

                        fixture.first()
                )
        );
    }

    @Test
    void rejectsShipmentFromAnotherOrganization() {

        var fixture = fixture(CONSOLIDATED);

        var foreignShipment = shipment(

                fixture.sequence().firstShipment(),

                UUID.randomUUID(),

                ShipmentStatus.PENDING,

                fixture.first().demandRevision(),

                fixture.first().cargo()
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceCargoContext.derive(

                        fixture.sequence(),

                        foreignShipment,

                        fixture.second()
                )
        );
    }

    @Test
    void rejectsStaleShipmentDemandRevision() {

        var fixture = fixture(CONSOLIDATED);

        var revised = shipment(

                fixture.sequence().firstShipment(),

                ORGANIZATION,

                ShipmentStatus.PENDING,

                fixture.first().demandRevision() + 1L,

                fixture.first().cargo()
        );

        var failure = assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceCargoContext.derive(

                        fixture.sequence(),

                        revised,

                        fixture.second()
                )
        );

        assertEquals(

                "Shipment demand revision has changed",

                failure.getMessage()
        );
    }

    @Test
    void rejectsCancelledShipment() {

        var fixture = fixture(CONSOLIDATED);

        var cancelled = shipment(

                fixture.sequence().firstShipment(),

                ORGANIZATION,

                ShipmentStatus.CANCELLED,

                fixture.first().demandRevision(),

                fixture.first().cargo()
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceCargoContext.derive(

                        fixture.sequence(),

                        cancelled,

                        fixture.second()
                )
        );
    }

    // ========================================================
    // Immutability
    // ========================================================

    @Test
    void cargoContextIsImmutable() {

        var context = fixture(CONSOLIDATED)
                .derive();

        var state = context.stop(SECOND_PICKUP)
                .cargoAfter();

        assertThrows(

                UnsupportedOperationException.class,

                () -> context.stops().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> state.cargoLines().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> state.shipmentsAboard().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> state.shipmentsWithoutCargoComposition()
                        .clear()
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private record Fixture(

            ShipmentPlanningSequence sequence,

            Shipment first,

            Shipment second

    ) {

        ShipmentSequenceCargoContext derive() {

            return ShipmentSequenceCargoContext.derive(

                    sequence,

                    first,

                    second
            );
        }
    }

    private static Fixture fixture(
            ShipmentGeographicSequence geographicSequence
    ) {

        var first = snapshot("A");

        var second = snapshot("B");

        return new Fixture(

                new ShipmentPlanningSequence(

                        first,

                        second,

                        geographicSequence
                ),

                shipment(
                        first,
                        List.of(cargo(10))
                ),

                shipment(
                        second,
                        List.of(cargo(15))
                )
        );
    }

    private static ShipmentCargo cargo(int quantity) {

        return new ShipmentCargo(

                UUID.randomUUID(),

                SHARED_CARGO,

                quantity
        );
    }

    private static PendingShipmentGeographicSnapshot snapshot(
            String reference
    ) {

        return new PendingShipmentGeographicSnapshot(

                ORGANIZATION,

                UUID.randomUUID(),

                reference,

                1L,

                endpoint(),

                endpoint(),

                START,

                START,

                START.plus(Duration.ofHours(8))
        );
    }

    private static Shipment shipment(

            PendingShipmentGeographicSnapshot snapshot,

            List<ShipmentCargo> cargo

    ) {

        return shipment(

                snapshot,

                snapshot.organizationId(),

                ShipmentStatus.PENDING,

                snapshot.demandRevision(),

                cargo
        );
    }

    private static Shipment shipment(

            PendingShipmentGeographicSnapshot snapshot,

            UUID organizationId,

            ShipmentStatus status,

            long revision,

            List<ShipmentCargo> cargo

    ) {

        return new Shipment(

                snapshot.shipmentId(),

                organizationId,

                snapshot.reference(),

                snapshot.origin().locationId(),

                snapshot.destination().locationId(),

                snapshot.availableForPickupAt(),

                snapshot.deliveryWindowStart(),

                snapshot.deliveryWindowEnd(),

                status,

                revision,

                cargo,

                START,

                START
        );
    }

    private static PendingShipmentGeographicSnapshot.Endpoint
    endpoint() {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        40.0,
                        10.0
                ),

                START
        );
    }
}