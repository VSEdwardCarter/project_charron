package com.charron.api.cargo.domain;

import com.charron.api.common.measurement.Weight;

public record CargoHandlingConstraints(
        Boolean stackable,
        Weight maxSupportedWeight,
        Boolean floorPlacementRequired,
        CargoOrientationPolicy orientationPolicy
) {

    public CargoHandlingConstraints {

        if (orientationPolicy == null) {
            orientationPolicy = CargoOrientationPolicy.UNKNOWN;
        }

        if (maxSupportedWeight != null) {

            if (maxSupportedWeight.grams() < 0) {
                throw new IllegalArgumentException(
                        "Maximum supported weight cannot be negative"
                );
            }

            if (maxSupportedWeight.grams() > 0
                    && !Boolean.TRUE.equals(stackable)) {

                throw new IllegalArgumentException(
                        "Positive supported weight requires "
                                + "explicit stackability"
                );
            }
        }
    }

    public static CargoHandlingConstraints unknown() {
        return new CargoHandlingConstraints(
                null,
                null,
                null,
                CargoOrientationPolicy.UNKNOWN
        );
    }

    public boolean permitsSupportingCargo() {

        return Boolean.TRUE.equals(stackable)
                && maxSupportedWeight != null
                && maxSupportedWeight.grams() > 0;
    }

    public boolean permitsElevatedPlacement() {

        return Boolean.FALSE.equals(floorPlacementRequired);
    }

    public boolean permitsHorizontalRotation() {

        return orientationPolicy
                == CargoOrientationPolicy.ROTATABLE_UPRIGHT;
    }
}