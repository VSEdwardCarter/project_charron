package com.charron.api.operations.domain;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;

import java.util.Objects;
import java.util.UUID;

public record DestinationDemand(
        UUID locationId,
        String name,
        LocationType locationType,
        GeographicCoordinates coordinates,
        long shipmentCount,
        long outboundShipmentCount
) {

    public DestinationDemand {

        Objects.requireNonNull(
                locationId,
                "Location ID is required"
        );

        Objects.requireNonNull(
                name,
                "Location name is required"
        );

        if (name.isBlank()) {

            throw new IllegalArgumentException(
                    "Location name cannot be blank"
            );
        }

        Objects.requireNonNull(
                locationType,
                "Location type is required"
        );

        Objects.requireNonNull(
                coordinates,
                "Geographic coordinates are required"
        );

        if (shipmentCount < 0) {

            throw new IllegalArgumentException(
                    "Shipment count cannot be negative"
            );
        }

        if (outboundShipmentCount < 0) {

            throw new IllegalArgumentException(
                    "Outbound shipment count cannot be negative"
            );
        }
    }
}