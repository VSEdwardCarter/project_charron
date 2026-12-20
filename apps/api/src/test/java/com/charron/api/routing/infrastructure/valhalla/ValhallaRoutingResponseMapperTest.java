package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.RoutingProvenance;
import com.charron.api.routing.domain.TruckRoutingProfile;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ValhallaRoutingResponseMapperTest {

    private static final JsonMapper JSON =
            JsonMapper.builder().build();

    private static final RoadRoutingRequest REQUEST =
            new RoadRoutingRequest(

                    List.of(
                            new GeographicCoordinates(
                                    39.7392,
                                    -104.9903
                            ),
                            new GeographicCoordinates(
                                    39.7600,
                                    -104.9650
                            ),
                            new GeographicCoordinates(
                                    39.7500,
                                    -104.9000
                            ),
                            new GeographicCoordinates(
                                    39.7294,
                                    -104.8214
                            )
                    ),

                    new TruckRoutingProfile(
                            new Weight(18_000_000L),
                            12_000L,
                            2_500L,
                            4_000L,
                            3
                    ),

                    Optional.empty()
            );

    private static final RoutingProvenance PROVENANCE =
            new RoutingProvenance(
                    "valhalla",
                    Optional.of("3.9.3-266e7d5da"),
                    Optional.of("colorado-2026-12-19"),
                    Instant.parse("2026-12-19T23:00:00Z")
            );

    private static final Set<RoadRoutingOutcome.Limitation>
            LIMITATIONS = Set.of(

            RoadRoutingOutcome.Limitation
                    .PROVIDER_VEHICLE_DEFAULTS,

            RoadRoutingOutcome.Limitation
                    .REGIONAL_GRAPH_COVERAGE,

            RoadRoutingOutcome.Limitation
                    .INCOMPLETE_ADMINISTRATIVE_DATA,

            RoadRoutingOutcome.Limitation
                    .NO_LIVE_TRAFFIC,

            RoadRoutingOutcome.Limitation
                    .NO_ELEVATION_DATA,

            RoadRoutingOutcome.Limitation
                    .PARTIAL_CONDITIONAL_RESTRICTIONS
    );

    @Test
    void normalizesActualValhallaRoute() throws Exception {

        var result = map(loadFixture());

        assertEquals(27831, result.distanceMeters());

        assertEquals(
                Duration.ofMillis(2124430),
                result.travelDuration()
        );

        assertEquals(3, result.legs().size());
    }

    @Test
    void preservesIndividualLegMeasurements() throws Exception {

        var result = map(loadFixture());

        assertEquals(
                4861,
                result.legs().get(0).distanceMeters()
        );

        assertEquals(
                Duration.ofMillis(508605),
                result.legs().get(0).travelDuration()
        );

        assertEquals(
                6950,
                result.legs().get(1).distanceMeters()
        );

        assertEquals(
                Duration.ofMillis(654517),
                result.legs().get(1).travelDuration()
        );

        assertEquals(
                16019,
                result.legs().get(2).distanceMeters()
        );

        assertEquals(
                Duration.ofMillis(961307),
                result.legs().get(2).travelDuration()
        );
    }

    @Test
    void decodesActualRoadGeometry() throws Exception {

        var result = map(loadFixture());

        for (var leg : result.legs()) {

            assertTrue(
                    leg.geometry().coordinateCount() > 2
            );

            for (var coordinate :
                    leg.geometry().coordinates()) {

                assertTrue(
                        coordinate.latitude() > 39.70
                                && coordinate.latitude() < 39.80
                );

                assertTrue(
                        coordinate.longitude() > -105.01
                                && coordinate.longitude() < -104.80
                );
            }
        }
    }

    @Test
    void preservesProviderLimitationsAndProvenance()
            throws Exception {

        var result = map(loadFixture());

        assertEquals(
                LIMITATIONS,
                result.limitations()
        );

        assertEquals(
                PROVENANCE,
                result.provenance()
        );

        assertEquals(
                REQUEST,
                result.request()
        );
    }

    @Test
    void rejectsMissingTripObject() {

        assertThrows(
                IllegalArgumentException.class,
                () -> map(Map.of())
        );
    }

    @Test
    void rejectsUnexpectedDistanceUnits() throws Exception {

        var trip = mutableTrip();

        trip.put("units", "miles");

        assertThrows(
                IllegalArgumentException.class,
                () -> map(Map.of("trip", trip))
        );
    }

    @Test
    void rejectsUnsuccessfulProviderStatus() throws Exception {

        var trip = mutableTrip();

        trip.put("status", 1);

        assertThrows(
                IllegalArgumentException.class,
                () -> map(Map.of("trip", trip))
        );
    }

    @Test
    void rejectsMissingRouteLegs() throws Exception {

        var trip = mutableTrip();

        trip.remove("legs");

        assertThrows(
                IllegalArgumentException.class,
                () -> map(Map.of("trip", trip))
        );
    }

    @Test
    void rejectsIncorrectRouteLegCount() throws Exception {

        var trip = mutableTrip();

        trip.put("legs", List.of());

        assertThrows(
                IllegalArgumentException.class,
                () -> map(Map.of("trip", trip))
        );
    }

    @Test
    void rejectsIncorrectLocationCount() throws Exception {

        var trip = mutableTrip();

        trip.put("locations", List.of());

        assertThrows(
                IllegalArgumentException.class,
                () -> map(Map.of("trip", trip))
        );
    }

    @Test
    void rejectsNegativeRouteDistance() throws Exception {

        var trip = mutableTrip();

        trip.put(
                "summary",
                Map.of(
                        "length", -1,
                        "time", 100
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> map(Map.of("trip", trip))
        );
    }

    private static RoadRoutingOutcome.Success map(

            Map<?, ?> response

    ) {

        return ValhallaRoutingResponseMapper.map(

                response,

                REQUEST,

                PROVENANCE,

                LIMITATIONS
        );
    }

    private static Map<?, ?> loadFixture()
            throws Exception {

        try (var input =
                     ValhallaRoutingResponseMapperTest.class
                             .getResourceAsStream(
                                     "/routing/valhalla/"
                                             + "colorado-urban-route.json"
                             )) {

            assertNotNull(
                    input,
                    "Valhalla fixture is missing"
            );

            return JSON.readValue(
                    input,
                    Map.class
            );
        }
    }

    private static Map<String, Object> mutableTrip()
            throws Exception {

        var fixture = loadFixture();

        var original =
                (Map<?, ?>) fixture.get("trip");

        Map<String, Object> result =
                new HashMap<>();

        original.forEach(
                (key, value) -> result.put(
                        (String) key,
                        value
                )
        );

        return result;
    }
}