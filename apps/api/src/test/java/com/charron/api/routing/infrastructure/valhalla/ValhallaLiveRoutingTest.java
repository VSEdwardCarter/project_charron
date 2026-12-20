package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.TruckRoutingProfile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import org.springframework.boot.test.context.runner
        .ApplicationContextRunner;

import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(
        named = "VALHALLA_LIVE_TEST_URL",
        matches = ".+"
)
class ValhallaLiveRoutingTest {

    private static final String PREFIX =
            "charron.routing.valhalla.";

    @Test
    void calculatesColoradoRouteThroughSpringConfiguredProvider() {

        String endpoint = System.getenv(
                "VALHALLA_LIVE_TEST_URL"
        );

        new ApplicationContextRunner()

                .withUserConfiguration(
                        ValhallaRoutingConfig.class
                )

                .withBean(
                        JsonMapper.class,
                        () -> JsonMapper.builder().build()
                )

                .withPropertyValues(

                        PREFIX + "enabled=true",

                        PREFIX + "endpoint=" + endpoint,

                        PREFIX + "provider.version="
                                + "3.9.3-266e7d5da",

                        PREFIX + "dataset.reference="
                                + "colorado-2026-12-19",

                        PREFIX + "coverage.bounds="
                                + "36.8,-109.2,41.2,-101.8",

                        PREFIX + "limitations="
                                + "REGIONAL_GRAPH_COVERAGE,"
                                + "INCOMPLETE_ADMINISTRATIVE_DATA,"
                                + "NO_LIVE_TRAFFIC,"
                                + "NO_ELEVATION_DATA,"
                                + "PARTIAL_CONDITIONAL_RESTRICTIONS"
                )

                .run(context -> {

                    assertNull(
                            context.getStartupFailure()
                    );

                    var provider = context.getBean(
                            RoadRoutingProvider.class
                    );

                    var request = new RoadRoutingRequest(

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

                    var outcome = provider.route(request);

                    var success = assertInstanceOf(

                            RoadRoutingOutcome.Success.class,

                            outcome,

                            outcome.toString()
                    );

                    assertEquals(
                            27831,
                            success.distanceMeters()
                    );

                    assertEquals(
                            Duration.ofMillis(2124430),
                            success.travelDuration()
                    );

                    assertEquals(
                            3,
                            success.legs().size()
                    );

                    assertTrue(

                            success.limitations().contains(

                                    RoadRoutingOutcome.Limitation
                                            .PROVIDER_VEHICLE_DEFAULTS
                            )
                    );

                    for (var leg : success.legs()) {

                        assertTrue(

                                leg.geometry()
                                        .coordinateCount() > 2
                        );
                    }

                    var outsideRequest =
                            new RoadRoutingRequest(

                                    List.of(
                                            request.origin(),

                                            new GeographicCoordinates(
                                                    40.6639,
                                                    -74.2107
                                            )
                                    ),

                                    request.vehicleProfile(),

                                    Optional.empty()
                            );

                    var outsideOutcome = assertInstanceOf(

                            RoadRoutingOutcome.Failure.class,

                            provider.route(outsideRequest)
                    );

                    assertEquals(

                            RoadRoutingOutcome.FailureReason
                                    .OUTSIDE_COVERAGE,

                            outsideOutcome.reason()
                    );

                    System.out.println(
                            "CHARRON live routing validated"
                    );

                    System.out.println(
                            "Regional coverage guard validated"
                    );

                    System.out.println(
                            "Distance meters: "
                                    + success.distanceMeters()
                    );

                    System.out.println(
                            "Duration: "
                                    + success.travelDuration()
                    );

                    System.out.println(
                            "Route legs: "
                                    + success.legs().size()
                    );
                });
    }
}