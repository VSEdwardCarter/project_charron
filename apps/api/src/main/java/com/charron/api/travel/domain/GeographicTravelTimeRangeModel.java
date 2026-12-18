package com.charron.api.travel.domain;

import com.charron.api.common.measurement.DurationRange;

import java.util.Objects;

public record GeographicTravelTimeRangeModel(

        double minimumEffectiveSpeedMetersPerSecond,

        double maximumEffectiveSpeedMetersPerSecond,

        double minimumRoadDistanceMultiplier,

        double maximumRoadDistanceMultiplier,

        String basisReference

) {

    public GeographicTravelTimeRangeModel {

        // Reuse the existing deterministic model's validation.

        new GeographicTravelTimeModel(
                minimumEffectiveSpeedMetersPerSecond,
                minimumRoadDistanceMultiplier
        );

        new GeographicTravelTimeModel(
                maximumEffectiveSpeedMetersPerSecond,
                maximumRoadDistanceMultiplier
        );

        if (minimumEffectiveSpeedMetersPerSecond
                > maximumEffectiveSpeedMetersPerSecond) {

            throw new IllegalArgumentException(
                    "Minimum speed cannot exceed maximum speed"
            );
        }

        if (minimumRoadDistanceMultiplier
                > maximumRoadDistanceMultiplier) {

            throw new IllegalArgumentException(
                    "Minimum distance multiplier cannot exceed "
                            + "maximum distance multiplier"
            );
        }

        Objects.requireNonNull(basisReference);

        if (basisReference.isBlank()) {

            throw new IllegalArgumentException(
                    "Estimation model basis is required"
            );
        }

        basisReference = basisReference.trim();
    }

    // ========================================================
    // Travel duration estimation
    // ========================================================

    public TravelDurationRangeEstimate estimate(
            double geographicDistanceMeters
    ) {

        // Minimum duration:
        // shortest estimated distance and highest effective speed.

        var minimumModel = new GeographicTravelTimeModel(

                maximumEffectiveSpeedMetersPerSecond,

                minimumRoadDistanceMultiplier
        );

        // Maximum duration:
        // longest estimated distance and lowest effective speed.

        var maximumModel = new GeographicTravelTimeModel(

                minimumEffectiveSpeedMetersPerSecond,

                maximumRoadDistanceMultiplier
        );

        var minimumEstimate =
                minimumModel.estimate(
                        geographicDistanceMeters
                );

        var maximumEstimate =
                maximumModel.estimate(
                        geographicDistanceMeters
                );

        return new TravelDurationRangeEstimate(

                new DurationRange(
                        minimumEstimate.duration(),
                        maximumEstimate.duration()
                ),

                TravelDurationEstimate
                        .Source.GEOGRAPHIC_APPROXIMATION,

                basisReference
        );
    }
}