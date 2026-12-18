package com.charron.api.planning.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.shipment.domain
        .PendingShipmentGeographicSnapshot;

import com.charron.api.shipment.domain
        .ShipmentGeographicSequence;

import com.charron.api.temporal.domain.TemporalServiceWindow;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Operation;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentPlanningSequenceTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private final PendingShipmentGeographicSnapshot first =
            shipment(
                    ORGANIZATION_ID,
                    "SHIPMENT-A",
                    2L
            );

    private final PendingShipmentGeographicSnapshot second =
            shipment(
                    ORGANIZATION_ID,
                    "SHIPMENT-B",
                    3L
            );

    @Test
    void resolvesFirstConsolidatedSequence() {

        assertSequence(

                ShipmentGeographicSequence
                        .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY,

                List.of(

                        Action.FIRST_PICKUP,

                        Action.SECOND_PICKUP,

                        Action.FIRST_DELIVERY,

                        Action.SECOND_DELIVERY
                )
        );
    }

    @Test
    void resolvesSecondConsolidatedSequence() {

        assertSequence(

                ShipmentGeographicSequence
                        .FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY,

                List.of(

                        Action.FIRST_PICKUP,

                        Action.SECOND_PICKUP,

                        Action.SECOND_DELIVERY,

                        Action.FIRST_DELIVERY
                )
        );
    }

    @Test
    void resolvesThirdConsolidatedSequence() {

        assertSequence(

                ShipmentGeographicSequence
                        .SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY,

                List.of(

                        Action.SECOND_PICKUP,

                        Action.FIRST_PICKUP,

                        Action.FIRST_DELIVERY,

                        Action.SECOND_DELIVERY
                )
        );
    }

    @Test
    void resolvesFourthConsolidatedSequence() {

        assertSequence(

                ShipmentGeographicSequence
                        .SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY,

                List.of(

                        Action.SECOND_PICKUP,

                        Action.FIRST_PICKUP,

                        Action.SECOND_DELIVERY,

                        Action.FIRST_DELIVERY
                )
        );
    }

    @Test
    void resolvesFirstSequentialSequence() {

        assertSequence(

                ShipmentGeographicSequence
                        .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY,

                List.of(

                        Action.FIRST_PICKUP,

                        Action.FIRST_DELIVERY,

                        Action.SECOND_PICKUP,

                        Action.SECOND_DELIVERY
                )
        );
    }

    @Test
    void resolvesSecondSequentialSequence() {

        assertSequence(

                ShipmentGeographicSequence
                        .SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY,

                List.of(

                        Action.SECOND_PICKUP,

                        Action.SECOND_DELIVERY,

                        Action.FIRST_PICKUP,

                        Action.FIRST_DELIVERY
                )
        );
    }

    @Test
    void eachSequenceContainsEveryRequiredAction() {

        for (var geographicSequence :
                ShipmentGeographicSequence.values()) {

            var sequence = sequence(geographicSequence);

            assertEquals(

                    4,

                    sequence.stops().size()
            );

            assertEquals(

                    Set.of(Action.values()),

                    Set.copyOf(sequence.orderedActions())
            );
        }
    }

    @Test
    void everyPickupPrecedesItsCorrespondingDelivery() {

        for (var geographicSequence :
                ShipmentGeographicSequence.values()) {

            var actions = sequence(
                    geographicSequence
            ).orderedActions();

            assertTrue(

                    actions.indexOf(Action.FIRST_PICKUP)

                            < actions.indexOf(Action.FIRST_DELIVERY)
            );

            assertTrue(

                    actions.indexOf(Action.SECOND_PICKUP)

                            < actions.indexOf(Action.SECOND_DELIVERY)
            );
        }
    }

    @Test
    void pickupPreservesShipmentIdentityAndAvailability() {

        var sequence = sequence(

                ShipmentGeographicSequence
                        .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
        );

        var pickup = sequence.stops().getFirst();

        assertEquals(
                Action.FIRST_PICKUP,
                pickup.action()
        );

        assertEquals(
                Operation.PICKUP,
                pickup.operation()
        );

        assertEquals(
                first.shipmentId(),
                pickup.shipmentId()
        );

        assertEquals(
                first.reference(),
                pickup.shipmentReference()
        );

        assertEquals(
                first.demandRevision(),
                pickup.demandRevision()
        );

        assertEquals(
                first.origin(),
                pickup.endpoint()
        );

        assertEquals(
                first.origin().locationId(),
                pickup.locationId()
        );

        assertEquals(

                TemporalServiceWindow.startingAt(
                        first.availableForPickupAt()
                ),

                pickup.serviceWindow()
        );
    }

    @Test
    void deliveryPreservesShipmentIdentityAndWindow() {

        var sequence = sequence(

                ShipmentGeographicSequence
                        .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
        );

        var delivery = sequence.stops().get(1);

        assertEquals(
                Action.FIRST_DELIVERY,
                delivery.action()
        );

        assertEquals(
                Operation.DELIVERY,
                delivery.operation()
        );

        assertEquals(
                first.shipmentId(),
                delivery.shipmentId()
        );

        assertEquals(
                first.demandRevision(),
                delivery.demandRevision()
        );

        assertEquals(
                first.destination(),
                delivery.endpoint()
        );

        assertEquals(

                TemporalServiceWindow.between(

                        first.deliveryWindowStart(),

                        first.deliveryWindowEnd()
                ),

                delivery.serviceWindow()
        );
    }

    @Test
    void retainsSecondShipmentRevision() {

        var sequence = sequence(

                ShipmentGeographicSequence
                        .SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY
        );

        assertEquals(

                second.demandRevision(),

                sequence.stops().getFirst().demandRevision()
        );

        assertEquals(

                second.demandRevision(),

                sequence.stops().get(1).demandRevision()
        );
    }

    @Test
    void retainsOrganizationIdentity() {

        assertEquals(

                ORGANIZATION_ID,

                sequence(
                        ShipmentGeographicSequence
                                .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                ).organizationId()
        );
    }

    @Test
    void rejectsShipmentsFromDifferentOrganizations() {

        var otherOrganizationShipment = shipment(

                UUID.randomUUID(),

                "OTHER-SHIPMENT",

                1L
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new ShipmentPlanningSequence(

                        first,

                        otherOrganizationShipment,

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                )
        );
    }

    @Test
    void rejectsIdenticalShipments() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new ShipmentPlanningSequence(

                        first,

                        first,

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                )
        );
    }

    @Test
    void preservesDistinctActionsAtSharedLocation() {

        var sharedOriginShipment =
                new PendingShipmentGeographicSnapshot(

                        ORGANIZATION_ID,

                        UUID.randomUUID(),

                        "SHARED-ORIGIN-SHIPMENT",

                        1L,

                        first.origin(),

                        endpoint(),

                        START,

                        START.plusSeconds(3_600),

                        START.plusSeconds(14_400)
                );

        var sequence = new ShipmentPlanningSequence(

                first,

                sharedOriginShipment,

                ShipmentGeographicSequence
                        .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY
        );

        var firstStop = sequence.stops().get(0);

        var secondStop = sequence.stops().get(1);

        assertEquals(

                firstStop.locationId(),

                secondStop.locationId()
        );

        assertNotEquals(

                firstStop.reference(),

                secondStop.reference()
        );

        assertNotEquals(

                firstStop.shipmentId(),

                secondStop.shipmentId()
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private void assertSequence(

            ShipmentGeographicSequence geographicSequence,

            List<Action> expected

    ) {

        var sequence = sequence(geographicSequence);

        assertEquals(

                expected,

                sequence.orderedActions()
        );

        assertEquals(

                expected,

                sequence.stops()
                        .stream()
                        .map(ShipmentPlanningSequence.Stop::action)
                        .toList()
        );
    }

    private ShipmentPlanningSequence sequence(
            ShipmentGeographicSequence geographicSequence
    ) {

        return new ShipmentPlanningSequence(

                first,

                second,

                geographicSequence
        );
    }

    private static PendingShipmentGeographicSnapshot shipment(

            UUID organizationId,

            String reference,

            long revision

    ) {

        return new PendingShipmentGeographicSnapshot(

                organizationId,

                UUID.randomUUID(),

                reference,

                revision,

                endpoint(),

                endpoint(),

                START,

                START.plusSeconds(3_600),

                START.plusSeconds(14_400)
        );
    }

    private static PendingShipmentGeographicSnapshot.Endpoint
    endpoint() {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        39.5,
                        -104.5
                ),

                START
        );
    }
}