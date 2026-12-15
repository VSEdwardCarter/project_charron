package com.charron.api.operations.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import java.util.List;
import java.util.Objects;

public record SpatialDemandCell(
        String cellId,
        int resolution,
        long shipmentCount,
        int destinationCount,
        List<GeographicCoordinates> boundary
) {

    public SpatialDemandCell {

        Objects.requireNonNull(
                cellId,
                "H3 cell ID is required"
        );

        if (cellId.isBlank()) {

            throw new IllegalArgumentException(
                    "H3 cell ID cannot be blank"
            );
        }

        if (resolution < 0 || resolution > 15) {

            throw new IllegalArgumentException(
                    "Invalid H3 resolution"
            );
        }

        if (shipmentCount <= 0) {

            throw new IllegalArgumentException(
                    "Spatial demand must contain shipments"
            );
        }

        if (destinationCount <= 0
                || destinationCount > shipmentCount) {

            throw new IllegalArgumentException(
                    "Invalid destination count"
            );
        }

        boundary = List.copyOf(
                Objects.requireNonNull(
                        boundary,
                        "Cell boundary is required"
                )
        );

        if (boundary.size() < 3) {

            throw new IllegalArgumentException(
                    "Cell boundary requires at least three points"
            );
        }
    }
}