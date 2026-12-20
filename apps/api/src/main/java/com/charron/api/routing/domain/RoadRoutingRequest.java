package com.charron.api.routing.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public record RoadRoutingRequest(

        List<GeographicCoordinates> waypoints,

        TruckRoutingProfile vehicleProfile,

        Optional<Instant> departureTime

) {

    public RoadRoutingRequest {

        Objects.requireNonNull(
                waypoints,
                "Routing waypoints are required"
        );

        waypoints = List.copyOf(waypoints);

        if (waypoints.size() < 2) {

            throw new IllegalArgumentException(
                    "Routing requires at least two waypoints"
            );
        }

        Objects.requireNonNull(
                vehicleProfile,
                "Routing vehicle profile is required"
        );

        Objects.requireNonNull(
                departureTime,
                "Departure time optional is required"
        );
    }

    public GeographicCoordinates origin() {

        return waypoints.getFirst();
    }

    public GeographicCoordinates destination() {

        return waypoints.getLast();
    }

    public int expectedLegCount() {

        return waypoints.size() - 1;
    }
}