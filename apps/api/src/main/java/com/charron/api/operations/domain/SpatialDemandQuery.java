package com.charron.api.operations.domain;

import java.time.Duration;
import java.time.Instant;

public record SpatialDemandQuery(
        Instant windowStart,
        Instant windowEnd,
        int resolution
) {

    public static final int MINIMUM_RESOLUTION = 0;

    public static final int MAXIMUM_RESOLUTION = 15;

    public static final int DEFAULT_RESOLUTION = 7;

    public static final Duration MAXIMUM_WINDOW =
            Duration.ofDays(366);

    public SpatialDemandQuery {

        if (windowStart == null || windowEnd == null) {

            throw new IllegalArgumentException(
                    "Both demand window boundaries are required"
            );
        }

        if (!windowStart.isBefore(windowEnd)) {

            throw new IllegalArgumentException(
                    "Window start must precede window end"
            );
        }

        if (Duration.between(windowStart, windowEnd)
                .compareTo(MAXIMUM_WINDOW) > 0) {

            throw new IllegalArgumentException(
                    "Demand window cannot exceed 366 days"
            );
        }

        if (resolution < MINIMUM_RESOLUTION
                || resolution > MAXIMUM_RESOLUTION) {

            throw new IllegalArgumentException(
                    "H3 resolution must be between 0 and 15"
            );
        }
    }
}