package com.charron.api.shipment.domain;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record Shipment(

        UUID id,
        UUID organizationId,
        String reference,

        UUID originLocationId,
        UUID destinationLocationId,

        Instant availableForPickupAt,
        Instant deliveryWindowStart,
        Instant deliveryWindowEnd,

        ShipmentStatus status,

        long demandRevision,

        List<ShipmentCargo> cargo,

        Instant createdAt,
        Instant updatedAt

) {

    public Shipment {

        Objects.requireNonNull(id, "Shipment ID is required");

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                reference,
                "Shipment reference is required"
        );

        if (reference.isBlank()
                || reference.codePointCount(
                0, reference.length()
        ) > 100) {

            throw new IllegalArgumentException(
                    "Shipment reference must contain "
                            + "between 1 and 100 characters"
            );
        }

        Objects.requireNonNull(
                originLocationId,
                "Origin location is required"
        );

        Objects.requireNonNull(
                destinationLocationId,
                "Destination location is required"
        );

        if (originLocationId.equals(destinationLocationId)) {

            throw new IllegalArgumentException(
                    "Shipment origin and destination "
                            + "must be different"
            );
        }

        Objects.requireNonNull(
                availableForPickupAt,
                "Pickup availability is required"
        );

        Objects.requireNonNull(
                deliveryWindowStart,
                "Delivery window start is required"
        );

        Objects.requireNonNull(
                deliveryWindowEnd,
                "Delivery window end is required"
        );

        if (!deliveryWindowStart.isBefore(deliveryWindowEnd)) {

            throw new IllegalArgumentException(
                    "Delivery window start must precede "
                            + "delivery window end"
            );
        }

        if (!availableForPickupAt.isBefore(deliveryWindowEnd)) {

            throw new IllegalArgumentException(
                    "Pickup availability must precede "
                            + "the delivery deadline"
            );
        }

        Objects.requireNonNull(
                status,
                "Shipment status is required"
        );

        if (demandRevision < 0) {

            throw new IllegalArgumentException(
                    "Shipment demand revision cannot be negative"
            );
        }

        cargo = List.copyOf(
                Objects.requireNonNull(
                        cargo,
                        "Shipment cargo composition is required"
                )
        );

        Set<UUID> lineIds = new HashSet<>();
        Set<UUID> cargoIds = new HashSet<>();

        for (ShipmentCargo line : cargo) {

            if (!lineIds.add(line.id())) {

                throw new IllegalArgumentException(
                        "Duplicate shipment cargo line ID"
                );
            }

            if (!cargoIds.add(line.cargoId())) {

                throw new IllegalArgumentException(
                        "Duplicate cargo type within shipment"
                );
            }
        }

        Objects.requireNonNull(
                createdAt,
                "Shipment creation timestamp is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Shipment update timestamp is required"
        );

        if (updatedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Shipment update timestamp cannot "
                            + "precede creation timestamp"
            );
        }
    }
}