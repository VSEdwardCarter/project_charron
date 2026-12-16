package com.charron.api.loading.application;

import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoOrientationPolicy;

import java.util.Optional;
import java.util.UUID;

public interface LoadingCargoCatalogLookup {

    record CargoDetails(
            UUID id,
            String name,
            Long lengthMm,
            Long widthMm,
            Long heightMm,
            Long weightGrams,
            CargoPackagingType packagingType,
            Boolean packagingEnclosed,
            Boolean packagingPalletized,
            Boolean stackable,
            Long maxSupportedWeightGrams,
            Boolean floorPlacementRequired,
            CargoOrientationPolicy orientationPolicy
    ) {

        public CargoDetails {
            if (packagingType == null) {
                packagingType = CargoPackagingType.UNKNOWN;
            }

            if (orientationPolicy == null) {
                orientationPolicy = CargoOrientationPolicy.UNKNOWN;
            }
        }

        public CargoDetails(
                UUID id,
                String name,
                Long lengthMm,
                Long widthMm,
                Long heightMm,
                Long weightGrams
        ) {
            this(
                    id, name,
                    lengthMm, widthMm, heightMm, weightGrams,
                    CargoPackagingType.UNKNOWN,
                    null, null, null, null, null,
                    CargoOrientationPolicy.UNKNOWN
            );
        }
    }

    Optional<CargoDetails> findById(
            UUID organizationId,
            UUID cargoId
    );
}