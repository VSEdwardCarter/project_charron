package com.charron.api.temporal.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TemporalServiceWindowTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final Instant END =
            Instant.parse("2026-12-18T18:00:00Z");

    @Test
    void createsBoundedServiceWindow() {

        var window = TemporalServiceWindow.between(
                START,
                END
        );

        assertEquals(
                START,
                window.earliestServiceStart()
        );

        assertEquals(
                Optional.of(END),
                window.latestServiceCompletion()
        );
    }

    @Test
    void createsOpenEndedServiceWindow() {

        var window = TemporalServiceWindow.startingAt(
                START
        );

        assertTrue(
                window.latestServiceCompletion().isEmpty()
        );
    }

    @Test
    void rejectsDeadlineBeforeEarliestStart() {

        assertThrows(
                IllegalArgumentException.class,
                () -> TemporalServiceWindow.between(
                        START,
                        START.minusSeconds(1)
                )
        );
    }

    @Test
    void acceptsEqualStartAndCompletionBoundary() {

        var window = TemporalServiceWindow.between(
                START,
                START
        );

        assertTrue(
                window.isCompletionWithinWindow(START)
        );
    }

    @Test
    void waitsWhenArrivalPrecedesServiceAvailability() {

        var window = TemporalServiceWindow.between(
                START,
                END
        );

        assertEquals(
                START,
                window.earliestStartAtOrAfter(
                        START.minusSeconds(3600)
                )
        );
    }

    @Test
    void beginsServiceAtArrivalWhenAlreadyAvailable() {

        var window = TemporalServiceWindow.between(
                START,
                END
        );

        Instant arrival = START.plusSeconds(1800);

        assertEquals(
                arrival,
                window.earliestStartAtOrAfter(arrival)
        );
    }

    @Test
    void acceptsCompletionAtDeadline() {

        var window = TemporalServiceWindow.between(
                START,
                END
        );

        assertTrue(
                window.isCompletionWithinWindow(END)
        );
    }

    @Test
    void rejectsCompletionAfterDeadline() {

        var window = TemporalServiceWindow.between(
                START,
                END
        );

        assertFalse(
                window.isCompletionWithinWindow(
                        END.plusSeconds(1)
                )
        );
    }

    @Test
    void rejectsCompletionBeforeServiceWindow() {

        var window = TemporalServiceWindow.between(
                START,
                END
        );

        assertFalse(
                window.isCompletionWithinWindow(
                        START.minusSeconds(1)
                )
        );
    }

    @Test
    void openEndedWindowAcceptsLaterCompletion() {

        var window = TemporalServiceWindow.startingAt(
                START
        );

        assertTrue(
                window.isCompletionWithinWindow(
                        START.plusSeconds(86400)
                )
        );
    }

    @Test
    void rejectsMissingServiceWindowInformation() {

        assertThrows(
                NullPointerException.class,
                () -> new TemporalServiceWindow(
                        null,
                        Optional.empty()
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new TemporalServiceWindow(
                        START,
                        null
                )
        );
    }
}