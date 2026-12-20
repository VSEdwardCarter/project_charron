package com.charron.api.commercial.domain;

import java.util.Objects;
import java.util.UUID;

public record CommercialCompensation(

        UUID id,

        int ordinal,

        ComponentType componentType,

        String description,

        CommercialMoney money

) {

    public CommercialCompensation {

        Objects.requireNonNull(
                id,
                "Compensation component ID is required"
        );

        if (ordinal <= 0) {

            throw new IllegalArgumentException(
                    "Compensation component ordinal "
                            + "must be positive"
            );
        }

        Objects.requireNonNull(
                componentType,
                "Compensation component type is required"
        );

        description = CommercialText.optional(
                description,
                "Compensation description",
                500
        );

        Objects.requireNonNull(
                money,
                "Compensation amount is required"
        );

        if (componentType != ComponentType.ADJUSTMENT) {

            money.requireNonNegative();
        }
    }

    public enum ComponentType {

        LINEHAUL,

        FUEL_SURCHARGE,

        ACCESSORIAL,

        ADJUSTMENT,

        OTHER

    }
}