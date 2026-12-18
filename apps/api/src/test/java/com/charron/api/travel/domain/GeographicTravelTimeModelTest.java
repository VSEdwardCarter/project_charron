package com.charron.api.travel.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class GeographicTravelTimeModelTest {

    @Test
    void estimatesTravelDuration() {

        var model = new GeographicTravelTimeModel(

                20.0,

                1.2
        );

        var estimate = model.estimate(
                60_000.0
        );

        assertEquals(

                Duration.ofHours(1),

                estimate.duration()
        );

        assertEquals(

                TravelDurationEstimate.Source
                        .GEOGRAPHIC_APPROXIMATION,

                estimate.source()
        );
    }

    @Test
    void roundsFractionalSecondsUpward() {

        var model = new GeographicTravelTimeModel(

                20.0,

                1.0
        );

        var estimate = model.estimate(
                21.0
        );

        assertEquals(

                Duration.ofSeconds(2),

                estimate.duration()
        );
    }

    @Test
    void permitsZeroGeographicDistance() {

        var model = new GeographicTravelTimeModel(

                20.0,

                1.2
        );

        assertEquals(

                Duration.ZERO,

                model.estimate(0.0).duration()
        );
    }

    @Test
    void higherDistanceMultiplierIncreasesDuration() {

        var lower = new GeographicTravelTimeModel(

                20.0,

                1.0
        );

        var higher = new GeographicTravelTimeModel(

                20.0,

                1.5
        );

        assertTrue(

                higher.estimate(60_000.0).duration()

                        .compareTo(
                                lower.estimate(60_000.0).duration()
                        ) > 0
        );
    }

    @Test
    void lowerEffectiveSpeedIncreasesDuration() {

        var faster = new GeographicTravelTimeModel(

                20.0,

                1.2
        );

        var slower = new GeographicTravelTimeModel(

                10.0,

                1.2
        );

        assertEquals(

                faster.estimate(60_000.0)
                        .duration()
                        .multipliedBy(2),

                slower.estimate(60_000.0)
                        .duration()
        );
    }

    @Test
    void rejectsInvalidEffectiveSpeed() {

        for (double speed : new double[]{

                0.0,

                -1.0,

                Double.NaN,

                Double.POSITIVE_INFINITY

        }) {

            assertThrows(

                    IllegalArgumentException.class,

                    () -> new GeographicTravelTimeModel(
                            speed,
                            1.2
                    )
            );
        }
    }

    @Test
    void rejectsInvalidDistanceMultipliers() {

        for (double multiplier : new double[]{

                0.0,

                0.9,

                -1.0,

                Double.NaN,

                Double.POSITIVE_INFINITY

        }) {

            assertThrows(

                    IllegalArgumentException.class,

                    () -> new GeographicTravelTimeModel(
                            20.0,
                            multiplier
                    )
            );
        }
    }

    @Test
    void rejectsInvalidGeographicDistances() {

        var model = new GeographicTravelTimeModel(

                20.0,

                1.2
        );

        for (double distance : new double[]{

                -1.0,

                Double.NaN,

                Double.POSITIVE_INFINITY

        }) {

            assertThrows(

                    IllegalArgumentException.class,

                    () -> model.estimate(distance)
            );
        }
    }

    @Test
    void rejectsUnrepresentableTravelDuration() {

        var model = new GeographicTravelTimeModel(

                1.0,

                1.0
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> model.estimate(Double.MAX_VALUE)
        );
    }
}