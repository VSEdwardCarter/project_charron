package com.charron.api.planning.domain;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.SystemHandlingDurationDefaults;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Applicability;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.CargoScope;

import com.charron.api.shipment.domain
        .GeographicCompatibilityPolicySnapshot;

import com.charron.api.shipment.domain
        .PendingShipmentGeographicSnapshot;

import com.charron.api.shipment.domain
        .ShipmentGeographicCandidateAssessment;

import com.charron.api.shipment.domain
        .ShipmentGeographicSequence;

import com.charron.api.travel.domain
        .SystemGeographicTravelTimeDefaults;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static org.junit.jupiter.api.Assertions.*;

class PreliminaryTransportationScenarioTest {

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
    void generatesInputsForAllTransportationSequences() {

        var inputs =
                PreliminaryTransportationScenario.inputsFor(
                        candidate(false, 480),
                        START
                );

        assertEquals(

                EnumSet.allOf(
                        ShipmentGeographicSequence.class
                ),

                inputs.keySet()
        );

        for (var scenario : inputs.values()) {

            assertEquals(
                    START,
                    scenario.initialArrivalAt()
            );

            assertEquals(

                    CargoScope.PLANNED_SHIPMENTS_ONLY,

                    scenario.handlingAssumptions()
                            .cargoScope()
            );

            assertEquals(

                    EnumSet.allOf(Action.class),

                    scenario.fallbackHandlingProfiles()
                            .keySet()
            );

            assertTrue(

                    scenario.availableTransferEstimates()
                            .isEmpty()
            );

            assertTrue(

                    scenario.handlingAssumptions()
                            .visitContinuityByAction()
                            .isEmpty()
            );
        }
    }

    @Test
    void consolidatedScenarioIncludesReconfiguration() {

        var scenario =
                PreliminaryTransportationScenario
                        .inputsFor(
                                candidate(false, 480),
                                START
                        )
                        .get(CONSOLIDATED);

        assertEquals(

                Map.of(

                        FIRST_PICKUP,
                        Applicability.NOT_REQUIRED,

                        SECOND_PICKUP,
                        Applicability.REQUIRED,

                        FIRST_DELIVERY,
                        Applicability.REQUIRED,

                        SECOND_DELIVERY,
                        Applicability.NOT_REQUIRED
                ),

                scenario.handlingAssumptions()
                        .reconfigurationByAction()
        );
    }

    @Test
    void sequentialScenarioDoesNotInventReconfiguration() {

        var scenario =
                PreliminaryTransportationScenario
                        .inputsFor(
                                candidate(false, 480),
                                START
                        )
                        .get(SEQUENTIAL);

        assertEquals(

                Map.of(

                        FIRST_PICKUP,
                        Applicability.NOT_REQUIRED,

                        SECOND_PICKUP,
                        Applicability.NOT_REQUIRED,

                        FIRST_DELIVERY,
                        Applicability.NOT_REQUIRED,

                        SECOND_DELIVERY,
                        Applicability.NOT_REQUIRED
                ),

                scenario.handlingAssumptions()
                        .reconfigurationByAction()
        );
    }

    @Test
    void assessesAllSequencesUsingSystemDefaults() {

        var assessment =
                evaluate(candidate(false, 480));

        assertEquals(
                6,
                assessment.sequenceAssessments().size()
        );

        for (var sequence :
                assessment.sequenceAssessments()) {

            assertEquals(

                    TemporalPlanningRangeAssessment
                            .Status.ROBUSTLY_FEASIBLE,

                    sequence.temporalStatus()
            );

            assertTrue(

                    sequence.temporalAssessment()
                            .isEvaluable()
            );
        }
    }

    @Test
    void retainsSystemEstimationProvenance() {

        var sequence =
                evaluate(candidate(false, 480))
                        .assessmentFor(CONSOLIDATED);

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

                SystemHandlingDurationDefaults
                        .BASIS_REFERENCE,

                loading.basisReference()
        );

        var travel =
                request.transferEstimates()
                        .getFirst()
                        .orElseThrow();

        assertEquals(

                SystemGeographicTravelTimeDefaults
                        .BASIS_REFERENCE,

                travel.basisReference()
        );
    }

    @Test
    void preservesUncertaintyAtSharedOperationalLocations() {

        var assessment =
                evaluate(candidate(true, 480))
                        .assessmentFor(CONSOLIDATED)
                        .temporalAssessment();

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                assessment.status()
        );

        assertTrue(

                assessment.undeterminedHandlingActivities()
                        .stream()
                        .anyMatch(activity ->

                                activity.stopReference()
                                        .equals(
                                                SECOND_PICKUP.name()
                                        )

                                        && activity.activity()
                                        == Activity.LOCATION_PROCESSING
                        )
        );

        assertTrue(

                assessment.missingTransferEstimates()
                        .stream()
                        .anyMatch(transfer ->

                                transfer.departureStopReference()
                                        .equals(
                                                FIRST_PICKUP.name()
                                        )

                                        && transfer.arrivalStopReference()
                                        .equals(
                                                SECOND_PICKUP.name()
                                        )
                        )
        );
    }

    @Test
    void rejectsImpossibleDeliveryWindowsThroughAssessment() {

        var assessment =
                evaluate(candidate(false, 5));

        for (var sequence :
                assessment.sequenceAssessments()) {

            assertEquals(

                    TemporalPlanningRangeAssessment
                            .Status.INFEASIBLE,

                    sequence.temporalStatus()
            );
        }
    }

    @Test
    void generatedScenarioInputsAreImmutable() {

        var inputs =
                PreliminaryTransportationScenario.inputsFor(
                        candidate(false, 480),
                        START
                );

        assertThrows(

                UnsupportedOperationException.class,

                () -> inputs.remove(CONSOLIDATED)
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> inputs.get(CONSOLIDATED)
                        .fallbackHandlingProfiles()
                        .clear()
        );
    }

    // ========================================================
    // Assessment fixtures
    // ========================================================

    private static ShipmentTransportationOpportunityAssessment
    evaluate(

            ShipmentGeographicCandidateAssessment candidate

    ) {

        return ShipmentTransportationOpportunityAssessment
                .evaluate(

                        candidate,

                        HandlingDurationProfile.empty(),

                        Map.of(),

                        Optional.of(
                                SystemGeographicTravelTimeDefaults
                                        .model()
                        ),

                        PreliminaryTransportationScenario
                                .inputsFor(
                                        candidate,
                                        START
                                )
                );
    }

    private static ShipmentGeographicCandidateAssessment
    candidate(

            boolean sharedPickup,

            long deadlineMinutes

    ) {

        var firstOrigin =
                endpoint(39.70, -104.90);

        var secondOrigin = sharedPickup

                ? firstOrigin

                : endpoint(39.71, -104.90);

        var first =
                new PendingShipmentGeographicSnapshot(

                        ORGANIZATION,

                        UUID.randomUUID(),

                        "SHIPMENT-A",

                        2L,

                        firstOrigin,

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

                        secondOrigin,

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