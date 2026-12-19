package com.charron.api.planning.domain;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.HandlingDurationRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Applicability;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Assumptions;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.CargoScope;

import com.charron.api.planning.domain
        .ShipmentTransportationOpportunityAssessment.SequenceInputs;

import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicCandidateAssessment;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import com.charron.api.travel.domain.GeographicTravelTimeRangeModel;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentTransportationOpportunityAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final GeographicTravelTimeRangeModel MODEL =
            new GeographicTravelTimeRangeModel(

                    10.0,
                    20.0,

                    1.0,
                    1.5,

                    "test-travel-model-1"
            );

    private static final ShipmentGeographicSequence
            CONSOLIDATED =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private static final ShipmentGeographicSequence
            SEQUENTIAL =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY;

    @Test
    void evaluatesAllSixTransportationSequences() {

        var assessment = evaluate(

                candidate(480),

                resolvedAssumptions(),

                Optional.of(MODEL)
        );

        assertEquals(

                6,

                assessment.sequenceAssessments().size()
        );

        assertEquals(

                EnumSet.allOf(
                        ShipmentGeographicSequence.class
                ),

                assessment.sequenceAssessments()
                        .stream()

                        .map(
                                ShipmentTransportationOpportunityAssessment
                                        .SequenceAssessment
                                        ::sequence
                        )

                        .collect(Collectors.toSet())
        );

        for (var sequence :
                assessment.sequenceAssessments()) {

            assertEquals(

                    TemporalPlanningRangeAssessment
                            .Status.ROBUSTLY_FEASIBLE,

                    sequence.temporalStatus()
            );
        }
    }

    @Test
    void preservesOriginalGeographicAssessment() {

        var candidate = candidate(480);

        var assessment = evaluate(

                candidate,

                resolvedAssumptions(),

                Optional.of(MODEL)
        );

        assertSame(

                candidate,

                assessment.geographicCandidate()
        );

        for (var evaluation :
                candidate.sequenceEvaluations()) {

            var sequence =
                    evaluation.assessment().sequence();

            assertSame(

                    evaluation,

                    assessment.assessmentFor(sequence)
                            .geographicEvaluation()
            );
        }
    }

    @Test
    void inheritedGeographicPolicyDoesNotBlockTemporalAssessment() {

        var assessment = evaluate(

                candidate(480),

                resolvedAssumptions(),

                Optional.of(MODEL)
        );

        var sequence =
                assessment.assessmentFor(CONSOLIDATED);

        assertEquals(

                GeographicCompatibilityEvaluation
                        .Status.SATISFIES_POLICY,

                sequence.geographicStatus()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                sequence.temporalStatus()
        );
    }

    @Test
    void preservesGeographicViolationWithTemporalFeasibility() {

        var original = candidate(480);

        var policy = new GeographicCompatibilityPolicy(

                ORGANIZATION,

                OptionalDouble.empty(),

                OptionalDouble.empty(),

                OptionalDouble.empty(),

                OptionalDouble.of(0.0)
        );

        var candidate =
                new ShipmentGeographicCandidateAssessment(

                        original.referenceShipment(),

                        original.candidateShipment(),

                        new GeographicCompatibilityPolicySnapshot(

                                policy,

                                1L
                        )
                );

        var assessment = evaluate(

                candidate,

                resolvedAssumptions(),

                Optional.of(MODEL)
        );

        var sequential =
                assessment.assessmentFor(SEQUENTIAL);

        assertEquals(

                GeographicCompatibilityEvaluation
                        .Status.VIOLATES_POLICY,

                sequential.geographicStatus()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                sequential.temporalStatus()
        );

        assertEquals(

                6,

                assessment.sequenceAssessments().size()
        );
    }

    @Test
    void retainsTemporallyInfeasibleSequences() {

        var assessment = evaluate(

                candidate(5),

                resolvedAssumptions(),

                Optional.of(MODEL)
        );

        assertEquals(

                6,

                assessment.sequenceAssessments().size()
        );

        for (var sequence :
                assessment.sequenceAssessments()) {

            assertEquals(

                    TemporalPlanningRangeAssessment
                            .Status.INFEASIBLE,

                    sequence.temporalStatus()
            );

            assertTrue(

                    sequence.temporalAssessment()
                            .scheduleAssessment()
                            .isPresent()
            );
        }
    }

    @Test
    void unresolvedReconfigurationDistinguishesTransportationPatterns() {

        var assessment = evaluate(

                candidate(480),

                new Assumptions(

                        CargoScope.PLANNED_SHIPMENTS_ONLY,

                        Map.of(),

                        Map.of()
                ),

                Optional.of(MODEL)
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                assessment.assessmentFor(CONSOLIDATED)
                        .temporalStatus()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                assessment.assessmentFor(SEQUENTIAL)
                        .temporalStatus()
        );

        assertEquals(

                2,

                assessment.assessmentFor(CONSOLIDATED)
                        .temporalAssessment()
                        .undeterminedHandlingActivities()
                        .size()
        );
    }

    @Test
    void missingTravelModelRemainsVisible() {

        var assessment = evaluate(

                candidate(480),

                resolvedAssumptions(),

                Optional.empty()
        );

        for (var sequence :
                assessment.sequenceAssessments()) {

            assertEquals(

                    TemporalPlanningRangeAssessment
                            .Status.UNEVALUABLE,

                    sequence.temporalStatus()
            );

            assertEquals(

                    3,

                    sequence.temporalAssessment()
                            .missingTransferEstimates()
                            .size()
            );
        }
    }

    @Test
    void retainsShipmentRevisionsAndOperationalContext() {

        var candidate = candidate(480);

        var assessment = evaluate(

                candidate,

                resolvedAssumptions(),

                Optional.of(MODEL)
        );

        var sequence =
                assessment.assessmentFor(CONSOLIDATED);

        var context =
                sequence.operationalContext();

        assertEquals(

                candidate.referenceShipment()
                        .demandRevision(),

                context.stop(FIRST_PICKUP)
                        .stop()
                        .demandRevision()
        );

        assertEquals(

                candidate.candidateShipment()
                        .demandRevision(),

                context.stop(SECOND_PICKUP)
                        .stop()
                        .demandRevision()
        );

        assertEquals(

                Set.of(

                        candidate.referenceShipment()
                                .shipmentId(),

                        candidate.candidateShipment()
                                .shipmentId()
                ),

                context.transfers()
                        .get(1)
                        .plannedShipmentsAboard()
        );
    }

    @Test
    void retainsHandlingAndTravelEstimationEvidence() {

        var assessment = evaluate(

                candidate(480),

                resolvedAssumptions(),

                Optional.of(MODEL)
        );

        var sequence =
                assessment.assessmentFor(CONSOLIDATED);

        var request =
                sequence.temporalAssessment().request();

        var loading =
                request.stops()
                        .getFirst()
                        .handlingEstimate()
                        .resolvedActivities()
                        .get(Activity.LOADING)
                        .estimate();

        assertEquals(

                "test-handling-profile-1",

                loading.basisReference()
        );

        assertEquals(

                "test-travel-model-1",

                request.transferEstimates()
                        .getFirst()
                        .orElseThrow()
                        .basisReference()
        );
    }

    @Test
    void rejectsIncompleteSequenceInputs() {

        var inputs =
                inputs(resolvedAssumptions());

        inputs.remove(CONSOLIDATED);

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentTransportationOpportunityAssessment
                        .evaluate(

                                candidate(480),

                                organizationProfile(),

                                Map.of(),

                                Optional.of(MODEL),

                                inputs
                        )
        );
    }

    @Test
    void retainsImmutableAssessmentResults() {

        var assessment = evaluate(

                candidate(480),

                resolvedAssumptions(),

                Optional.of(MODEL)
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.sequenceAssessments()
                        .clear()
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static ShipmentTransportationOpportunityAssessment
    evaluate(

            ShipmentGeographicCandidateAssessment candidate,

            Assumptions assumptions,

            Optional<GeographicTravelTimeRangeModel> model

    ) {

        return ShipmentTransportationOpportunityAssessment
                .evaluate(

                        candidate,

                        organizationProfile(),

                        Map.of(),

                        model,

                        inputs(assumptions)
                );
    }

    private static Map<
            ShipmentGeographicSequence,
            SequenceInputs>
    inputs(Assumptions assumptions) {

        var result =
                new EnumMap<
                        ShipmentGeographicSequence,
                        SequenceInputs>(
                        ShipmentGeographicSequence.class
                );

        for (var sequence :
                ShipmentGeographicSequence.values()) {

            result.put(

                    sequence,

                    new SequenceInputs(

                            START,

                            assumptions,

                            Map.of(),

                            Map.of()
                    )
            );
        }

        return result;
    }

    private static Assumptions resolvedAssumptions() {

        return new Assumptions(

                CargoScope.PLANNED_SHIPMENTS_ONLY,

                Map.of(),

                Map.of(

                        FIRST_PICKUP,
                        Applicability.NOT_REQUIRED,

                        SECOND_PICKUP,
                        Applicability.NOT_REQUIRED,

                        FIRST_DELIVERY,
                        Applicability.NOT_REQUIRED,

                        SECOND_DELIVERY,
                        Applicability.NOT_REQUIRED
                )
        );
    }

    private static HandlingDurationProfile
    organizationProfile() {

        var estimate =
                HandlingDurationRangeEstimate
                        .organizationProvided(

                                Duration.ofMinutes(10),

                                "test-handling-profile-1"
                        );

        return new HandlingDurationProfile(

                Map.of(

                        Activity.LOCATION_PROCESSING,
                        estimate,

                        Activity.LOADING,
                        estimate,

                        Activity.UNLOADING,
                        estimate,

                        Activity.LOAD_RECONFIGURATION,
                        estimate
                )
        );
    }

    private static ShipmentGeographicCandidateAssessment
    candidate(long deadlineMinutes) {

        var first =
                new PendingShipmentGeographicSnapshot(

                        ORGANIZATION,

                        UUID.randomUUID(),

                        "SHIPMENT-A",

                        2L,

                        endpoint(39.70, -104.90),

                        endpoint(39.72, -104.90),

                        START,

                        START,

                        START.plus(
                                Duration.ofMinutes(
                                        deadlineMinutes
                                )
                        )
                );

        var second =
                new PendingShipmentGeographicSnapshot(

                        ORGANIZATION,

                        UUID.randomUUID(),

                        "SHIPMENT-B",

                        3L,

                        endpoint(39.71, -104.90),

                        endpoint(39.73, -104.90),

                        START,

                        START,

                        START.plus(
                                Duration.ofMinutes(
                                        deadlineMinutes
                                )
                        )
                );

        return new ShipmentGeographicCandidateAssessment(

                first,

                second,

                GeographicCompatibilityPolicySnapshot
                        .unconfigured(ORGANIZATION)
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
}