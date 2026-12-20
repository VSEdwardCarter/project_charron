package com.charron.api.routing.domain;

import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.GeographicCoordinates;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RoadRoutingRequestTest {

    private static final GeographicCoordinates DENVER =
            new GeographicCoordinates(39.7392, -104.9903);

    private static final GeographicCoordinates BOULDER =
            new GeographicCoordinates(40.0150, -105.2705);

    private static final GeographicCoordinates AURORA =
            new GeographicCoordinates(39.7294, -104.8214);

    private static final TruckRoutingProfile PROFILE =
            new TruckRoutingProfile(
                    new Weight(18_000_000L),
                    12_000L,
                    2_500L,
                    4_000L,
                    3
            );

    @Test
    void preservesRequestedWaypointSequence() {

        var request = new RoadRoutingRequest(
                List.of(DENVER, BOULDER, AURORA),
                PROFILE,
                Optional.empty()
        );

        assertEquals(DENVER, request.origin());

        assertEquals(AURORA, request.destination());

        assertEquals(
                BOULDER,
                request.waypoints().get(1)
        );

        assertEquals(2, request.expectedLegCount());
    }

    @Test
    void acceptsExplicitDepartureTime() {

        var departure =
                Instant.parse("2026-12-19T18:00:00Z");

        var request = new RoadRoutingRequest(
                List.of(DENVER, AURORA),
                PROFILE,
                Optional.of(departure)
        );

        assertEquals(
                Optional.of(departure),
                request.departureTime()
        );
    }

    @Test
    void defensivelyCopiesWaypoints() {

        var waypoints = new ArrayList<>(
                List.of(DENVER, AURORA)
        );

        var request = new RoadRoutingRequest(
                waypoints,
                PROFILE,
                Optional.empty()
        );

        waypoints.clear();

        assertEquals(2, request.waypoints().size());
    }

    @Test
    void exposesImmutableWaypoints() {

        var request = new RoadRoutingRequest(
                List.of(DENVER, AURORA),
                PROFILE,
                Optional.empty()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> request.waypoints().clear()
        );
    }

    @Test
    void rejectsSingleWaypoint() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoadRoutingRequest(
                        List.of(DENVER),
                        PROFILE,
                        Optional.empty()
                )
        );
    }

    @Test
    void rejectsNullWaypointCollection() {

        assertThrows(
                NullPointerException.class,
                () -> new RoadRoutingRequest(
                        null,
                        PROFILE,
                        Optional.empty()
                )
        );
    }

    @Test
    void rejectsNullWaypointElement() {

        assertThrows(
                NullPointerException.class,
                () -> new RoadRoutingRequest(
                        Arrays.asList(DENVER, null, AURORA),
                        PROFILE,
                        Optional.empty()
                )
        );
    }

    @Test
    void rejectsMissingVehicleProfile() {

        assertThrows(
                NullPointerException.class,
                () -> new RoadRoutingRequest(
                        List.of(DENVER, AURORA),
                        null,
                        Optional.empty()
                )
        );
    }

    @Test
    void rejectsNullDepartureTimeOptional() {

        assertThrows(
                NullPointerException.class,
                () -> new RoadRoutingRequest(
                        List.of(DENVER, AURORA),
                        PROFILE,
                        null
                )
        );
    }

    @Test
    void acceptsIncompleteVehicleProfile() {

        var incompleteProfile = new TruckRoutingProfile(
                null,
                null,
                null,
                null,
                null
        );

        var request = new RoadRoutingRequest(
                List.of(DENVER, AURORA),
                incompleteProfile,
                Optional.empty()
        );

        assertFalse(
                request.vehicleProfile()
                        .hasCompleteCharacteristics()
        );
    }
}