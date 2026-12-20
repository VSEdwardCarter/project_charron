package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.TruckRoutingProfile;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ValhallaRoutingRequestMapperTest {

    private static final GeographicCoordinates A =
            new GeographicCoordinates(
                    39.7392,
                    -104.9903
            );

    private static final GeographicCoordinates B =
            new GeographicCoordinates(
                    39.7294,
                    -104.8214
            );

    private static final TruckRoutingProfile PROFILE =
            new TruckRoutingProfile(
                    new Weight(18_000_000L),
                    12_000L,
                    2_500L,
                    4_000L,
                    3
            );

    @Test
    void mapsTruckCostingAndUnits() {

        var result = ValhallaRoutingRequestMapper.map(
                request(PROFILE)
        );

        assertEquals("truck", result.get("costing"));

        assertEquals("kilometers", result.get("units"));

        assertEquals("json", result.get("format"));
    }

    @Test
    void preservesOrderedBreakWaypoints() {

        var result = ValhallaRoutingRequestMapper.map(
                request(PROFILE)
        );

        var locations = (List<?>) result.get("locations");

        assertEquals(2, locations.size());

        assertEquals(
                Map.of(
                        "lat", A.latitude(),
                        "lon", A.longitude(),
                        "type", "break"
                ),
                locations.get(0)
        );

        assertEquals(
                Map.of(
                        "lat", B.latitude(),
                        "lon", B.longitude(),
                        "type", "break"
                ),
                locations.get(1)
        );
    }

    @Test
    void convertsGramsAndMillimetersToProviderUnits() {

        var result = ValhallaRoutingRequestMapper.map(
                request(PROFILE)
        );

        var options =
                (Map<?, ?>) result.get("costing_options");

        var truck =
                (Map<?, ?>) options.get("truck");

        assertDecimal("18", truck.get("weight"));

        assertDecimal("12", truck.get("length"));

        assertDecimal("2.5", truck.get("width"));

        assertDecimal("4", truck.get("height"));

        assertEquals(3, truck.get("axle_count"));
    }

    @Test
    void doesNotInventUnmodeledVehicleCharacteristics() {

        var result = ValhallaRoutingRequestMapper.map(
                request(PROFILE)
        );

        var options =
                (Map<?, ?>) result.get("costing_options");

        var truck =
                (Map<?, ?>) options.get("truck");

        assertFalse(truck.containsKey("hazmat"));

        assertFalse(truck.containsKey("axle_load"));
    }

    @Test
    void rejectsIncompleteVehicleProfile() {

        var profile = new TruckRoutingProfile(
                null,
                null,
                null,
                null,
                null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaRoutingRequestMapper.map(
                        request(profile)
                )
        );
    }

    @Test
    void rejectsUnsupportedDepartureTime() {

        var request = new RoadRoutingRequest(
                List.of(A, B),
                PROFILE,
                Optional.of(
                        Instant.parse(
                                "2026-12-19T23:00:00Z"
                        )
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaRoutingRequestMapper.map(
                        request
                )
        );
    }

    private static RoadRoutingRequest request(

            TruckRoutingProfile profile

    ) {

        return new RoadRoutingRequest(
                List.of(A, B),
                profile,
                Optional.empty()
        );
    }

    private static void assertDecimal(

            String expected,

            Object actual

    ) {

        assertInstanceOf(BigDecimal.class, actual);

        assertEquals(
                0,
                new BigDecimal(expected).compareTo(
                        (BigDecimal) actual
                )
        );
    }
}