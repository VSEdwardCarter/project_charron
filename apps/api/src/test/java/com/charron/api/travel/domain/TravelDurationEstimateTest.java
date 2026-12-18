package com.charron.api.travel.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class TravelDurationEstimateTest {

    @Test
    void createsOperatorProvidedEstimate() {

        var estimate =
                TravelDurationEstimate.operatorProvided(

                        Duration.ofMinutes(45)
                );

        assertEquals(

                Duration.ofMinutes(45),

                estimate.duration()
        );

        assertEquals(

                TravelDurationEstimate.Source.OPERATOR_PROVIDED,

                estimate.source()
        );
    }

    @Test
    void permitsExplicitZeroDuration() {

        var estimate =
                TravelDurationEstimate.operatorProvided(

                        Duration.ZERO
                );

        assertEquals(
                Duration.ZERO,
                estimate.duration()
        );
    }

    @Test
    void rejectsNegativeDuration() {

        assertThrows(

                IllegalArgumentException.class,

                () -> TravelDurationEstimate.operatorProvided(

                        Duration.ofSeconds(-1)
                )
        );
    }

    @Test
    void rejectsMissingDuration() {

        assertThrows(

                NullPointerException.class,

                () -> TravelDurationEstimate.operatorProvided(null)
        );
    }

    @Test
    void rejectsMissingSource() {

        assertThrows(

                NullPointerException.class,

                () -> new TravelDurationEstimate(

                        Duration.ZERO,

                        null
                )
        );
    }
}