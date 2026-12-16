
package com.charron.api.cargo.web;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoPackaging;
import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoOrientationPolicy;

import java.util.UUID;

public record CargoResponse(
        UUID id,
        String name,
        String reference,
        String description,
        Long weightGrams,
        Long lengthMm,
        Long widthMm,
        Long heightMm,
        CargoPackagingType packagingType,
        Boolean packagingEnclosed,
        Boolean packagingPalletized,
        Boolean stackable,
        Long maxSupportedWeightGrams,
        Boolean floorPlacementRequired,
        CargoOrientationPolicy orientationPolicy
) {

    public CargoResponse(
            UUID id,
            String name,
            String reference,
            String description,
            Long weightGrams,
            Long lengthMm,
            Long widthMm,
            Long heightMm
    ) {
        this(
                id,
                name,
                reference,
                description,
                weightGrams,
                lengthMm,
                widthMm,
                heightMm,
                CargoPackagingType.UNKNOWN,
                null,
                null,
                null,
                null,
                null,
                CargoOrientationPolicy.UNKNOWN
        );
    }

    public static CargoResponse from(Cargo cargo) {
        CargoMeasurements measurements = cargo.getMeasurements();

        Long weightGrams = null;
        Long lengthMm = null;
        Long widthMm = null;
        Long heightMm = null;

        if (measurements != null) {
            if (measurements.weight() != null) {
                weightGrams = measurements.weight().grams();
            }

            if (measurements.dimensions() != null) {
                lengthMm = measurements.dimensions().lengthMm();
                widthMm = measurements.dimensions().widthMm();
                heightMm = measurements.dimensions().heightMm();
            }
        }

        CargoPackaging packaging = cargo.getPackaging();

        CargoHandlingConstraints handling =
                cargo.getHandlingConstraints();

        Long maxSupportedWeightGrams =
                handling.maxSupportedWeight() == null
                        ? null
                        : handling.maxSupportedWeight().grams();

        return new CargoResponse(
                cargo.getId(),
                cargo.getName(),
                cargo.getReference(),
                cargo.getDescription(),
                weightGrams,
                lengthMm,
                widthMm,
                heightMm,
                packaging.type(),
                packaging.enclosed(),
                packaging.palletized(),
                handling.stackable(),
                maxSupportedWeightGrams,
                handling.floorPlacementRequired(),
                handling.orientationPolicy()
        );
    }
}
