package com.charron.api.temporal.domain;

import com.charron.api.common.measurement.DurationRange;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TemporalScheduleRangeAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    @Test
    void classifiesRobustlyFeasibleSchedule() {

        var assessment = assess(
                range(20, 40),
                range(30, 40),
                range(10, 20),
                120
        );

        assertEquals(
                TemporalScheduleRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,
                assessment.status()
        );

        assertEquals(
                range(60, 100),
                assessment.elapsedDurationRange()
        );

        assertEquals(
                DurationRange.zero(),
                assessment.maximumLatenessRange()
        );
    }

    @Test
    void classifiesConditionallyFeasibleSchedule() {

        var assessment = assess(
                range(20, 60),
                range(30, 60),
                range(10, 30),
                120
        );

        assertEquals(
                TemporalScheduleRangeAssessment
                        .Status.CONDITIONALLY_FEASIBLE,
                assessment.status()
        );

        assertTrue(
                assessment.minimumAssessment()
                        .satisfiesAllServiceWindows()
        );

        assertFalse(
                assessment.maximumAssessment()
                        .satisfiesAllServiceWindows()
        );

        assertEquals(
                range(60, 150),
                assessment.elapsedDurationRange()
        );

        assertEquals(
                range(0, 30),
                assessment.maximumLatenessRange()
        );
    }

    @Test
    void classifiesInfeasibleSchedule() {

        var assessment = assess(
                range(40, 60),
                range(60, 80),
                range(30, 50),
                120
        );

        assertEquals(
                TemporalScheduleRangeAssessment
                        .Status.INFEASIBLE,
                assessment.status()
        );

        assertEquals(
                range(10, 70),
                assessment.maximumLatenessRange()
        );
    }

    @Test
    void exactDurationsProduceExactAssessment() {

        var assessment = assess(
                range(30, 30),
                range(60, 60),
                range(30, 30),
                120
        );

        assertEquals(
                TemporalScheduleRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,
                assessment.status()
        );

        assertTrue(
                assessment.elapsedDurationRange().isExact()
        );

        assertEquals(
                START.plus(minutes(120)),
                assessment.maximumAssessment()
                        .finalCompletionAt()
        );
    }

    @Test
    void waitingCanAbsorbDurationUncertainty() {

        var request = new TemporalScheduleRangeRequest(

                START,

                List.of(

                        new TemporalScheduleRangeRequest.Stop(
                                "pickup",
                                TemporalServiceWindow.startingAt(
                                        START
                                ),
                                range(10, 30)
                        ),

                        new TemporalScheduleRangeRequest.Stop(
                                "delivery",
                                TemporalServiceWindow.between(
                                        START.plus(minutes(120)),
                                        START.plus(minutes(180))
                                ),
                                range(20, 20)
                        )
                ),

                List.of(range(30, 60))
        );

        var assessment =
                TemporalScheduleRangeAssessment.evaluate(
                        request
                );

        assertEquals(
                TemporalScheduleRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,
                assessment.status()
        );

        assertEquals(
                range(140, 140),
                assessment.elapsedDurationRange()
        );
    }

    @Test
    void earlierWindowViolationRemainsSignificant() {

        var request = new TemporalScheduleRangeRequest(

                START,

                List.of(

                        new TemporalScheduleRangeRequest.Stop(
                                "pickup",
                                TemporalServiceWindow.between(
                                        START,
                                        START.plus(minutes(20))
                                ),
                                range(30, 40)
                        ),

                        new TemporalScheduleRangeRequest.Stop(
                                "delivery",
                                TemporalServiceWindow.between(
                                        START,
                                        START.plus(minutes(180))
                                ),
                                range(10, 20)
                        )
                ),

                List.of(range(30, 40))
        );

        var assessment =
                TemporalScheduleRangeAssessment.evaluate(
                        request
                );

        assertEquals(
                TemporalScheduleRangeAssessment
                        .Status.INFEASIBLE,
                assessment.status()
        );

        assertEquals(
                range(10, 20),
                assessment.maximumLatenessRange()
        );
    }

    @Test
    void rejectsIncorrectTransferCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new TemporalScheduleRangeRequest(

                        START,

                        List.of(
                                new TemporalScheduleRangeRequest.Stop(
                                        "pickup",
                                        TemporalServiceWindow.startingAt(
                                                START
                                        ),
                                        range(10, 30)
                                )
                        ),

                        List.of(range(30, 60))
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static TemporalScheduleRangeAssessment assess(

            DurationRange pickupDuration,

            DurationRange transferDuration,

            DurationRange deliveryDuration,

            long deliveryDeadlineMinutes

    ) {

        var request = new TemporalScheduleRangeRequest(

                START,

                List.of(

                        new TemporalScheduleRangeRequest.Stop(
                                "pickup",
                                TemporalServiceWindow.startingAt(
                                        START
                                ),
                                pickupDuration
                        ),

                        new TemporalScheduleRangeRequest.Stop(
                                "delivery",
                                TemporalServiceWindow.between(
                                        START,
                                        START.plus(
                                                minutes(
                                                        deliveryDeadlineMinutes
                                                )
                                        )
                                ),
                                deliveryDuration
                        )
                ),

                List.of(transferDuration)
        );

        return TemporalScheduleRangeAssessment.evaluate(
                request
        );
    }

    private static DurationRange range(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new DurationRange(
                minutes(minimumMinutes),
                minutes(maximumMinutes)
        );
    }

    private static Duration minutes(long value) {

        return Duration.ofMinutes(value);
    }
}