package com.charron.api.planning.domain;

import com.charron.api.common.measurement.DurationRange;
import com.charron.api.common.measurement.Weight;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.HandlingDurationRangeEstimate;
import com.charron.api.handling.domain.StopHandlingRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.Attempted;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.NotRouted;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.NotRoutedReason;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.TransferAssessment;

import com.charron.api.planning.domain
        .ShipmentSequenceOperationalContext.TransferContext;

import com.charron.api.routing.domain.RoadRouteGeometry;
import com.charron.api.routing.domain.RoadRouteLeg;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.RoutingProvenance;
import com.charron.api.routing.domain.TruckRoutingProfile;

import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import com.charron.api.travel.domain.TravelDurationRangeEstimate;

import com.charron.api.travel.domain
        .TravelDurationEstimate.Source;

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

class ShipmentSequenceRoadTemporalAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final HandlingDurationProfile EMPTY =
            HandlingDurationProfile.empty();

    private static final TruckRoutingProfile PROFILE =
            new TruckRoutingProfile(

                    new Weight(23_000_000L),

                    18_000L,

                    2_500L,

                    4_000L,

                    5
            );

    private static final RoutingProvenance PROVENANCE =
            new RoutingProvenance(

                    "test-provider",

                    Optional.of("1"),

                    Optional.of("colorado-test"),

                    START
            );

    // ========================================================
    // Successful road-based refinement
    // ========================================================

    @Test
    void replacesGeographicApproximationsWithRoutingDurations() {

        var sequence = sequence();

        var original = originalAssessment(sequence);

        var routing = successfulRouting(sequence);

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(original, routing);

        var estimates = result.refinedAssessment()

                .request()

                .transferEstimates();

        assertEquals(

                List.of(

                        range(10, 10),

                        range(12, 12),

                        range(14, 14)
                ),

                estimates.stream()

                        .map(Optional::orElseThrow)

                        .map(
                                TravelDurationRangeEstimate
                                        ::durationRange
                        )

                        .toList()
        );

        for (var estimate : estimates) {

            assertEquals(

                    Source.ROUTING_ESTIMATE,

                    estimate.orElseThrow().source()
            );

            assertTrue(

                    estimate.orElseThrow()
                            .basisReference()
                            .contains("test-provider")
            );
        }

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                result.refinedAssessment().status()
        );
    }

    @Test
    void recalculatesScheduleUsingRoadTravelDurations() {

        var sequence = sequence();

        var original = originalAssessment(sequence);

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(

                        original,

                        successfulRouting(sequence)
                );

        assertEquals(

                range(100, 170),

                original.temporalAssessment()

                        .scheduleAssessment()

                        .orElseThrow()

                        .elapsedDurationRange()
        );

        assertEquals(

                range(76, 116),

                result.refinedAssessment()

                        .scheduleAssessment()

                        .orElseThrow()

                        .elapsedDurationRange()
        );
    }

    @Test
    void preservesOriginalHandlingAndAppointmentWindows() {

        var sequence = sequence();

        var original = originalAssessment(sequence);

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(

                        original,

                        successfulRouting(sequence)
                );

        var previousRequest =
                original.temporalAssessment().request();

        var refinedRequest =
                result.refinedAssessment().request();

        assertEquals(

                previousRequest.initialArrivalAt(),

                refinedRequest.initialArrivalAt()
        );

        assertEquals(

                previousRequest.stops(),

                refinedRequest.stops()
        );

        assertSame(original, result.originalAssessment());

        for (int index = 0;

             index < previousRequest.stops().size();

             index++) {

            assertSame(

                    previousRequest.stops()
                            .get(index)
                            .handlingEstimate(),

                    refinedRequest.stops()
                            .get(index)
                            .handlingEstimate()
            );
        }
    }

    @Test
    void originalGeographicEvidenceRemainsUnchanged() {

        var sequence = sequence();

        var original = originalAssessment(sequence);

        var routing = successfulRouting(sequence);

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(original, routing);

        assertSame(routing, result.routingAssessment());

        var originalTransfers = original.temporalAssessment()

                .request()

                .transferEstimates();

        for (var estimate : originalTransfers) {

            assertEquals(

                    Source.GEOGRAPHIC_APPROXIMATION,

                    estimate.orElseThrow().source()
            );

            assertEquals(

                    range(20, 30),

                    estimate.orElseThrow().durationRange()
            );
        }
    }

    // ========================================================
    // Estimate source priority
    // ========================================================

    @Test
    void operatorProvidedDurationOverridesSuccessfulRoadEstimate() {

        var sequence = sequence();

        var operatorEstimate =
                TravelDurationRangeEstimate.operatorProvided(

                        Duration.ofMinutes(25),

                        "operator-estimate"
                );

        var original = ShipmentSequenceTemporalPlanner.evaluate(

                sequence,

                START,

                handling(),

                List.of(

                        Optional.of(operatorEstimate),

                        Optional.of(geographicEstimate()),

                        Optional.of(geographicEstimate())
                )
        );

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(

                        original,

                        successfulRouting(sequence)
                );

        var estimates = result.refinedAssessment()

                .request()

                .transferEstimates();

        assertEquals(

                operatorEstimate,

                estimates.getFirst().orElseThrow()
        );

        assertEquals(

                Source.ROUTING_ESTIMATE,

                estimates.get(1).orElseThrow().source()
        );

        assertEquals(

                Source.ROUTING_ESTIMATE,

                estimates.get(2).orElseThrow().source()
        );
    }

    // ========================================================
    // Failed and unperformed routing
    // ========================================================

    @Test
    void failedRoadRouteMakesRefinedScheduleUnevaluable() {

        var sequence = sequence();

        var transfers = operationalTransfers(sequence);

        var routing = new ShipmentSequenceRoadRoutingAssessment(

                sequence,

                List.of(

                        success(transfers.get(0), 10),

                        failure(transfers.get(1)),

                        success(transfers.get(2), 14)
                )
        );

        var original = originalAssessment(sequence);

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(original, routing);

        assertTrue(

                original.temporalAssessment().isEvaluable()
        );

        assertFalse(

                result.refinedAssessment().isEvaluable()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                result.refinedAssessment().status()
        );

        assertTrue(

                result.refinedAssessment()

                        .request()

                        .transferEstimates()

                        .get(1)

                        .isEmpty()
        );

        assertEquals(

                List.of(

                        new TemporalPlanningRangeAssessment
                                .MissingTransferEstimate(

                                SECOND_PICKUP.name(),

                                FIRST_DELIVERY.name()
                        )
                ),

                result.refinedAssessment()
                        .missingTransferEstimates()
        );

        assertEquals(

                1,

                result.routingAssessment()
                        .failedTransfers()
                        .size()
        );
    }

    @Test
    void unperformedRoutingDoesNotProduceZeroTravelDuration() {

        var sequence = sequence();

        var transfers = operationalTransfers(sequence);

        var incompleteProfile = new TruckRoutingProfile(

                null,

                18_000L,

                2_500L,

                4_000L,

                5
        );

        var routing = new ShipmentSequenceRoadRoutingAssessment(

                sequence,

                List.of(

                        new NotRouted(

                                transfers.getFirst(),

                                NotRoutedReason
                                        .INCOMPLETE_VEHICLE_PROFILE,

                                Optional.of(incompleteProfile)
                        ),

                        success(transfers.get(1), 12),

                        success(transfers.get(2), 14)
                )
        );

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(

                        originalAssessment(sequence),

                        routing
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                result.refinedAssessment().status()
        );

        assertTrue(

                result.refinedAssessment()

                        .request()

                        .transferEstimates()

                        .getFirst()

                        .isEmpty()
        );
    }

    @Test
    void operatorEstimateCanSupportTimingDespiteRoutingFailure() {

        var sequence = sequence();

        var transfers = operationalTransfers(sequence);

        var operatorEstimate =
                TravelDurationRangeEstimate.operatorProvided(

                        Duration.ofMinutes(25),

                        "operator-estimate"
                );

        var original = ShipmentSequenceTemporalPlanner.evaluate(

                sequence,

                START,

                handling(),

                List.of(

                        Optional.of(geographicEstimate()),

                        Optional.of(operatorEstimate),

                        Optional.of(geographicEstimate())
                )
        );

        var routing = new ShipmentSequenceRoadRoutingAssessment(

                sequence,

                List.of(

                        success(transfers.get(0), 10),

                        failure(transfers.get(1)),

                        success(transfers.get(2), 14)
                )
        );

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(original, routing);

        assertTrue(

                result.refinedAssessment().isEvaluable()
        );

        assertEquals(

                operatorEstimate,

                result.refinedAssessment()

                        .request()

                        .transferEstimates()

                        .get(1)

                        .orElseThrow()
        );

        assertEquals(

                1,

                result.routingAssessment()
                        .failedTransfers()
                        .size()
        );
    }

    // ========================================================
    // Existing handling uncertainty
    // ========================================================

    @Test
    void successfulRoutingDoesNotResolveUnknownHandlingActivities() {

        var sequence = sequence();

        var handling = handling();

        handling.put(

                SECOND_PICKUP,

                new ShipmentSequenceTemporalPlanner.StopHandling(

                        handling(Activity.LOADING),

                        Set.of(Activity.LOAD_RECONFIGURATION)
                )
        );

        var original = ShipmentSequenceTemporalPlanner.evaluate(

                sequence,

                START,

                handling,

                geographicTransfers()
        );

        var result = ShipmentSequenceRoadTemporalAssessment
                .evaluate(

                        original,

                        successfulRouting(sequence)
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                result.refinedAssessment().status()
        );

        assertEquals(

                original.temporalAssessment()
                        .undeterminedHandlingActivities(),

                result.refinedAssessment()
                        .undeterminedHandlingActivities()
        );

        assertTrue(

                result.refinedAssessment()
                        .missingTransferEstimates()
                        .isEmpty()
        );
    }

    // ========================================================
    // Assessment identity
    // ========================================================

    @Test
    void rejectsRoutingEvidenceFromDifferentShipmentSequence() {

        var original = originalAssessment(sequence());

        var routing = successfulRouting(sequence());

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceRoadTemporalAssessment
                        .evaluate(original, routing)
        );
    }

    @Test
    void rejectsRoutingEvidenceWithIncorrectTransferOrder() {

        var sequence = sequence();

        var transfers = operationalTransfers(sequence);

        assertThrows(

                IllegalArgumentException.class,

                () -> new ShipmentSequenceRoadRoutingAssessment(

                        sequence,

                        List.of(

                                success(transfers.get(1), 12),

                                success(transfers.get(0), 10),

                                success(transfers.get(2), 14)
                        )
                )
        );
    }

    // ========================================================
    // Temporal fixtures
    // ========================================================

    private static ShipmentSequenceTemporalPlanner.Assessment
    originalAssessment(
            ShipmentPlanningSequence sequence
    ) {

        return ShipmentSequenceTemporalPlanner.evaluate(

                sequence,

                START,

                handling(),

                geographicTransfers()
        );
    }

    private static List<Optional<TravelDurationRangeEstimate>>
    geographicTransfers() {

        return List.of(

                Optional.of(geographicEstimate()),

                Optional.of(geographicEstimate()),

                Optional.of(geographicEstimate())
        );
    }

    private static TravelDurationRangeEstimate
    geographicEstimate() {

        return new TravelDurationRangeEstimate(

                range(20, 30),

                Source.GEOGRAPHIC_APPROXIMATION,

                "test-geographic-estimate"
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

        for (var action : ShipmentPlanningSequence.Action.values()) {

            Activity activity = switch (action) {

                case FIRST_PICKUP, SECOND_PICKUP ->
                        Activity.LOADING;

                case FIRST_DELIVERY, SECOND_DELIVERY ->
                        Activity.UNLOADING;
            };

            result.put(

                    action,

                    new ShipmentSequenceTemporalPlanner.StopHandling(

                            handling(activity),

                            Set.of()
                    )
            );
        }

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

                                        "test-handling-profile"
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

    // ========================================================
    // Routing fixtures
    // ========================================================

    private static List<TransferContext> operationalTransfers(
            ShipmentPlanningSequence sequence
    ) {

        return ShipmentSequenceOperationalContext

                .derive(sequence)

                .transfers();
    }

    private static ShipmentSequenceRoadRoutingAssessment
    successfulRouting(
            ShipmentPlanningSequence sequence
    ) {

        var transfers = operationalTransfers(sequence);

        List<TransferAssessment> results = List.of(

                success(transfers.get(0), 10),

                success(transfers.get(1), 12),

                success(transfers.get(2), 14)
        );

        return new ShipmentSequenceRoadRoutingAssessment(

                sequence,

                results
        );
    }

    private static Attempted success(

            TransferContext transfer,

            long minutes

    ) {

        var request = request(transfer);

        var duration = Duration.ofMinutes(minutes);

        var outcome = new RoadRoutingOutcome.Success(

                request,

                PROVENANCE,

                5_000L,

                duration,

                List.of(

                        new RoadRouteLeg(

                                0,

                                5_000L,

                                duration,

                                new RoadRouteGeometry(
                                        request.waypoints()
                                )
                        )
                ),

                Set.of(
                        RoadRoutingOutcome.Limitation.NO_LIVE_TRAFFIC
                )
        );

        return new Attempted(transfer, outcome);
    }

    private static Attempted failure(
            TransferContext transfer
    ) {

        return new Attempted(

                transfer,

                new RoadRoutingOutcome.Failure(

                        request(transfer),

                        PROVENANCE,

                        RoadRoutingOutcome.FailureReason.NO_ROUTE_FOUND,

                        "No route found"
                )
        );
    }

    private static RoadRoutingRequest request(
            TransferContext transfer
    ) {

        return new RoadRoutingRequest(

                List.of(

                        transfer.departure()
                                .endpoint()
                                .coordinates(),

                        transfer.arrival()
                                .endpoint()
                                .coordinates()
                ),

                PROFILE,

                Optional.empty()
        );
    }

    // ========================================================
    // Shipment fixtures
    // ========================================================

    private static ShipmentPlanningSequence sequence() {

        return new ShipmentPlanningSequence(

                shipment(

                        "A",

                        endpoint(39.7392, -104.9903),

                        endpoint(39.7500, -104.9000)
                ),

                shipment(

                        "B",

                        endpoint(39.7600, -104.9650),

                        endpoint(39.7294, -104.8214)
                ),

                ShipmentGeographicSequence
                        .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY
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

                START.plus(Duration.ofHours(3))
        );
    }

    private static PendingShipmentGeographicSnapshot.Endpoint
    endpoint(

            double latitude,

            double longitude

    ) {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(

                        latitude,

                        longitude
                ),

                START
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