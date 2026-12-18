package com.charron.api.temporal.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TemporalStopAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final Instant END =
            START.plus(Duration.ofHours(2));

    private TemporalStop stop(Duration duration) {

        return new TemporalStop(

                "STOP-1",

                TemporalServiceWindow.between(
                        START,
                        END
                ),

                duration
        );
    }

    @Test
    void waitsUntilServiceBecomesAvailable() {

        var assessment = new TemporalStopAssessment(

                stop(Duration.ofMinutes(30)),

                START.minus(Duration.ofMinutes(15))
        );

        assertEquals(
                START,
                assessment.serviceStartAt()
        );

        assertEquals(
                START.plus(Duration.ofMinutes(30)),
                assessment.serviceCompletionAt()
        );

        assertEquals(
                Duration.ofMinutes(15),
                assessment.waitingDuration()
        );

        assertEquals(
                Optional.of(Duration.ofMinutes(90)),
                assessment.deadlineSlack()
        );

        assertTrue(
                assessment.satisfiesServiceWindow()
        );
    }

    @Test
    void startsImmediatelyWhenServiceIsAvailable() {

        Instant arrival =
                START.plus(Duration.ofMinutes(15));

        var assessment = new TemporalStopAssessment(

                stop(Duration.ofMinutes(30)),

                arrival
        );

        assertEquals(
                arrival,
                assessment.serviceStartAt()
        );

        assertEquals(
                Duration.ZERO,
                assessment.waitingDuration()
        );
    }

    @Test
    void satisfiesWindowWhenCompletionEqualsDeadline() {

        var assessment = new TemporalStopAssessment(

                stop(Duration.ofMinutes(30)),

                END.minus(Duration.ofMinutes(30))
        );

        assertTrue(
                assessment.satisfiesServiceWindow()
        );

        assertEquals(
                Optional.of(Duration.ZERO),
                assessment.deadlineSlack()
        );

        assertEquals(
                Duration.ZERO,
                assessment.latenessDuration()
        );
    }

    @Test
    void evaluatesCompletionRatherThanArrival() {

        var assessment = new TemporalStopAssessment(

                stop(Duration.ofMinutes(30)),

                END.minus(Duration.ofMinutes(10))
        );

        assertFalse(
                assessment.satisfiesServiceWindow()
        );

        assertEquals(
                END.plus(Duration.ofMinutes(20)),
                assessment.serviceCompletionAt()
        );

        assertEquals(
                Optional.of(Duration.ofMinutes(-20)),
                assessment.deadlineSlack()
        );

        assertEquals(
                Duration.ofMinutes(20),
                assessment.latenessDuration()
        );
    }

    @Test
    void supportsOpenEndedServiceWindows() {

        TemporalStop stop = new TemporalStop(

                "OPEN-END",

                TemporalServiceWindow.startingAt(START),

                Duration.ofHours(10)
        );

        var assessment = new TemporalStopAssessment(

                stop,

                START
        );

        assertTrue(
                assessment.satisfiesServiceWindow()
        );

        assertTrue(
                assessment.deadlineSlack().isEmpty()
        );

        assertEquals(
                Duration.ZERO,
                assessment.latenessDuration()
        );
    }

    @Test
    void rejectsTimestampOverflow() {

        TemporalStop stop = new TemporalStop(

                "OVERFLOW",

                TemporalServiceWindow.startingAt(
                        Instant.MAX
                ),

                Duration.ofSeconds(1)
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalStopAssessment(
                        stop,
                        Instant.MAX
                )
        );
    }
}