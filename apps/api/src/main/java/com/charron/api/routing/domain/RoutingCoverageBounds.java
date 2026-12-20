package com.charron.api.routing.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import java.util.Objects;

public record RoutingCoverageBounds(

        double minimumLatitude,

        double minimumLongitude,

        double maximumLatitude,

        double maximumLongitude

) {

    public RoutingCoverageBounds {

        new GeographicCoordinates(
                minimumLatitude,
                minimumLongitude
        );

        new GeographicCoordinates(
                maximumLatitude,
                maximumLongitude
        );

        if (minimumLatitude >= maximumLatitude) {

            throw new IllegalArgumentException(
                    "Minimum latitude must be below "
                            + "maximum latitude"
            );
        }

        if (minimumLongitude >= maximumLongitude) {

            throw new IllegalArgumentException(
                    "Minimum longitude must be below "
                            + "maximum longitude"
            );
        }
    }

    public boolean contains(

            GeographicCoordinates coordinates

    ) {

        Objects.requireNonNull(coordinates);

        return coordinates.latitude() >= minimumLatitude

                && coordinates.latitude() <= maximumLatitude

                && coordinates.longitude() >= minimumLongitude

                && coordinates.longitude() <= maximumLongitude;
    }
}