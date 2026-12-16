
package com.charron.api.loading.web;

import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoOrientationPolicy;

import com.charron.api.fleet.domain.CargoSpaceSpecifications;

import java.util.List;
import java.util.UUID;

public record LoadingPreviewRequest(
        UUID cargoSpaceId,
        List<CargoItem> cargo,
        CargoSpaceSpecifications cargoSpaceSpecifications
) {

    public LoadingPreviewRequest(
            UUID cargoSpaceId,
            List<CargoItem> cargo
    ) {
        this(cargoSpaceId, cargo, null);
    }

    public record CargoItem(
            UUID cargoId,
            String name,
            long quantity,
            long lengthMm,
            long widthMm,
            long heightMm,
            Long weightGrams,
            CargoPackagingType packagingType,
            Boolean packagingEnclosed,
            Boolean packagingPalletized,
            Boolean stackable,
            Long maxSupportedWeightGrams,
            Boolean floorPlacementRequired,
            CargoOrientationPolicy orientationPolicy
    ) {

        public CargoItem {
            if (packagingType == null) {
                packagingType = CargoPackagingType.UNKNOWN;
            }

            if (orientationPolicy == null) {
                orientationPolicy = CargoOrientationPolicy.UNKNOWN;
            }
        }

        public CargoItem(
                UUID cargoId,
                String name,
                long quantity,
                long lengthMm,
                long widthMm,
                long heightMm,
                Long weightGrams
        ) {
            this(
                    cargoId, name, quantity,
                    lengthMm, widthMm, heightMm, weightGrams,
                    CargoPackagingType.UNKNOWN,
                    null, null, null, null, null,
                    CargoOrientationPolicy.UNKNOWN
            );
        }
    }
}
