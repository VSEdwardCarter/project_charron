package com.charron.api.location.infrastructure;

import com.charron.api.location.domain.GeographicCoordinates;
import com.uber.h3core.H3Core;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

@Component
public class H3SpatialIndex {

    private final H3Core h3;

    public H3SpatialIndex() {

        try {

            this.h3 = H3Core.newInstance();

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "Unable to initialize H3 spatial indexing",
                    exception
            );
        }
    }

    public String cell(
            GeographicCoordinates coordinates,
            int resolution
    ) {

        Objects.requireNonNull(
                coordinates,
                "Coordinates are required"
        );

        if (resolution < 0 || resolution > 15) {

            throw new IllegalArgumentException(
                    "H3 resolution must be between 0 and 15"
            );
        }

        return h3.latLngToCellAddress(
                coordinates.latitude(),
                coordinates.longitude(),
                resolution
        );
    }

    public List<GeographicCoordinates> boundary(
            String cell
    ) {

        validateCell(cell);

        return h3.cellToBoundary(cell)
                .stream()
                .map(point -> new GeographicCoordinates(
                        point.lat,
                        point.lng
                ))
                .toList();
    }

    public List<String> neighborhood(
            String cell,
            int radius
    ) {

        validateCell(cell);

        if (radius < 0 || radius > 10) {

            throw new IllegalArgumentException(
                    "Neighborhood radius must be between 0 and 10"
            );
        }

        return List.copyOf(
                h3.gridDisk(cell, radius)
        );
    }

    private void validateCell(String cell) {

        if (cell == null
                || !cell.matches("[0-9a-fA-F]{15}")
                || !h3.isValidCell(cell)) {

            throw new IllegalArgumentException(
                    "Invalid H3 cell"
            );
        }
    }
}