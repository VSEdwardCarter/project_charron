package com.charron.api.routing.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import java.util.List;
import java.util.Objects;

public record RoadRouteGeometry(

        List<GeographicCoordinates> coordinates

) {

    public RoadRouteGeometry {

        Objects.requireNonNull(
                coordinates,
                "Route geometry coordinates are required"
        );

        coordinates = List.copyOf(coordinates);

        if (coordinates.size() < 2) {

            throw new IllegalArgumentException(
                    "Route geometry requires at least two coordinates"
            );
        }
    }

    public GeographicCoordinates start() {

        return coordinates.getFirst();
    }

    public GeographicCoordinates end() {

        return coordinates.getLast();
    }

    public int coordinateCount() {

        return coordinates.size();
    }
}