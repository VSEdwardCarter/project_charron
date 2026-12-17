package com.charron.api.shipment.web;

import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ShipmentResponse(

        UUID id,
        String reference,

        UUID originLocationId,
        UUID destinationLocationId,

        Instant availableForPickupAt,
        Instant deliveryWindowStart,
        Instant deliveryWindowEnd,

        ShipmentStatus status,

        long demandRevision,

        List<CargoResponse> cargo,

        Instant createdAt,
        Instant updatedAt

) {

    public static ShipmentResponse from(
            Shipment shipment
    ) {

        return new ShipmentResponse(

                shipment.id(),
                shipment.reference(),

                shipment.originLocationId(),
                shipment.destinationLocationId(),

                shipment.availableForPickupAt(),
                shipment.deliveryWindowStart(),
                shipment.deliveryWindowEnd(),

                shipment.status(),

                shipment.demandRevision(),

                shipment.cargo()
                        .stream()
                        .map(CargoResponse::from)
                        .toList(),

                shipment.createdAt(),
                shipment.updatedAt()
        );
    }

    public record CargoResponse(

            UUID id,
            UUID cargoId,
            int quantity

    ) {

        public static CargoResponse from(
                ShipmentCargo cargo
        ) {

            return new CargoResponse(
                    cargo.id(),
                    cargo.cargoId(),
                    cargo.quantity()
            );
        }
    }
}