package com.charron.api.shipment.domain;

import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;

public record GeographicCompatibilityPolicy(

        UUID organizationId,

        OptionalDouble maximumAdditionalDistanceMeters,

        OptionalDouble maximumRelativeDistanceIncreaseFraction,

        OptionalDouble minimumConsolidationDistanceReductionMeters,

        OptionalDouble maximumEmptyTransferDistanceMeters

) {

    public GeographicCompatibilityPolicy {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        validateCriterion(
                maximumAdditionalDistanceMeters,
                "Maximum additional distance"
        );

        validateCriterion(
                maximumRelativeDistanceIncreaseFraction,
                "Maximum relative distance increase"
        );

        validateCriterion(
                minimumConsolidationDistanceReductionMeters,
                "Minimum consolidation distance reduction"
        );

        validateCriterion(
                maximumEmptyTransferDistanceMeters,
                "Maximum empty transfer distance"
        );
    }

    public static GeographicCompatibilityPolicy unconfigured(
            UUID organizationId
    ) {

        return new GeographicCompatibilityPolicy(
                organizationId,
                OptionalDouble.empty(),
                OptionalDouble.empty(),
                OptionalDouble.empty(),
                OptionalDouble.empty()
        );
    }

    public boolean hasConfiguredCriteria() {

        return maximumAdditionalDistanceMeters.isPresent()
                || maximumRelativeDistanceIncreaseFraction.isPresent()
                || minimumConsolidationDistanceReductionMeters.isPresent()
                || maximumEmptyTransferDistanceMeters.isPresent();
    }

    public boolean hasApplicableCriteria(
            ShipmentGeographicSequence.Pattern pattern
    ) {

        Objects.requireNonNull(
                pattern,
                "Transportation pattern is required"
        );

        if (maximumAdditionalDistanceMeters.isPresent()
                || maximumRelativeDistanceIncreaseFraction.isPresent()) {

            return true;
        }

        return switch (pattern) {

            case CONSOLIDATED ->
                    minimumConsolidationDistanceReductionMeters.isPresent();

            case SEQUENTIAL ->
                    maximumEmptyTransferDistanceMeters.isPresent();
        };
    }

    private static void validateCriterion(
            OptionalDouble criterion,
            String field
    ) {

        Objects.requireNonNull(
                criterion,
                field + " configuration is required"
        );

        if (criterion.isPresent()) {

            double value = criterion.getAsDouble();

            if (!Double.isFinite(value) || value < 0.0) {

                throw new IllegalArgumentException(
                        field + " must be finite and non-negative"
                );
            }
        }
    }
}