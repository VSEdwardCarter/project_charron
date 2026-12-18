package com.charron.api.temporal.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TemporalScheduleAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private Instant atMinutes(long minutes) {

        return START.plus(
                Duration.ofMinutes(minutes)
        );
    }

    private TemporalStop stop(

            String reference,

            long earliest,

            long deadline,

            long serviceMinutes

    ) {

        return new TemporalStop(

                reference,

                TemporalServiceWindow.between(
                        atMinutes(earliest),
                        atMinutes(deadline)
                ),

                Duration.ofMinutes(serviceMinutes)
        );
    }

    @Test
    void evaluatesCompleteScheduleWithinServiceWindows() {

        var request = new TemporalScheduleRequest(

                START,

                List.of(
                        stop("STOP-1", 0, 30, 15),
                        stop("STOP-2", 60, 120, 20),
                        stop("STOP-3", 90, 150, 10)
                ),

                List.of(
                        Duration.ofMinutes(30),
                        Duration.ofMinutes(15)
                )
        );

        var result =
                TemporalScheduleAssessment.evaluate(
                        request
                );

        assertEquals(
                TemporalScheduleAssessment
                        .Status.SATISFIES_WINDOWS,
                result.status()
        );

        assertTrue(
                result.satisfiesAllServiceWindows()
        );

        assertEquals(
                3,
                result.stopAssessments().size()
        );

        assertEquals(
                atMinutes(105),
                result.finalCompletionAt()
        );

        assertEquals(
                Duration.ofMinutes(105),
                result.totalElapsedDuration()
        );

        assertEquals(
                Duration.ofMinutes(45),
                result.totalTransferDuration()
        );

        assertEquals(
                Duration.ofMinutes(45),
                result.totalServiceDuration()
        );

        assertEquals(
                Duration.ofMinutes(15),
                result.totalWaitingDuration()
        );

        assertEquals(
                0L,
                result.violatedStopCount()
        );
    }

    @Test
    void continuesAssessmentAfterDeadlineViolations() {

        var first = stop("STOP-1", 30, 60, 15);

        var second = stop("STOP-2", 120, 135, 20);

        var third = stop("STOP-3", 145, 152, 10);

        var request = new TemporalScheduleRequest(

                START,

                List.of(first, second, third),

                List.of(
                        Duration.ofMinutes(45),
                        Duration.ofMinutes(10)
                )
        );

        var result =
                TemporalScheduleAssessment.evaluate(
                        request
                );

        assertEquals(
                TemporalScheduleAssessment
                        .Status.VIOLATES_WINDOWS,
                result.status()
        );

        assertFalse(
                result.satisfiesAllServiceWindows()
        );

        assertEquals(
                3,
                result.stopAssessments().size()
        );

        assertEquals(
                2L,
                result.violatedStopCount()
        );

        assertEquals(

                List.of(second, third),

                result.violatedStops()
                        .stream()
                        .map(TemporalStopAssessment::stop)
                        .toList()
        );

        assertEquals(
                atMinutes(160),
                result.finalCompletionAt()
        );

        assertEquals(
                Duration.ofMinutes(8),
                result.maximumLatenessDuration()
        );

        assertEquals(
                Duration.ofMinutes(60),
                result.totalWaitingDuration()
        );
    }

    @Test
    void reconcilesAllScheduleDurations() {

        var request = new TemporalScheduleRequest(

                START,

                List.of(
                        stop("STOP-1", 30, 60, 15),
                        stop("STOP-2", 120, 135, 20)
                ),

                List.of(
                        Duration.ofMinutes(45)
                )
        );

        var result =
                TemporalScheduleAssessment.evaluate(
                        request
                );

        Duration accountedDuration =
                result.totalTransferDuration()
                        .plus(result.totalWaitingDuration())
                        .plus(result.totalServiceDuration());

        assertEquals(
                accountedDuration,
                result.totalElapsedDuration()
        );
    }

    @Test
    void supportsSingleStopAndZeroDurations() {

        TemporalStop stop = new TemporalStop(

                "STOP-1",

                TemporalServiceWindow.startingAt(START),

                Duration.ZERO
        );

        var request = new TemporalScheduleRequest(

                START,

                List.of(stop),

                List.of()
        );

        var result =
                TemporalScheduleAssessment.evaluate(
                        request
                );

        assertTrue(
                result.satisfiesAllServiceWindows()
        );

        assertEquals(
                START,
                result.finalCompletionAt()
        );

        assertEquals(
                Duration.ZERO,
                result.totalElapsedDuration()
        );

        assertEquals(
                Duration.ZERO,
                result.maximumLatenessDuration()
        );
    }

    @Test
    void preservesImmutableAssessmentResults() {

        var request = new TemporalScheduleRequest(

                START,

                List.of(
                        stop("STOP-1", 0, 30, 15)
                ),

                List.of()
        );

        var result =
                TemporalScheduleAssessment.evaluate(
                        request
                );

        assertThrows(

                UnsupportedOperationException.class,

                () -> result.stopAssessments().clear()
        );
    }

    @Test
    void rejectsTransferTimestampOverflow() {

        Instant nearLimit =
                Instant.MAX.minusSeconds(1);

        var stop = new TemporalStop(

                "STOP-1",

                TemporalServiceWindow.startingAt(
                        nearLimit
                ),

                Duration.ZERO
        );

        var second = new TemporalStop(

                "STOP-2",

                stop.serviceWindow(),

                Duration.ZERO
        );

        var request = new TemporalScheduleRequest(

                nearLimit,

                List.of(stop, second),

                List.of(Duration.ofSeconds(2))
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> TemporalScheduleAssessment.evaluate(
                        request
                )
        );
    }
}