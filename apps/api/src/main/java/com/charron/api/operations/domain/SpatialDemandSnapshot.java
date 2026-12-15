package com.charron.api.operations.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record SpatialDemandSnapshot(
        Instant windowStart,
        Instant windowEnd,
        int resolution,
        long totalShipments,
        int totalLocations,
        int activeDestinations,
        List<DestinationDemand> locations,
        List<SpatialDemandCell> cells
) {

    public SpatialDemandSnapshot {

        Objects.requireNonNull(windowStart);
        Objects.requireNonNull(windowEnd);

        if (!windowStart.isBefore(windowEnd)) {

            throw new IllegalArgumentException(
                    "Invalid demand window"
            );
        }

        if (resolution < 0 || resolution > 15) {

            throw new IllegalArgumentException(
                    "Invalid H3 resolution"
            );
        }

        locations = List.copyOf(
                Objects.requireNonNull(locations)
        );

        cells = List.copyOf(
                Objects.requireNonNull(cells)
        );

        if (totalLocations != locations.size()) {

            throw new IllegalArgumentException(
                    "Location count mismatch"
            );
        }

        long locationShipments = locations.stream()
                .mapToLong(DestinationDemand::shipmentCount)
                .reduce(0L, Math::addExact);

        long outboundShipments = locations.stream()
                .mapToLong(
                        DestinationDemand::outboundShipmentCount
                )
                .reduce(0L, Math::addExact);

        long cellShipments = cells.stream()
                .mapToLong(SpatialDemandCell::shipmentCount)
                .reduce(0L, Math::addExact);

        long activeLocationCount = locations.stream()
                .filter(location ->
                        location.shipmentCount() > 0)
                .count();

        long cellDestinationCount = cells.stream()
                .mapToLong(SpatialDemandCell::destinationCount)
                .sum();

        if (totalShipments != locationShipments
                || totalShipments != cellShipments) {

            throw new IllegalArgumentException(
                    "Shipment aggregation mismatch"
            );
        }

        if (totalShipments != outboundShipments) {

            throw new IllegalArgumentException(
                    "Outbound shipment aggregation mismatch"
            );
        }

        if (activeDestinations != activeLocationCount
                || activeDestinations != cellDestinationCount) {

            throw new IllegalArgumentException(
                    "Active destination count mismatch"
            );
        }

        if (cells.stream().anyMatch(
                cell -> cell.resolution() != resolution)) {

            throw new IllegalArgumentException(
                    "Cell resolution mismatch"
            );
        }
    }
}