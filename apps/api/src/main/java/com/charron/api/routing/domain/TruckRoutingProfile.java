package com.charron.api.routing.domain;

import com.charron.api.common.measurement.Weight;

import java.util.EnumSet;
import java.util.Set;

public record TruckRoutingProfile(

        Weight grossOperatingWeight,

        Long overallLengthMillimeters,

        Long overallWidthMillimeters,

        Long overallHeightMillimeters,

        Integer axleCount

) {

    public enum Characteristic {

        GROSS_OPERATING_WEIGHT,

        OVERALL_LENGTH,

        OVERALL_WIDTH,

        OVERALL_HEIGHT,

        AXLE_COUNT
    }

    public TruckRoutingProfile {

        if (grossOperatingWeight != null
                && grossOperatingWeight.grams() <= 0) {

            throw new IllegalArgumentException(
                    "Gross operating weight must be positive"
            );
        }

        requirePositive(
                overallLengthMillimeters,
                "Overall length"
        );

        requirePositive(
                overallWidthMillimeters,
                "Overall width"
        );

        requirePositive(
                overallHeightMillimeters,
                "Overall height"
        );

        if (axleCount != null && axleCount <= 0) {

            throw new IllegalArgumentException(
                    "Axle count must be positive"
            );
        }
    }

    public Set<Characteristic> missingCharacteristics() {

        var missing = EnumSet.noneOf(
                Characteristic.class
        );

        if (grossOperatingWeight == null) {

            missing.add(
                    Characteristic.GROSS_OPERATING_WEIGHT
            );
        }

        if (overallLengthMillimeters == null) {

            missing.add(
                    Characteristic.OVERALL_LENGTH
            );
        }

        if (overallWidthMillimeters == null) {

            missing.add(
                    Characteristic.OVERALL_WIDTH
            );
        }

        if (overallHeightMillimeters == null) {

            missing.add(
                    Characteristic.OVERALL_HEIGHT
            );
        }

        if (axleCount == null) {

            missing.add(
                    Characteristic.AXLE_COUNT
            );
        }

        return Set.copyOf(missing);
    }

    public boolean hasCompleteCharacteristics() {

        return missingCharacteristics().isEmpty();
    }

    private static void requirePositive(

            Long value,

            String characteristic

    ) {

        if (value != null && value <= 0) {

            throw new IllegalArgumentException(
                    characteristic + " must be positive"
            );
        }
    }
}