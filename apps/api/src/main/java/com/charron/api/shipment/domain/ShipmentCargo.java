package com.charron.api.shipment.domain;

import java.util.Objects;
import java.util.UUID;

public record ShipmentCargo(

        UUID id,
        UUID cargoId,
        int quantity

) {

    public ShipmentCargo {

        Objects.requireNonNull(
                id,
                "Shipment cargo ID is required"
        );

        Objects.requireNonNull(
                cargoId,
                "Cargo ID is required"
        );

        if (quantity <= 0) {

            throw new IllegalArgumentException(
                    "Shipment cargo quantity must be positive"
            );
        }
    }
}