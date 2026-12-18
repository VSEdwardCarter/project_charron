package com.charron.api.planning.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.HandlingDurationRangeEstimate;
import com.charron.api.handling.domain.StopHandlingRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.temporal.domain.TemporalServiceWindow;

import com.charron.api.travel.domain
        .TravelDurationRangeEstimate;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TemporalPlanningRangeAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final HandlingDurationProfile EMPTY =
            HandlingDurationProfile.empty();

    @Test
    void evaluatesRobustlyFeasibleOpportunity() {

        var request = request(

                handling(Activity.LOADING, 20, 30),

                handling(Activity.UNLOADING, 10, 20),

                Set.of(),

                Optional.of(travel(30, 60)),

                120
        );

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(
                        request
                );

        assertTrue(assessment.isEvaluable());

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                assessment.status()
        );

        assertEquals(

                range(60, 110),

                assessment.scheduleAssessment()
                        .orElseThrow()
                        .elapsedDurationRange()
        );
    }

    @Test
    void evaluatesConditionallyFeasibleOpportunity() {

        var request = request(

                handling(Activity.LOADING, 20, 60),

                handling(Activity.UNLOADING, 10, 30),

                Set.of(),

                Optional.of(travel(30, 60)),

                120
        );

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(
                        request
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.CONDITIONALLY_FEASIBLE,

                assessment.status()
        );

        assertEquals(

                range(60, 150),

                assessment.scheduleAssessment()
                        .orElseThrow()
                        .elapsedDurationRange()
        );

        assertEquals(

                range(0, 30),

                assessment.scheduleAssessment()
                        .orElseThrow()
                        .maximumLatenessRange()
        );
    }

    @Test
    void retainsInfeasibleOpportunity() {

        var request = request(

                handling(Activity.LOADING, 40, 60),

                handling(Activity.UNLOADING, 30, 50),

                Set.of(),

                Optional.of(travel(60, 80)),

                120
        );

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(
                        request
                );

        assertTrue(assessment.isEvaluable());

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.INFEASIBLE,

                assessment.status()
        );

        assertEquals(

                range(10, 70),

                assessment.scheduleAssessment()
                        .orElseThrow()
                        .maximumLatenessRange()
        );

        assertSame(request, assessment.request());
    }

    @Test
    void reportsMissingRequiredHandlingEstimate() {

        var missingHandling =
                StopHandlingRangeEstimate.resolve(

                        Set.of(Activity.LOADING),

                        EMPTY,

                        EMPTY,

                        EMPTY
                );

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(

                        request(

                                missingHandling,

                                handling(
                                        Activity.UNLOADING,
                                        10,
                                        20
                                ),

                                Set.of(),

                                Optional.of(travel(30, 60)),

                                120
                        )
                );

        assertFalse(assessment.isEvaluable());

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                assessment.status()
        );

        assertEquals(

                List.of(
                        new TemporalPlanningRangeAssessment
                                .MissingHandlingEstimate(

                                "pickup",

                                Activity.LOADING
                        )
                ),

                assessment.missingHandlingEstimates()
        );

        assertTrue(
                assessment.scheduleAssessment().isEmpty()
        );
    }

    @Test
    void undeterminedReconfigurationPreventsAssessment() {

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(

                        request(

                                handling(Activity.LOADING, 20, 30),

                                handling(Activity.UNLOADING, 10, 20),

                                Set.of(
                                        Activity.LOAD_RECONFIGURATION
                                ),

                                Optional.of(travel(30, 60)),

                                120
                        )
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                assessment.status()
        );

        assertEquals(

                List.of(
                        new TemporalPlanningRangeAssessment
                                .UndeterminedHandlingActivity(

                                "pickup",

                                Activity.LOAD_RECONFIGURATION
                        )
                ),

                assessment.undeterminedHandlingActivities()
        );

        assertTrue(
                assessment.missingHandlingEstimates().isEmpty()
        );

        assertTrue(
                assessment.scheduleAssessment().isEmpty()
        );
    }

    @Test
    void reportsMissingTransferEstimate() {

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(

                        request(

                                handling(Activity.LOADING, 20, 30),

                                handling(Activity.UNLOADING, 10, 20),

                                Set.of(),

                                Optional.empty(),

                                120
                        )
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                assessment.status()
        );

        assertEquals(

                List.of(
                        new TemporalPlanningRangeAssessment
                                .MissingTransferEstimate(

                                "pickup",

                                "delivery"
                        )
                ),

                assessment.missingTransferEstimates()
        );
    }

    @Test
    void reportsAllUnresolvedInputsTogether() {

        var missingHandling =
                StopHandlingRangeEstimate.resolve(

                        Set.of(Activity.LOADING),

                        EMPTY,

                        EMPTY,

                        EMPTY
                );

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(

                        request(

                                missingHandling,

                                handling(Activity.UNLOADING, 10, 20),

                                Set.of(
                                        Activity.LOAD_RECONFIGURATION
                                ),

                                Optional.empty(),

                                120
                        )
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.UNEVALUABLE,

                assessment.status()
        );

        assertEquals(
                1,
                assessment.missingHandlingEstimates().size()
        );

        assertEquals(
                1,
                assessment.undeterminedHandlingActivities().size()
        );

        assertEquals(
                1,
                assessment.missingTransferEstimates().size()
        );
    }

    @Test
    void retainsOriginalEstimationProvenance() {

        var request = request(

                handling(Activity.LOADING, 20, 30),

                handling(Activity.UNLOADING, 10, 20),

                Set.of(),

                Optional.of(travel(30, 60)),

                120
        );

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(
                        request
                );

        assertSame(
                request,
                assessment.request()
        );

        var loadingEstimate =
                assessment.request()
                        .stops().getFirst()
                        .handlingEstimate()
                        .resolvedActivities()
                        .get(Activity.LOADING)
                        .estimate();

        assertEquals(

                HandlingDurationRangeEstimate
                        .Source.ORGANIZATION_PROVIDED,

                loadingEstimate.source()
        );

        assertEquals(

                "test-handling-profile-1",

                loadingEstimate.basisReference()
        );

        assertEquals(

                "test-travel-estimate-1",

                assessment.request()
                        .transferEstimates()
                        .getFirst()
                        .orElseThrow()
                        .basisReference()
        );
    }

    @Test
    void explicitlyKnownZeroDurationsAreEvaluable() {

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(

                        request(

                                handling(Activity.LOADING, 0, 0),

                                handling(Activity.UNLOADING, 0, 0),

                                Set.of(),

                                Optional.of(travel(0, 0)),

                                120
                        )
                );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                assessment.status()
        );

        assertEquals(

                DurationRange.zero(),

                assessment.scheduleAssessment()
                        .orElseThrow()
                        .elapsedDurationRange()
        );
    }

    @Test
    void rejectsConflictingActivityApplicability() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalPlanningRangeRequest.Stop(

                        "pickup",

                        TemporalServiceWindow.startingAt(START),

                        handling(Activity.LOADING, 20, 30),

                        Set.of(Activity.LOADING)
                )
        );
    }

    @Test
    void rejectsIncorrectTransferCount() {

        var request = request(

                handling(Activity.LOADING, 20, 30),

                handling(Activity.UNLOADING, 10, 20),

                Set.of(),

                Optional.of(travel(30, 60)),

                120
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalPlanningRangeRequest(

                        START,

                        request.stops(),

                        List.of()
                )
        );
    }

    @Test
    void rejectsDuplicateStopReferences() {

        var stop = new TemporalPlanningRangeRequest.Stop(

                "pickup",

                TemporalServiceWindow.startingAt(START),

                handling(Activity.LOADING, 20, 30),

                Set.of()
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalPlanningRangeRequest(

                        START,

                        List.of(stop, stop),

                        List.of(
                                Optional.of(travel(30, 60))
                        )
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static TemporalPlanningRangeRequest request(

            StopHandlingRangeEstimate pickupHandling,

            StopHandlingRangeEstimate deliveryHandling,

            Set<Activity> undeterminedPickupActivities,

            Optional<TravelDurationRangeEstimate> transfer,

            long deadlineMinutes

    ) {

        return new TemporalPlanningRangeRequest(

                START,

                List.of(

                        new TemporalPlanningRangeRequest.Stop(

                                "pickup",

                                TemporalServiceWindow.startingAt(
                                        START
                                ),

                                pickupHandling,

                                undeterminedPickupActivities
                        ),

                        new TemporalPlanningRangeRequest.Stop(

                                "delivery",

                                TemporalServiceWindow.between(

                                        START,

                                        START.plus(
                                                Duration.ofMinutes(
                                                        deadlineMinutes
                                                )
                                        )
                                ),

                                deliveryHandling,

                                Set.of()
                        )
                ),

                List.of(transfer)
        );
    }

    private static StopHandlingRangeEstimate handling(

            Activity activity,

            long minimumMinutes,

            long maximumMinutes

    ) {

        var profile = new HandlingDurationProfile(

                Map.of(

                        activity,

                        HandlingDurationRangeEstimate
                                .organizationProvided(

                                        range(
                                                minimumMinutes,
                                                maximumMinutes
                                        ),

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