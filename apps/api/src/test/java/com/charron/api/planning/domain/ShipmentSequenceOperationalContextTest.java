package com.charron.api.planning.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.shipment.domain
        .PendingShipmentGeographicSnapshot;

import com.charron.api.shipment.domain
        .ShipmentGeographicSequence;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceOperationalContextTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final ShipmentGeographicSequence
            CONSOLIDATED =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private static final ShipmentGeographicSequence
            SEQUENTIAL =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY;

    @Test
    void derivesConsolidatedCargoState() {

        var sequence = sequence(CONSOLIDATED);

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence
                );

        UUID first =
                sequence.firstShipment().shipmentId();

        UUID second =
                sequence.secondShipment().shipmentId();

        assertEquals(

                Set.of(),

                context.stop(FIRST_PICKUP)
                        .plannedShipmentsBefore()
        );

        assertEquals(

                Set.of(first),

                context.stop(FIRST_PICKUP)
                        .plannedShipmentsAfter()
        );

        assertEquals(

                Set.of(first),

                context.stop(SECOND_PICKUP)
                        .plannedShipmentsBefore()
        );

        assertEquals(

                Set.of(first, second),

                context.stop(SECOND_PICKUP)
                        .plannedShipmentsAfter()
        );

        assertEquals(

                Set.of(second),

                context.stop(FIRST_DELIVERY)
                        .plannedShipmentsAfter()
        );

        assertTrue(

                context.stop(SECOND_DELIVERY)
                        .plannedShipmentsAfter()
                        .isEmpty()
        );
    }

    @Test
    void identifiesPotentialReconfigurationContext() {

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence(CONSOLIDATED)
                );

        assertFalse(

                context.stop(FIRST_PICKUP)
                        .otherPlannedShipmentRemainsAboard()
        );

        assertTrue(

                context.stop(SECOND_PICKUP)
                        .otherPlannedShipmentRemainsAboard()
        );

        assertTrue(

                context.stop(FIRST_DELIVERY)
                        .otherPlannedShipmentRemainsAboard()
        );

        assertFalse(

                context.stop(SECOND_DELIVERY)
                        .otherPlannedShipmentRemainsAboard()
        );
    }

    @Test
    void identifiesSequentialEmptyTransfer() {

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence(SEQUENTIAL)
                );

        var transfer =
                context.transfers().get(1);

        assertEquals(

                FIRST_DELIVERY,

                transfer.departure().action()
        );

        assertEquals(

                SECOND_PICKUP,

                transfer.arrival().action()
        );

        assertFalse(
                transfer.hasPlannedCargo()
        );

        assertTrue(

                transfer.plannedShipmentsAboard()
                        .isEmpty()
        );
    }

    @Test
    void consolidatedTransfersRetainCargoState() {

        var sequence = sequence(CONSOLIDATED);

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence
                );

        UUID first =
                sequence.firstShipment().shipmentId();

        UUID second =
                sequence.secondShipment().shipmentId();

        assertEquals(

                List.of(

                        Set.of(first),

                        Set.of(first, second),

                        Set.of(second)
                ),

                context.transfers()
                        .stream()
                        .map(
                                ShipmentSequenceOperationalContext
                                        .TransferContext
                                        ::plannedShipmentsAboard
                        )
                        .toList()
        );
    }

    @Test
    void derivesEverySupportedSequence() {

        for (var geographicSequence :
                ShipmentGeographicSequence.values()) {

            var sequence = sequence(
                    geographicSequence
            );

            var context =
                    ShipmentSequenceOperationalContext.derive(
                            sequence
                    );

            assertSame(
                    sequence,
                    context.sequence()
            );

            assertEquals(
                    4,
                    context.stops().size()
            );

            assertEquals(
                    3,
                    context.transfers().size()
            );

            assertEquals(

                    sequence.orderedActions(),

                    context.stops()
                            .stream()
                            .map(stop ->
                                    stop.stop().action()
                            )
                            .toList()
            );

            assertTrue(

                    context.stops().getFirst()
                            .plannedShipmentsBefore()
                            .isEmpty()
            );

            assertTrue(

                    context.stops().getLast()
                            .plannedShipmentsAfter()
                            .isEmpty()
            );

            for (int i = 0;
                 i < context.transfers().size();
                 i++) {

                var transfer =
                        context.transfers().get(i);

                assertEquals(

                        context.stops().get(i)
                                .plannedShipmentsAfter(),

                        transfer.plannedShipmentsAboard()
                );

                assertEquals(

                        context.stops().get(i + 1)
                                .plannedShipmentsBefore(),

                        transfer.plannedShipmentsAboard()
                );
            }
        }
    }

    @Test
    void recognizesConsecutiveActionsAtSharedLocation() {

        var sharedOrigin = endpoint();

        var sequence = new ShipmentPlanningSequence(

                shipment(
                        "A",
                        sharedOrigin,
                        endpoint()
                ),

                shipment(
                        "B",
                        sharedOrigin,
                        endpoint()
                ),

                CONSOLIDATED
        );

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence
                );

        assertTrue(

                context.stop(FIRST_PICKUP)
                        .startsNewLocationGroup()
        );

        assertFalse(

                context.stop(SECOND_PICKUP)
                        .startsNewLocationGroup()
        );

        assertTrue(

                context.transfers().getFirst()
                        .isSameOperationalLocation()
        );
    }

    @Test
    void distinctLocationsWithIdenticalCoordinatesRemainDistinct() {

        var sequence = sequence(CONSOLIDATED);

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence
                );

        var transfer =
                context.transfers().getFirst();

        assertEquals(

                transfer.departure()
                        .endpoint().coordinates(),

                transfer.arrival()
                        .endpoint().coordinates()
        );

        assertFalse(
                transfer.isSameOperationalLocation()
        );

        assertTrue(

                context.stop(SECOND_PICKUP)
                        .startsNewLocationGroup()
        );
    }

    @Test
    void returningToPreviousLocationStartsNewGroup() {

        var sharedOrigin = endpoint();

        var sequence = new ShipmentPlanningSequence(

                shipment(
                        "A",
                        sharedOrigin,
                        endpoint()
                ),

                shipment(
                        "B",
                        sharedOrigin,
                        endpoint()
                ),

                SEQUENTIAL
        );

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence
                );

        assertTrue(

                context.stop(SECOND_PICKUP)
                        .startsNewLocationGroup()
        );
    }

    @Test
    void sequentialTransportationDoesNotRetainOtherPlannedShipment() {

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence(SEQUENTIAL)
                );

        for (var stop : context.stops()) {

            assertFalse(
                    stop.otherPlannedShipmentRemainsAboard()
            );
        }
    }

    @Test
    void operationalContextIsImmutable() {

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence(CONSOLIDATED)
                );

        assertThrows(

                UnsupportedOperationException.class,

                () -> context.stops().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> context.transfers().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> context.stop(FIRST_PICKUP)
                        .plannedShipmentsAfter().clear()
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static ShipmentPlanningSequence sequence(
            ShipmentGeographicSequence geographicSequence
    ) {

        return new ShipmentPlanningSequence(

                shipment(
                        "A",
                        endpoint(),
                        endpoint()
                ),

                shipment(
                        "B",
                        endpoint(),
                        endpoint()
                ),

                geographicSequence
        );
    }

    private static PendingShipmentGeographicSnapshot shipment(

            String reference,

            PendingShipmentGeographicSnapshot.Endpoint origin,

            PendingShipmentGeographicSnapshot.Endpoint destination

    ) {

        return new PendingShipmentGeographicSnapshot(

                ORGANIZATION,

                UUID.randomUUID(),

                reference,

                1L,

                origin,

                destination,

                START,

                START,

                START.plus(
                        Duration.ofHours(8)
                )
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