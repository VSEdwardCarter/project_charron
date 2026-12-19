package com.charron.api.travel.domain;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record TravelEstimationPolicy(

        UUID organizationId,

        Optional<Parameters> parameters

) {

    public record Parameters(

            double minimumEffectiveSpeedMetersPerSecond,

            double maximumEffectiveSpeedMetersPerSecond,

            double minimumRoadDistanceMultiplier,

            double maximumRoadDistanceMultiplier

    ) {

        public Parameters {

            // Reuse the existing travel model's validation.

            new GeographicTravelTimeRangeModel(

                    minimumEffectiveSpeedMetersPerSecond,

                    maximumEffectiveSpeedMetersPerSecond,

                    minimumRoadDistanceMultiplier,

                    maximumRoadDistanceMultiplier,

                    "travel-estimation-policy-parameters"
            );
        }

        public GeographicTravelTimeRangeModel toModel(

                String basisReference

        ) {

            return new GeographicTravelTimeRangeModel(

                    minimumEffectiveSpeedMetersPerSecond,

                    maximumEffectiveSpeedMetersPerSecond,

                    minimumRoadDistanceMultiplier,

                    maximumRoadDistanceMultiplier,

                    basisReference
            );
        }
    }

    public TravelEstimationPolicy {

        Objects.requireNonNull(

                organizationId,

                "Organization ID is required"
        );

        Objects.requireNonNull(

                parameters,

                "Travel estimation configuration is required"
        );
    }

    public static TravelEstimationPolicy unconfigured(

            UUID organizationId

    ) {

        return new TravelEstimationPolicy(

                organizationId,

                Optional.empty()
        );
    }

    public boolean isConfigured() {

        return parameters.isPresent();
    }
}