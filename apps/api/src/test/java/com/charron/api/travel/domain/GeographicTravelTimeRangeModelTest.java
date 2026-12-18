package com.charron.api.travel.domain;

import com.charron.api.common.measurement.DurationRange;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class GeographicTravelTimeRangeModelTest {

    private static final String BASIS =
            "test-geographic-travel-model-1";

    @Test
    void calculatesOptimisticAndConservativeDurations() {

        var model = new GeographicTravelTimeRangeModel(

                10.0,
                20.0,

                1.0,
                1.5,

                BASIS
        );

        var estimate = model.estimate(60_000.0);

        assertEquals(
                Duration.ofSeconds(3_000),
                estimate.durationRange().minimum()
        );

        assertEquals(
                Duration.ofSeconds(9_000),
                estimate.durationRange().maximum()
        );

        assertEquals(
                TravelDurationEstimate
                        .Source.GEOGRAPHIC_APPROXIMATION,

                estimate.source()
        );

        assertEquals(
                BASIS,
                estimate.basisReference()
        );
    }

    @Test
    void identicalModelBoundsProduceExactRange() {

        var model = new GeographicTravelTimeRangeModel(

                20.0,
                20.0,

                1.2,
                1.2,

                BASIS
        );

        var estimate = model.estimate(60_000.0);

        assertTrue(
                estimate.durationRange().isExact()
        );

        assertEquals(
                DurationRange.exact(
                        Duration.ofHours(1)
                ),

                estimate.durationRange()
        );
    }

    @Test
    void preservesDeterministicRoundingBehavior() {

        var model = new GeographicTravelTimeRangeModel(

                10.0,
                20.0,

                1.0,
                1.5,

                BASIS
        );

        var estimate = model.estimate(21.0);

        assertEquals(
                Duration.ofSeconds(2),
                estimate.durationRange().minimum()
        );

        assertEquals(
                Duration.ofSeconds(4),
                estimate.durationRange().maximum()
        );
    }

    @Test
    void zeroGeographicDistanceProducesZeroRange() {

        var model = model();

        var estimate = model.estimate(0.0);

        assertEquals(
                DurationRange.zero(),
                estimate.durationRange()
        );
    }

    @Test
    void supportsOperatorProvidedExactDuration() {

        var estimate =
                TravelDurationRangeEstimate.operatorProvided(

                        Duration.ofMinutes(90),

                        "test-operator-estimate-1"
                );

        assertEquals(
                TravelDurationEstimate
                        .Source.OPERATOR_PROVIDED,

                estimate.source()
        );

        assertEquals(
                DurationRange.exact(
                        Duration.ofMinutes(90)
                ),

                estimate.durationRange()
        );
    }

    @Test
    void supportsOperatorProvidedDurationRange() {

        var range = new DurationRange(

                Duration.ofMinutes(60),

                Duration.ofMinutes(120)
        );

        var estimate =
                TravelDurationRangeEstimate.operatorProvided(

                        range,

                        "test-operator-estimate-2"
                );

        assertEquals(
                range,
                estimate.durationRange()
        );

        assertEquals(
                TravelDurationEstimate
                        .Source.OPERATOR_PROVIDED,

                estimate.source()
        );
    }

    @Test
    void convertsExistingDeterministicEstimate() {

        var deterministic =
                new GeographicTravelTimeModel(
                        20.0,
                        1.2
                ).estimate(60_000.0);

        var estimate =
                TravelDurationRangeEstimate.fromExactEstimate(

                        deterministic,

                        BASIS
                );

        assertEquals(
                DurationRange.exact(
                        deterministic.duration()
                ),

                estimate.durationRange()
        );

        assertEquals(
                deterministic.source(),
                estimate.source()
        );
    }

    @Test
    void rejectsReversedSpeedBounds() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new GeographicTravelTimeRangeModel(

                        20.0,
                        10.0,

                        1.0,
                        1.5,

                        BASIS
                )
        );
    }

    @Test
    void rejectsReversedDistanceMultiplierBounds() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new GeographicTravelTimeRangeModel(

                        10.0,
                        20.0,

                        1.5,
                        1.0,

                        BASIS
                )
        );
    }

    @Test
    void rejectsInvalidSpeed() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new GeographicTravelTimeRangeModel(

                        0.0,
                        20.0,

                        1.0,
                        1.5,

                        BASIS
                )
        );
    }

    @Test
    void rejectsInvalidDistanceMultiplier() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new GeographicTravelTimeRangeModel(

                        10.0,
                        20.0,

                        0.9,
                        1.5,

                        BASIS
                )
        );
    }

    @Test
    void rejectsNonFiniteModelParameters() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new GeographicTravelTimeRangeModel(

                        10.0,
                        Double.POSITIVE_INFINITY,

                        1.0,
                        1.5,

                        BASIS
                )
        );

        assertThrows(
                IllegalArgumentException.class,

                () -> new GeographicTravelTimeRangeModel(

                        10.0,
                        20.0,

                        1.0,
                        Double.NaN,

                        BASIS
                )
        );
    }

    @Test
    void rejectsInvalidGeographicDistance() {

        var model = model();

        assertThrows(
                IllegalArgumentException.class,

                () -> model.estimate(-1.0)
        );

        assertThrows(
                IllegalArgumentException.class,

                () -> model.estimate(Double.NaN)
        );

        assertThrows(
                IllegalArgumentException.class,

                () -> model.estimate(
                        Double.POSITIVE_INFINITY
                )
        );
    }

    @Test
    void rejectsUnrepresentableTravelDuration() {

        var model = model();

        assertThrows(
                IllegalArgumentException.class,

                () -> model.estimate(Double.MAX_VALUE)
        );
    }

    @Test
    void rejectsMissingEstimationBasis() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new GeographicTravelTimeRangeModel(

                        10.0,
                        20.0,

                        1.0,
                        1.5,

                        " "
                )
        );

        assertThrows(
                IllegalArgumentException.class,

                () -> TravelDurationRangeEstimate
                        .operatorProvided(

                                Duration.ofHours(1),

                                ""
                        )
        );
    }

    private static GeographicTravelTimeRangeModel model() {

        return new GeographicTravelTimeRangeModel(

                10.0,
                20.0,

                1.0,
                1.5,

                BASIS
        );
    }
}