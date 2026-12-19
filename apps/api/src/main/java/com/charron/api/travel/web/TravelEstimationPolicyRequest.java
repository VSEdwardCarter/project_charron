package com.charron.api.travel.web;

import com.charron.api.travel.domain.TravelEstimationPolicy;

import tools.jackson.databind.JsonNode;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record TravelEstimationPolicyRequest(

        long expectedPolicyRevision,

        Optional<TravelEstimationPolicy.Parameters> parameters

) {

    public TravelEstimationPolicyRequest {

        if (expectedPolicyRevision < 0L) {

            throw new IllegalArgumentException(

                    "Expected policy revision cannot be negative"
            );
        }

        Objects.requireNonNull(parameters);
    }

    public static TravelEstimationPolicyRequest from(

            JsonNode body

    ) {

        if (body == null || !body.isObject()) {

            throw new IllegalArgumentException(

                    "Travel estimation configuration is required"
            );
        }

        JsonNode revision =
                body.get("expectedPolicyRevision");

        if (

                revision == null

                        || !revision.isIntegralNumber()

                        || !revision.canConvertToLong()

                        || revision.asLong() < 0L

        ) {

            throw new IllegalArgumentException(

                    "A nonnegative integer expected policy "
                            + "revision is required"
            );
        }

        JsonNode configuration =
                body.get("parameters");

        if (configuration == null) {

            throw new IllegalArgumentException(

                    "Travel estimation parameters must be "
                            + "provided or explicitly set to null"
            );
        }

        if (configuration.isNull()) {

            return new TravelEstimationPolicyRequest(

                    revision.asLong(),

                    Optional.empty()
            );
        }

        if (!configuration.isObject()) {

            throw new IllegalArgumentException(

                    "Travel estimation parameters must be an object"
            );
        }

        var parameters = new TravelEstimationPolicy.Parameters(

                requireNumber(
                        configuration,
                        "minimumEffectiveSpeedMetersPerSecond"
                ),

                requireNumber(
                        configuration,
                        "maximumEffectiveSpeedMetersPerSecond"
                ),

                requireNumber(
                        configuration,
                        "minimumRoadDistanceMultiplier"
                ),

                requireNumber(
                        configuration,
                        "maximumRoadDistanceMultiplier"
                )
        );

        return new TravelEstimationPolicyRequest(

                revision.asLong(),

                Optional.of(parameters)
        );
    }

    public TravelEstimationPolicy toPolicy(

            UUID organizationId

    ) {

        return new TravelEstimationPolicy(

                organizationId,

                parameters
        );
    }

    private static double requireNumber(

            JsonNode configuration,

            String field

    ) {

        JsonNode value = configuration.get(field);

        if (value == null || !value.isNumber()) {

            throw new IllegalArgumentException(

                    field + " must be a number"
            );
        }

        double number = value.asDouble();

        if (!Double.isFinite(number)) {

            throw new IllegalArgumentException(

                    field + " must be finite"
            );
        }

        return number;
    }
}