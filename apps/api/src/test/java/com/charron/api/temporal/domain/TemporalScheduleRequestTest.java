package com.charron.api.temporal.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TemporalScheduleRequestTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private TemporalStop stop(String reference) {

        return new TemporalStop(

                reference,

                TemporalServiceWindow.startingAt(START),

                Duration.ofMinutes(15)
        );
    }

    @Test
    void createsOrderedSchedule() {

        var first = stop("STOP-1");

        var second = stop("STOP-2");

        var third = stop("STOP-3");

        var request = new TemporalScheduleRequest(

                START,

                List.of(first, second, third),

                List.of(
                        Duration.ofMinutes(30),
                        Duration.ofHours(1)
                )
        );

        assertEquals(
                START,
                request.initialArrivalAt()
        );

        assertEquals(
                List.of(first, second, third),
                request.stops()
        );

        assertEquals(
                2,
                request.transferDurations().size()
        );
    }

    @Test
    void permitsSingleStopWithoutTransfers() {

        var request = new TemporalScheduleRequest(

                START,

                List.of(stop("STOP-1")),

                List.of()
        );

        assertEquals(
                1,
                request.stops().size()
        );

        assertTrue(
                request.transferDurations().isEmpty()
        );
    }

    @Test
    void permitsExplicitZeroTransferDuration() {

        var request = new TemporalScheduleRequest(

                START,

                List.of(
                        stop("STOP-1"),
                        stop("STOP-2")
                ),

                List.of(Duration.ZERO)
        );

        assertEquals(
                Duration.ZERO,
                request.transferDurations().getFirst()
        );
    }

    @Test
    void rejectsMissingStops() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalScheduleRequest(
                        START,
                        List.of(),
                        List.of()
                )
        );
    }

    @Test
    void rejectsInsufficientTransferDurations() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalScheduleRequest(

                        START,

                        List.of(
                                stop("STOP-1"),
                                stop("STOP-2")
                        ),

                        List.of()
                )
        );
    }

    @Test
    void rejectsExcessTransferDurations() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalScheduleRequest(

                        START,

                        List.of(stop("STOP-1")),

                        List.of(Duration.ofMinutes(30))
                )
        );
    }

    @Test
    void rejectsNegativeTransferDuration() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalScheduleRequest(

                        START,

                        List.of(
                                stop("STOP-1"),
                                stop("STOP-2")
                        ),

                        List.of(Duration.ofSeconds(-1))
                )
        );
    }

    @Test
    void rejectsDuplicateStopReferences() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalScheduleRequest(

                        START,

                        List.of(
                                stop("STOP-1"),
                                stop("STOP-1")
                        ),

                        List.of(Duration.ZERO)
                )
        );
    }

    @Test
    void preservesImmutableScheduleInputs() {

        var stops = new ArrayList<>(
                List.of(
                        stop("STOP-1"),
                        stop("STOP-2")
                )
        );

        var transfers = new ArrayList<>(
                List.of(Duration.ofMinutes(30))
        );

        var request = new TemporalScheduleRequest(

                START,

                stops,

                transfers
        );

        stops.clear();

        transfers.clear();

        assertEquals(
                2,
                request.stops().size()
        );

        assertEquals(
                1,
                request.transferDurations().size()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> request.stops().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> request.transferDurations().clear()
        );
    }

    @Test
    void rejectsMissingInitialArrival() {

        assertThrows(

                NullPointerException.class,

                () -> new TemporalScheduleRequest(

                        null,

                        List.of(stop("STOP-1")),

                        List.of()
                )
        );
    }

    @Test
    void rejectsMissingInputCollections() {

        assertThrows(
                NullPointerException.class,
                () -> new TemporalScheduleRequest(
                        START,
                        null,
                        List.of()
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new TemporalScheduleRequest(
                        START,
                        List.of(stop("STOP-1")),
                        null
                )
        );
    }
}