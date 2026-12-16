package com.charron.api.cargo.domain;

public record CargoPackaging(
        CargoPackagingType type,
        Boolean enclosed,
        Boolean palletized
) {

    public CargoPackaging {
        if (type == null) {
            type = CargoPackagingType.UNKNOWN;
        }
    }

    public static CargoPackaging unknown() {
        return new CargoPackaging(
                CargoPackagingType.UNKNOWN,
                null,
                null
        );
    }
}