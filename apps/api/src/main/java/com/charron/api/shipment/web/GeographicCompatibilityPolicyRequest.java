package com.charron.api.shipment.web;

import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;

import java.util.OptionalDouble;
import java.util.UUID;

public record GeographicCompatibilityPolicyRequest(

        Long expectedPolicyRevision,

        Double maximumAdditionalDistanceMeters,

        Double maximumRelativeDistanceIncreaseFraction,

        Double minimumConsolidationDistanceReductionMeters,

        Double maximumEmptyTransferDistanceMeters

) {

    public long requireExpectedRevision() {

        if (expectedPolicyRevision == null
                || expectedPolicyRevision < 0L) {

            throw new IllegalArgumentException(
                    "A nonnegative expected policy revision is required"
            );
        }

        return expectedPolicyRevision;
    }

    public GeographicCompatibilityPolicy toPolicy(
            UUID organizationId
    ) {

        return new GeographicCompatibilityPolicy(

                organizationId,

                optional(maximumAdditionalDistanceMeters),

                optional(maximumRelativeDistanceIncreaseFraction),

                optional(minimumConsolidationDistanceReductionMeters),

                optional(maximumEmptyTransferDistanceMeters)
        );
    }

    private static OptionalDouble optional(Double value) {

        return value == null
                ? OptionalDouble.empty()
                : OptionalDouble.of(value);
    }
}