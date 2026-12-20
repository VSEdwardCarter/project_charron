package com.charron.api.commercial.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoPackaging;
import com.charron.api.shipment.domain.ShipmentCargo;

import java.util.Objects;

public record CommercialCargoSnapshot(

        ShipmentCargo line,

        String name,

        String reference,

        String description,

        CargoMeasurements measurements,

        CargoPackaging packaging,

        CargoHandlingConstraints handlingConstraints

) {

    public CommercialCargoSnapshot {

        Objects.requireNonNull(
                line,
                "Shipment cargo line is required"
        );

        if (name == null || name.isBlank()) {

            throw new IllegalArgumentException(
                    "Cargo name is required"
            );
        }

        Objects.requireNonNull(
                packaging,
                "Cargo packaging is required"
        );

        Objects.requireNonNull(
                handlingConstraints,
                "Cargo handling constraints are required"
        );
    }

    public static CommercialCargoSnapshot capture(
            ShipmentCargo line,
            Cargo cargo
    ) {

        Objects.requireNonNull(
                line,
                "Shipment cargo line is required"
        );

        Objects.requireNonNull(
                cargo,
                "Cargo is required"
        );

        if (!line.cargoId().equals(cargo.getId())) {

            throw new IllegalArgumentException(
                    "Cargo identity does not match "
                            + "the shipment cargo line"
            );
        }

        return new CommercialCargoSnapshot(

                line,

                cargo.getName(),

                cargo.getReference(),

                cargo.getDescription(),

                cargo.getMeasurements(),

                cargo.getPackaging(),

                cargo.getHandlingConstraints()
        );
    }
}