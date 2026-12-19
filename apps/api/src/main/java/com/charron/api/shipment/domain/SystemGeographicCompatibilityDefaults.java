package com.charron.api.shipment.domain;

import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;

/**
 * Versioned system assumptions for preliminary geographic
 * transportation opportunity assessment.
 *
 * These values are configurable planning assumptions,
 * not industry standards or transportation requirements.
 */
public final class SystemGeographicCompatibilityDefaults {

    public static final String BASIS_REFERENCE =
            "charron:geographic-compatibility-defaults:v1";

    // ========================================================
    // Canonical system thresholds
    // ========================================================

    // 25 international miles.
    public static final double MAXIMUM_ADDITIONAL_DISTANCE_METERS =
            40_233.6;

    // 15 percent.
    public static final double MAXIMUM_RELATIVE_DISTANCE_INCREASE_FRACTION =
            0.15;

    // Consolidation should not increase estimated distance
    // relative to independent transportation.
    public static final double MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION_METERS =
            0.0;

    // 50 international miles.
    public static final double MAXIMUM_EMPTY_TRANSFER_DISTANCE_METERS =
            80_467.2;

    private SystemGeographicCompatibilityDefaults() {
    }

    // ========================================================
    // Organization-scoped system policy
    // ========================================================

    public static GeographicCompatibilityPolicy policy(
            UUID organizationId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        return new GeographicCompatibilityPolicy(

                organizationId,

                OptionalDouble.of(
                        MAXIMUM_ADDITIONAL_DISTANCE_METERS
                ),

                OptionalDouble.of(
                        MAXIMUM_RELATIVE_DISTANCE_INCREASE_FRACTION
                ),

                OptionalDouble.of(
                        MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION_METERS
                ),

                OptionalDouble.of(
                        MAXIMUM_EMPTY_TRANSFER_DISTANCE_METERS
                )
        );
    }
}