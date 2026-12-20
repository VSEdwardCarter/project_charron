package com.charron.api.routing.domain;

import java.time.Duration;
import java.util.Objects;

public record RoadRouteLeg(

        int legIndex,

        long distanceMeters,

        Duration travelDuration,

        RoadRouteGeometry geometry

) {

    public RoadRouteLeg {

        if (legIndex < 0) {

            throw new IllegalArgumentException(
                    "Route leg index cannot be negative"
            );
        }

        if (distanceMeters < 0) {

            throw new IllegalArgumentException(
                    "Route leg distance cannot be negative"
            );
        }

        Objects.requireNonNull(
                travelDuration,
                "Route leg travel duration is required"
        );

        if (travelDuration.isNegative()) {

            throw new IllegalArgumentException(
                    "Route leg travel duration cannot be negative"
            );
        }

        Objects.requireNonNull(
                geometry,
                "Route leg geometry is required"
        );
    }
}