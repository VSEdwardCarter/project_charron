package com.charron.api.planning.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.HandlingDurationRangeEstimate;
import com.charron.api.handling.domain.StopHandlingRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.shipment.domain
        .PendingShipmentGeographicSnapshot;

import com.charron.api.shipment.domain
        .ShipmentGeographicSequence;

import com.charron.api.temporal.domain.TemporalServiceWindow;

import com.charron.api.travel.domain
        .TravelDurationRangeEstimate;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceTemporalPlannerTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final HandlingDurationProfile EMPTY =
            HandlingDurationProfile.empty();

    @Test
    void projectsAllSixTransportationSequences() {

        Map<ShipmentGeographicSequence,
                List<ShipmentPlanningSequence.Action>> expected =

                Map.of(

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY,

                        List.of(
                                FIRST_PICKUP,
                                SECOND_PICKUP,
                                FIRST_DELIVERY,
                                SECOND_DELIVERY
                        ),

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY,

                        List.of(
                                FIRST_PICKUP,
                                SECOND_PICKUP,
                                SECOND_DELIVERY,
                                FIRST_DELIVERY
                        ),

                        ShipmentGeographicSequence
                                .SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY,

                        List.of(
                                SECOND_PICKUP,
                                FIRST_PICKUP,
                                FIRST_DELIVERY,
                                SECOND_DELIVERY
                        ),

                        ShipmentGeographicSequence
                                .SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY,

                        List.of(
                                SECOND_PICKUP,
                                FIRST_PICKUP,
                                SECOND_DELIVERY,
                                FIRST_DELIVERY
                        ),

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY,

                        List.of(
                                FIRST_PICKUP,
                                FIRST_DELIVERY,
                                SECOND_PICKUP,
                                SECOND_DELIVERY
                        ),

                        ShipmentGeographicSequence
                                .SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY,

                        List.of(
                                SECOND_PICKUP,
                                SECOND_DELIVERY,
                                FIRST_PICKUP,
                                FIRST_DELIVERY
                        )
                );

        for (var geographicSequence :
                ShipmentGeographicSequence.values()) {

            var sequence = new ShipmentPlanningSequence(

                    shipment(ORGANIZATION, "A", 180),

                    shipment(ORGANIZATION, "B", 180),

                    geographicSequence
            );

            assertEquals(

                    expected.get(geographicSequence),

                    sequence.stops()
                            .stream()
                            .map(ShipmentPlanningSequence.Stop::action)
                            .toList()
            );
        }
    }

    @Test
    void mapsShipmentPickupAndDeliveryRequirements() {

        var sequence = sequence(180);

        var first = sequence.firstShipment();

        var pickup = sequence.stop(FIRST_PICKUP);

        var delivery = sequence.stop(FIRST_DELIVERY);

        assertEquals(
                first.shipmentId(),
                pickup.shipmentId()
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
                first.destination(),
                delivery.endpoint()
        );

        assertEquals(

                TemporalServiceWindow.startingAt(
                        first.availableForPickupAt()
                ),

                pickup.serviceWindow()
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
    void evaluatesCompleteTransportationSequence() {

        var sequence = sequence(180);

        var assessment =
                ShipmentSequenceTemporalPlanner.evaluate(

                        sequence,

                        START,

                        handling(),

                        transfers(20, 30)
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                assessment.temporalAssessment().status()
        );

        assertEquals(

                range(100, 170),

                assessment.temporalAssessment()
                        .scheduleAssessment()
                        .orElseThrow()
                        .elapsedDurationRange()
        );

        assertSame(
                sequence,
                assessment.sequence()
        );
    }

    @Test
    void evaluatesConditionalTransportationOpportunity() {

        var assessment =
                ShipmentSequenceTemporalPlanner.evaluate(

                        sequence(150),

                        START,

                        handling(),

                        transfers(20, 30)
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.CONDITIONALLY_FEASIBLE,

                assessment.temporalAssessment().status()
        );

        assertEquals(

                range(0, 20),

                assessment.temporalAssessment()
                        .scheduleAssessment()
                        .orElseThrow()
                        .maximumLatenessRange()
        );
    }

    @Test
    void retainsInfeasibleTransportationOpportunity() {

        var assessment =
                ShipmentSequenceTemporalPlanner.evaluate(

                        sequence(90),

                        START,

                        handling(),

                        transfers(20, 30)
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.INFEASIBLE,

                assessment.temporalAssessment().status()
        );

        assertTrue(
                assessment.temporalAssessment().isEvaluable()
        );
    }

    @Test
    void missingTransferMakesOpportunityUnevaluable() {

        var assessment =
                ShipmentSequenceTemporalPlanner.evaluate(

                        sequence(180),

                        START,

                        handling(),

                        List.of(

                                Optional.of(travel(20, 30)),

                                Optional.empty(),

                                Optional.of(travel(20, 30))
                        )
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                assessment.temporalAssessment().status()
        );

        assertEquals(

                List.of(
                        new TemporalPlanningRangeAssessment
                                .MissingTransferEstimate(

                                SECOND_PICKUP.name(),

                                FIRST_DELIVERY.name()
                        )
                ),

                assessment.temporalAssessment()
                        .missingTransferEstimates()
        );
    }

    @Test
    void unresolvedReconfigurationRemainsVisible() {

        var handling = handling();

        handling.put(

                SECOND_PICKUP,

                new ShipmentSequenceTemporalPlanner.StopHandling(

                        handling(Activity.LOADING),

                        Set.of(Activity.LOAD_RECONFIGURATION)
                )
        );

        var assessment =
                ShipmentSequenceTemporalPlanner.evaluate(

                        sequence(180),

                        START,

                        handling,

                        transfers(20, 30)
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                assessment.temporalAssessment().status()
        );

        assertEquals(

                List.of(
                        new TemporalPlanningRangeAssessment
                                .UndeterminedHandlingActivity(

                                SECOND_PICKUP.name(),

                                Activity.LOAD_RECONFIGURATION
                        )
                ),

                assessment.temporalAssessment()
                        .undeterminedHandlingActivities()
        );
    }

    @Test
    void rejectsCrossOrganizationPlanning() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new ShipmentPlanningSequence(

                        shipment(ORGANIZATION, "A", 180),

                        shipment(
                                UUID.randomUUID(),
                                "B",
                                180
                        ),

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                )
        );
    }

    @Test
    void rejectsDuplicateShipment() {

        var shipment = shipment(
                ORGANIZATION,
                "A",
                180
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new ShipmentPlanningSequence(

                        shipment,

                        shipment,

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                )
        );
    }

    @Test
    void rejectsMissingActionHandlingInformation() {

        var handling = handling();

        handling.remove(SECOND_PICKUP);

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceTemporalPlanner.evaluate(

                        sequence(180),

                        START,

                        handling,

                        transfers(20, 30)
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static ShipmentPlanningSequence sequence(
            long deadlineMinutes
    ) {

        return new ShipmentPlanningSequence(

                shipment(
                        ORGANIZATION,
                        "A",
                        deadlineMinutes
                ),

                shipment(
                        ORGANIZATION,
                        "B",
                        deadlineMinutes
                ),

                ShipmentGeographicSequence
                        .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY
        );
    }

    private static PendingShipmentGeographicSnapshot shipment(

            UUID organizationId,

            String reference,

            long deadlineMinutes

    ) {

        return new PendingShipmentGeographicSnapshot(

                organizationId,

                UUID.randomUUID(),

                reference,

                1L,

                endpoint(),

                endpoint(),

                START,

                START,

                START.plus(
                        Duration.ofMinutes(deadlineMinutes)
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

    private static Map<
            ShipmentPlanningSequence.Action,
            ShipmentSequenceTemporalPlanner.StopHandling>
    handling() {

        var result = new EnumMap<
                ShipmentPlanningSequence.Action,
                ShipmentSequenceTemporalPlanner.StopHandling>(
                ShipmentPlanningSequence.Action.class
        );

        result.put(

                FIRST_PICKUP,

                new ShipmentSequenceTemporalPlanner.StopHandling(
                        handling(Activity.LOADING),
                        Set.of()
                )
        );

        result.put(

                SECOND_PICKUP,

                new ShipmentSequenceTemporalPlanner.StopHandling(
                        handling(Activity.LOADING),
                        Set.of()
                )
        );

        result.put(

                FIRST_DELIVERY,

                new ShipmentSequenceTemporalPlanner.StopHandling(
                        handling(Activity.UNLOADING),
                        Set.of()
                )
        );

        result.put(

                SECOND_DELIVERY,

                new ShipmentSequenceTemporalPlanner.StopHandling(
                        handling(Activity.UNLOADING),
                        Set.of()
                )
        );

        return result;
    }

    private static StopHandlingRangeEstimate handling(
            Activity activity
    ) {

        var profile = new HandlingDurationProfile(

                Map.of(

                        activity,

                        HandlingDurationRangeEstimate
                                .organizationProvided(

                                        range(10, 20),

                                        "test-handling-profile-1"
                                )
                )
        );

        return StopHandlingRangeEstimate.resolve(

                Set.of(activity),

                EMPTY,

                profile,

                EMPTY
        );
    }

    private static List<Optional<TravelDurationRangeEstimate>>
    transfers(

            long minimumMinutes,

            long maximumMinutes

    ) {

        var travel = Optional.of(
                travel(
                        minimumMinutes,
                        maximumMinutes
                )
        );

        return List.of(
                travel,
                travel,
                travel
        );
    }

    private static TravelDurationRangeEstimate travel(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return TravelDurationRangeEstimate.operatorProvided(

                range(
                        minimumMinutes,
                        maximumMinutes
                ),

                "test-travel-estimate-1"
        );
    }

    private static DurationRange range(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new DurationRange(

                Duration.ofMinutes(minimumMinutes),

                Duration.ofMinutes(maximumMinutes)
        );
    }
}