package com.charron.api.planning.domain;

import com.charron.api.handling.domain.StopHandlingDurationEstimate;
import com.charron.api.temporal.domain.TemporalServiceWindow;
import com.charron.api.travel.domain.TravelDurationEstimate;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TemporalPlanningAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final Duration ZERO =
            Duration.ZERO;

    @Test
    void evaluatesCompletePlanningRequest() {

        var request = request(
                handling(10, 0, 0, 20),
                handling(10, 20, 0, 0),
                Optional.of(travel(60)),
                START.plus(Duration.ofHours(3))
        );

        var assessment =
                TemporalPlanningAssessment.evaluate(request);

        assertTrue(assessment.isEvaluable());

        assertEquals(
                TemporalPlanningAssessment.Status.SATISFIES_WINDOWS,
                assessment.status()
        );

        assertSame(request, assessment.request());

        assertTrue(
                assessment.missingHandlingEstimates().isEmpty()
        );

        assertTrue(
                assessment.missingTransferEstimates().isEmpty()
        );

        assertEquals(
                START.plus(Duration.ofHours(2)),
                assessment.scheduleAssessment()
                        .orElseThrow()
                        .finalCompletionAt()
        );
    }

    @Test
    void additionalHandlingCanCauseTemporalViolation() {

        var request = request(
                handling(45, 0, 30, 20),
                handling(10, 20, 0, 0),
                Optional.of(travel(60)),
                START.plus(Duration.ofHours(3))
        );

        var assessment =
                TemporalPlanningAssessment.evaluate(request);

        assertTrue(assessment.isEvaluable());

        assertEquals(
                TemporalPlanningAssessment.Status.VIOLATES_WINDOWS,
                assessment.status()
        );

        assertEquals(
                START.plus(Duration.ofMinutes(185)),
                assessment.scheduleAssessment()
                        .orElseThrow()
                        .finalCompletionAt()
        );

        assertEquals(
                Duration.ofMinutes(5),
                assessment.scheduleAssessment()
                        .orElseThrow()
                        .maximumLatenessDuration()
        );
    }

    @Test
    void missingHandlingDoesNotBecomeZeroDuration() {

        var incompleteHandling =
                new StopHandlingDurationEstimate(
                        Optional.of(Duration.ofMinutes(10)),
                        Optional.of(ZERO),
                        Optional.empty(),
                        Optional.of(Duration.ofMinutes(20))
                );

        var request = request(
                incompleteHandling,
                handling(10, 20, 0, 0),
                Optional.of(travel(60)),
                START.plus(Duration.ofHours(3))
        );

        var assessment =
                TemporalPlanningAssessment.evaluate(request);

        assertFalse(assessment.isEvaluable());

        assertEquals(
                TemporalPlanningAssessment.Status.UNEVALUABLE,
                assessment.status()
        );

        assertTrue(
                assessment.scheduleAssessment().isEmpty()
        );

        assertEquals(
                List.of(
                        new TemporalPlanningAssessment
                                .MissingHandlingEstimate(
                                "pickup",
                                StopHandlingDurationEstimate
                                        .Activity.LOAD_RECONFIGURATION
                        )
                ),
                assessment.missingHandlingEstimates()
        );
    }

    @Test
    void missingTransferDoesNotBecomeZeroDuration() {

        var request = request(
                handling(10, 0, 0, 20),
                handling(10, 20, 0, 0),
                Optional.empty(),
                START.plus(Duration.ofHours(3))
        );

        var assessment =
                TemporalPlanningAssessment.evaluate(request);

        assertEquals(
                TemporalPlanningAssessment.Status.UNEVALUABLE,
                assessment.status()
        );

        assertEquals(
                List.of(
                        new TemporalPlanningAssessment
                                .MissingTransferEstimate(
                                "pickup",
                                "delivery"
                        )
                ),
                assessment.missingTransferEstimates()
        );

        assertTrue(
                assessment.scheduleAssessment().isEmpty()
        );
    }

    @Test
    void reportsMissingHandlingAndTravelTogether() {

        var unknownHandling =
                new StopHandlingDurationEstimate(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()
                );

        var request = request(
                unknownHandling,
                handling(10, 20, 0, 0),
                Optional.empty(),
                START.plus(Duration.ofHours(3))
        );

        var assessment =
                TemporalPlanningAssessment.evaluate(request);

        assertEquals(
                TemporalPlanningAssessment.Status.UNEVALUABLE,
                assessment.status()
        );

        assertEquals(
                4,
                assessment.missingHandlingEstimates().size()
        );

        assertEquals(
                1,
                assessment.missingTransferEstimates().size()
        );
    }

    @Test
    void explicitlyKnownZeroDurationsAreEvaluable() {

        var request = request(
                handling(0, 0, 0, 0),
                handling(0, 0, 0, 0),
                Optional.of(travel(0)),
                START.plus(Duration.ofHours(3))
        );

        var assessment =
                TemporalPlanningAssessment.evaluate(request);

        assertEquals(
                TemporalPlanningAssessment.Status.SATISFIES_WINDOWS,
                assessment.status()
        );

        assertEquals(
                START,
                assessment.scheduleAssessment()
                        .orElseThrow()
                        .finalCompletionAt()
        );
    }

    @Test
    void rejectsIncorrectTransferCount() {

        var valid = request(
                handling(10, 0, 0, 20),
                handling(10, 20, 0, 0),
                Optional.of(travel(60)),
                START.plus(Duration.ofHours(3))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new TemporalPlanningRequest(
                        START,
                        valid.stops(),
                        List.of()
                )
        );
    }

    @Test
    void rejectsDuplicateStopReferences() {

        var stop = new TemporalPlanningRequest.Stop(
                "pickup",
                TemporalServiceWindow.startingAt(START),
                handling(10, 0, 0, 20)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new TemporalPlanningRequest(
                        START,
                        List.of(stop, stop),
                        List.of(Optional.of(travel(60)))
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static TemporalPlanningRequest request(

            StopHandlingDurationEstimate pickupHandling,

            StopHandlingDurationEstimate deliveryHandling,

            Optional<TravelDurationEstimate> transfer,

            Instant deliveryDeadline

    ) {

        return new TemporalPlanningRequest(
                START,
                List.of(
                        new TemporalPlanningRequest.Stop(
                                "pickup",
                                TemporalServiceWindow.startingAt(
                                        START
                                ),
                                pickupHandling
                        ),
                        new TemporalPlanningRequest.Stop(
                                "delivery",
                                TemporalServiceWindow.between(
                                        START,
                                        deliveryDeadline
                                ),
                                deliveryHandling
                        )
                ),
                List.of(transfer)
        );
    }

    private static StopHandlingDurationEstimate handling(

            long processingMinutes,

            long unloadingMinutes,

            long reconfigurationMinutes,

            long loadingMinutes

    ) {

        return new StopHandlingDurationEstimate(
                Optional.of(
                        Duration.ofMinutes(processingMinutes)
                ),
                Optional.of(
                        Duration.ofMinutes(unloadingMinutes)
                ),
                Optional.of(
                        Duration.ofMinutes(reconfigurationMinutes)
                ),
                Optional.of(
                        Duration.ofMinutes(loadingMinutes)
                )
        );
    }

    private static TravelDurationEstimate travel(long minutes) {

        return TravelDurationEstimate.operatorProvided(
                Duration.ofMinutes(minutes)
        );
    }
}