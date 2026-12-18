package com.charron.api.location.domain;

import java.util.Objects;

public final class GeographicDistance {

    private static final double EARTH_RADIUS_METERS =
            6_371_008.8;

    private GeographicDistance() {
    }

    public static double betweenMeters(
            GeographicCoordinates origin,
            GeographicCoordinates destination
    ) {

        Objects.requireNonNull(
                origin,
                "Origin coordinates are required"
        );

        Objects.requireNonNull(
                destination,
                "Destination coordinates are required"
        );

        double originLatitude =
                Math.toRadians(origin.latitude());

        double destinationLatitude =
                Math.toRadians(destination.latitude());

        double latitudeDifference =
                destinationLatitude - originLatitude;

        double longitudeDifference =
                Math.toRadians(
                        destination.longitude()
                                - origin.longitude()
                );

        double latitudeComponent =
                Math.sin(latitudeDifference / 2.0);

        double longitudeComponent =
                Math.sin(longitudeDifference / 2.0);

        double haversine =
                latitudeComponent * latitudeComponent
                        + Math.cos(originLatitude)
                        * Math.cos(destinationLatitude)
                        * longitudeComponent
                        * longitudeComponent;

        double boundedHaversine =
                Math.max(0.0, Math.min(1.0, haversine));

        double centralAngle =
                2.0 * Math.atan2(
                        Math.sqrt(boundedHaversine),
                        Math.sqrt(1.0 - boundedHaversine)
                );

        return EARTH_RADIUS_METERS * centralAngle;
    }
}