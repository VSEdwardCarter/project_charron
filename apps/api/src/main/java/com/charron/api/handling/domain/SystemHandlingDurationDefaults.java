package com.charron.api.handling.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain
        .HandlingDurationRangeEstimate.Source;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import java.time.Duration;
import java.util.Map;

/**
 * Versioned CHARRON baseline handling assumptions.
 *
 * These durations represent planning estimates, not measured
 * operational durations or guaranteed service times.
 *
 * Organization and location configurations take precedence.
 */
public final class SystemHandlingDurationDefaults {

    public static final String BASIS_REFERENCE =
            "charron:handling-defaults:v1";

    private static final HandlingDurationProfile PROFILE =
            new HandlingDurationProfile(

                    Map.of(

                            Activity.LOCATION_PROCESSING,
                            estimate(10, 20),

                            Activity.UNLOADING,
                            estimate(20, 45),

                            Activity.LOAD_RECONFIGURATION,
                            estimate(10, 30),

                            Activity.LOADING,
                            estimate(30, 60)
                    )
            );

    private SystemHandlingDurationDefaults() {
    }

    // ========================================================
    // System fallback profile
    // ========================================================

    public static HandlingDurationProfile profile() {

        return PROFILE;
    }

    // ========================================================
    // Versioned planning estimates
    // ========================================================

    private static HandlingDurationRangeEstimate estimate(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new HandlingDurationRangeEstimate(

                new DurationRange(

                        Duration.ofMinutes(minimumMinutes),

                        Duration.ofMinutes(maximumMinutes)
                ),

                Source.CHARRON_ESTIMATED,

                BASIS_REFERENCE
        );
    }
}