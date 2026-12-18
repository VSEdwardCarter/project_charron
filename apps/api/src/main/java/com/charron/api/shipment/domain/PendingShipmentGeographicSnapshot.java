package com.charron.api.shipment.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record PendingShipmentGeographicSnapshot(

        UUID organizationId,

        UUID shipmentId,

        String reference,

        long demandRevision,

        Endpoint origin,

        Endpoint destination,

        Instant availableForPickupAt,

        Instant deliveryWindowStart,

        Instant deliveryWindowEnd

) {

    public PendingShipmentGeographicSnapshot {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                shipmentId,
                "Shipment ID is required"
        );

        Objects.requireNonNull(
                reference,
                "Shipment reference is required"
        );

        Objects.requireNonNull(
                origin,
                "Shipment origin is required"
        );

        Objects.requireNonNull(
                destination,
                "Shipment destination is required"
        );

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

        if (reference.isBlank()) {

            throw new IllegalArgumentException(
                    "Shipment reference cannot be blank"
            );
        }

        if (demandRevision < 0L) {

            throw new IllegalArgumentException(
                    "Demand revision cannot be negative"
            );
        }

        if (origin.locationId().equals(
                destination.locationId()
        )) {

            throw new IllegalArgumentException(
                    "Origin and destination must be different locations"
            );
        }

        if (!deliveryWindowStart.isBefore(deliveryWindowEnd)) {

            throw new IllegalArgumentException(
                    "Delivery window start must precede window end"
            );
        }

        if (!availableForPickupAt.isBefore(deliveryWindowEnd)) {

            throw new IllegalArgumentException(
                    "Pickup availability must precede delivery window end"
            );
        }
    }

    public record Endpoint(

            UUID locationId,

            GeographicCoordinates coordinates,

            Instant locationUpdatedAt

    ) {

        public Endpoint {

            Objects.requireNonNull(
                    locationId,
                    "Operational location ID is required"
            );

            Objects.requireNonNull(
                    coordinates,
                    "Geographic coordinates are required"
            );

            Objects.requireNonNull(
                    locationUpdatedAt,
                    "Location update timestamp is required"
            );
        }
    }
}