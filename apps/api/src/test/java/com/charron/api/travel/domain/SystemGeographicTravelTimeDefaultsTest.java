package com.charron.api.travel.domain;

import com.charron.api.common.measurement.DurationRange;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SystemGeographicTravelTimeDefaultsTest {

    private static final double TOLERANCE = 1.0e-9;

    @Test
    void definesExpectedEffectiveSpeedRange() {

        var model =
                SystemGeographicTravelTimeDefaults.model();

        assertEquals(

                15.6464,

                model.minimumEffectiveSpeedMetersPerSecond(),

                TOLERANCE
        );

        assertEquals(

                24.5872,

                model.maximumEffectiveSpeedMetersPerSecond(),

                TOLERANCE
        );
    }

    @Test
    void definesExpectedRoadDistanceMultipliers() {

        var model =
                SystemGeographicTravelTimeDefaults.model();

        assertEquals(

                1.15,

                model.minimumRoadDistanceMultiplier(),

                TOLERANCE
        );

        assertEquals(

                1.45,

                model.maximumRoadDistanceMultiplier(),

                TOLERANCE
        );
    }

    @Test
    void exposesVersionedEstimationBasis() {

        assertEquals(

                "charron:geographic-travel-defaults:v1",

                SystemGeographicTravelTimeDefaults
                        .model()
                        .basisReference()
        );
    }

    @Test
    void generatesGeographicApproximationWithProvenance() {

        var estimate =
                SystemGeographicTravelTimeDefaults
                        .model()
                        .estimate(160934.4);

        assertEquals(

                TravelDurationEstimate.Source
                        .GEOGRAPHIC_APPROXIMATION,

                estimate.source()
        );

        assertEquals(

                SystemGeographicTravelTimeDefaults
                        .BASIS_REFERENCE,

                estimate.basisReference()
        );
    }

    @Test
    void generatesExpectedDurationRangeForOneHundredMiles() {

        double geographicDistanceMeters = 160934.4;

        var minimumModel =
                new GeographicTravelTimeModel(

                        24.5872,

                        1.15
                );

        var maximumModel =
                new GeographicTravelTimeModel(

                        15.6464,

                        1.45
                );

        var expected = new DurationRange(

                minimumModel
                        .estimate(geographicDistanceMeters)
                        .duration(),

                maximumModel
                        .estimate(geographicDistanceMeters)
                        .duration()
        );

        var actual =
                SystemGeographicTravelTimeDefaults
                        .model()
                        .estimate(geographicDistanceMeters);

        assertEquals(

                expected,

                actual.durationRange()
        );
    }
}