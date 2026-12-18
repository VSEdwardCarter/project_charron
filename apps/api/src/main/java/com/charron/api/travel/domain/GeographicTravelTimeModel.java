package com.charron.api.travel.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;

public record GeographicTravelTimeModel(

        double effectiveSpeedMetersPerSecond,

        double roadDistanceMultiplier

) {

    public GeographicTravelTimeModel {

        if (!Double.isFinite(effectiveSpeedMetersPerSecond)
                || effectiveSpeedMetersPerSecond <= 0.0) {

            throw new IllegalArgumentException(

                    "Effective travel speed must be "
                            + "finite and positive"
            );
        }

        if (!Double.isFinite(roadDistanceMultiplier)
                || roadDistanceMultiplier < 1.0) {

            throw new IllegalArgumentException(

                    "Road distance multiplier must be "
                            + "finite and at least one"
            );
        }
    }

    public TravelDurationEstimate estimate(
            double geographicDistanceMeters
    ) {

        if (!Double.isFinite(geographicDistanceMeters)
                || geographicDistanceMeters < 0.0) {

            throw new IllegalArgumentException(

                    "Geographic distance must be "
                            + "finite and nonnegative"
            );
        }

        try {

            long estimatedSeconds =
                    BigDecimal.valueOf(
                                    geographicDistanceMeters
                            )

                            .multiply(
                                    BigDecimal.valueOf(
                                            roadDistanceMultiplier
                                    )
                            )

                            .divide(

                                    BigDecimal.valueOf(
                                            effectiveSpeedMetersPerSecond
                                    ),

                                    0,

                                    RoundingMode.CEILING
                            )

                            .longValueExact();

            return new TravelDurationEstimate(

                    Duration.ofSeconds(estimatedSeconds),

                    TravelDurationEstimate.Source
                            .GEOGRAPHIC_APPROXIMATION
            );

        } catch (ArithmeticException failure) {

            throw new IllegalArgumentException(

                    "Estimated travel duration exceeds supported range",

                    failure
            );
        }
    }
}