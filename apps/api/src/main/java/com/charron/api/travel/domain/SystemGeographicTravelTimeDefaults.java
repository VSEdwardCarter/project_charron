package com.charron.api.travel.domain;

/**
 * Versioned CHARRON system assumptions for preliminary
 * geographic travel duration estimation.
 *
 * These parameters are planning assumptions, not verified
 * route measurements or guaranteed travel durations.
 */
public final class SystemGeographicTravelTimeDefaults {

    public static final String BASIS_REFERENCE =
            "charron:geographic-travel-defaults:v1";

    private static final double METERS_PER_SECOND_PER_MPH =
            0.44704;

    private static final double MINIMUM_EFFECTIVE_SPEED_MPH =
            35.0;

    private static final double MAXIMUM_EFFECTIVE_SPEED_MPH =
            55.0;

    private static final double MINIMUM_ROAD_DISTANCE_MULTIPLIER =
            1.15;

    private static final double MAXIMUM_ROAD_DISTANCE_MULTIPLIER =
            1.45;

    private static final GeographicTravelTimeRangeModel MODEL =
            new GeographicTravelTimeRangeModel(

                    MINIMUM_EFFECTIVE_SPEED_MPH
                            * METERS_PER_SECOND_PER_MPH,

                    MAXIMUM_EFFECTIVE_SPEED_MPH
                            * METERS_PER_SECOND_PER_MPH,

                    MINIMUM_ROAD_DISTANCE_MULTIPLIER,

                    MAXIMUM_ROAD_DISTANCE_MULTIPLIER,

                    BASIS_REFERENCE
            );

    private SystemGeographicTravelTimeDefaults() {
    }

    public static GeographicTravelTimeRangeModel model() {

        return MODEL;
    }
}