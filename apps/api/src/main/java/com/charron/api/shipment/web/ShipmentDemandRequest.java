package com.charron.api.shipment.web;

import com.charron.api.shipment.application.ShipmentService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ShipmentDemandRequest(

        String reference,

        UUID originLocationId,
        UUID destinationLocationId,

        Instant availableForPickupAt,
        Instant deliveryWindowStart,
        Instant deliveryWindowEnd,

        List<CargoRequest> cargo

) {

    public List<ShipmentService.RequestedCargo>
    toRequestedCargo() {

        require(
                reference != null,
                "Shipment reference is required"
        );

        require(
                originLocationId != null,
                "Origin location is required"
        );

        require(
                destinationLocationId != null,
                "Destination location is required"
        );

        require(
                availableForPickupAt != null,
                "Pickup availability is required"
        );

        require(
                deliveryWindowStart != null,
                "Delivery window start is required"
        );

        require(
                deliveryWindowEnd != null,
                "Delivery window end is required"
        );

        require(
                cargo != null && !cargo.isEmpty(),
                "Shipment must contain at least one cargo type"
        );

        return cargo.stream()
                .map(line -> {

                    require(
                            line != null,
                            "Shipment cargo line is required"
                    );

                    require(
                            line.cargoId() != null,
                            "Cargo ID is required"
                    );

                    require(
                            line.quantity() != null,
                            "Cargo quantity is required"
                    );

                    return new ShipmentService.RequestedCargo(
                            line.cargoId(),
                            line.quantity()
                    );
                })
                .toList();
    }

    private static void require(
            boolean condition,
            String message
    ) {

        if (!condition) {

            throw new IllegalArgumentException(message);
        }
    }

    public record CargoRequest(

            UUID cargoId,
            Integer quantity

    ) {
    }
}