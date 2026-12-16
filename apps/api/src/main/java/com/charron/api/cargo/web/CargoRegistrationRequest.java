
package com.charron.api.cargo.web;

import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoOrientationPolicy;

public record CargoRegistrationRequest(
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

    public CargoRegistrationRequest(
            String name,
            String reference,
            String description,
            Long weightGrams,
            Long lengthMm,
            Long widthMm,
            Long heightMm
    ) {
        this(
                name,
                reference,
                description,
                weightGrams,
                lengthMm,
                widthMm,
                heightMm,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }
}
