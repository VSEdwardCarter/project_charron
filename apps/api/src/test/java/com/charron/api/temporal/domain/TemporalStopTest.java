package com.charron.api.temporal.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class TemporalStopTest {

    private static final TemporalServiceWindow WINDOW =
            TemporalServiceWindow.startingAt(
                    Instant.parse("2026-12-18T15:00:00Z")
            );

    @Test
    void createsTemporalStop() {

        var stop = new TemporalStop(

                "STOP-1",

                WINDOW,

                Duration.ofMinutes(30)
        );

        assertEquals(
                "STOP-1",
                stop.reference()
        );

        assertEquals(
                WINDOW,
                stop.serviceWindow()
        );

        assertEquals(
                Duration.ofMinutes(30),
                stop.serviceDuration()
        );
    }

    @Test
    void permitsExplicitZeroServiceDuration() {

        var stop = new TemporalStop(

                "STOP-1",

                WINDOW,

                Duration.ZERO
        );

        assertEquals(
                Duration.ZERO,
                stop.serviceDuration()
        );
    }

    @Test
    void rejectsNegativeServiceDuration() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalStop(
                        "STOP-1",
                        WINDOW,
                        Duration.ofSeconds(-1)
                )
        );
    }

    @Test
    void rejectsBlankStopReference() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TemporalStop(
                        " ",
                        WINDOW,
                        Duration.ZERO
                )
        );
    }

    @Test
    void rejectsMissingStopInformation() {

        assertThrows(
                NullPointerException.class,
                () -> new TemporalStop(
                        null,
                        WINDOW,
                        Duration.ZERO
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new TemporalStop(
                        "STOP-1",
                        null,
                        Duration.ZERO
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new TemporalStop(
                        "STOP-1",
                        WINDOW,
                        null
                )
        );
    }
}