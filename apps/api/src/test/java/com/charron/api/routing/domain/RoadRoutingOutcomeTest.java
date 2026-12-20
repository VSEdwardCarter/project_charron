package com.charron.api.routing.domain;

import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.GeographicCoordinates;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RoadRoutingOutcomeTest {

    private static final GeographicCoordinates A =
            new GeographicCoordinates(39.7392, -104.9903);

    private static final GeographicCoordinates B =
            new GeographicCoordinates(39.7600, -104.9650);

    private static final GeographicCoordinates C =
            new GeographicCoordinates(39.7500, -104.9000);

    private static final GeographicCoordinates D =
            new GeographicCoordinates(39.7294, -104.8214);

    private static final TruckRoutingProfile PROFILE =
            new TruckRoutingProfile(
                    new Weight(18_000_000L),
                    12_000L,
                    2_500L,
                    4_000L,
                    3
            );

    private static final RoadRoutingRequest REQUEST =
            new RoadRoutingRequest(
                    List.of(A, B, C, D),
                    PROFILE,
                    Optional.empty()
            );

    private static final RoutingProvenance PROVENANCE =
            new RoutingProvenance(
                    "valhalla",
                    Optional.of("3.9.3"),
                    Optional.of("colorado-2026-12-19"),
                    Instant.parse("2026-12-19T23:00:00Z")
            );

    private static final List<RoadRouteLeg> LEGS =
            List.of(

                    new RoadRouteLeg(
                            0,
                            4861,
                            Duration.ofMillis(502642),
                            new RoadRouteGeometry(List.of(A, B))
                    ),

                    new RoadRouteLeg(
                            1,
                            6950,
                            Duration.ofMillis(648545),
                            new RoadRouteGeometry(List.of(B, C))
                    ),

                    new RoadRouteLeg(
                            2,
                            16019,
                            Duration.ofMillis(967468),
                            new RoadRouteGeometry(List.of(C, D))
                    )
            );

    @Test
    void preservesProviderReportedRouteTotals() {

        var result = successfulOutcome(LEGS);

        assertEquals(27831, result.distanceMeters());

        assertEquals(
                Duration.ofMillis(2118656),
                result.travelDuration()
        );

        assertEquals(3, result.legs().size());
    }

    @Test
    void preservesIndependentLegTotals() {

        var result = successfulOutcome(LEGS);

        assertEquals(
                27830,
                result.summedLegDistanceMeters()
        );

        assertEquals(
                Duration.ofMillis(2118655),
                result.summedLegTravelDuration()
        );
    }

    @Test
    void preservesRoutingProvenance() {

        var result = successfulOutcome(LEGS);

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
    void preservesProviderLimitations() {

        var result = successfulOutcome(LEGS);

        assertTrue(
                result.limitations().contains(
                        RoadRoutingOutcome.Limitation
                                .NO_LIVE_TRAFFIC
                )
        );
    }

    @Test
    void defensivelyCopiesRouteLegs() {

        var legs = new ArrayList<>(LEGS);

        var result = successfulOutcome(legs);

        legs.clear();

        assertEquals(3, result.legs().size());
    }

    @Test
    void exposesImmutableRouteLegs() {

        var result = successfulOutcome(LEGS);

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.legs().clear()
        );
    }

    @Test
    void rejectsIncorrectLegCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> successfulOutcome(
                        List.of(LEGS.getFirst())
                )
        );
    }

    @Test
    void rejectsIncorrectLegOrdering() {

        assertThrows(
                IllegalArgumentException.class,
                () -> successfulOutcome(
                        List.of(
                                LEGS.get(1),
                                LEGS.get(0),
                                LEGS.get(2)
                        )
                )
        );
    }

    @Test
    void rejectsUndisclosedIncompleteVehicleProfile() {

        var request = incompleteRequest();

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoadRoutingOutcome.Success(
                        request,
                        PROVENANCE,
                        27831,
                        Duration.ofMillis(2118656),
                        LEGS,
                        Set.of()
                )
        );
    }

    @Test
    void acceptsExplicitlyDisclosedIncompleteProfile() {

        var request = incompleteRequest();

        var result = new RoadRoutingOutcome.Success(
                request,
                PROVENANCE,
                27831,
                Duration.ofMillis(2118656),
                LEGS,
                Set.of(
                        RoadRoutingOutcome.Limitation
                                .INCOMPLETE_VEHICLE_CHARACTERISTICS
                )
        );

        assertFalse(
                result.request()
                        .vehicleProfile()
                        .hasCompleteCharacteristics()
        );
    }

    @Test
    void representsCoverageFailure() {

        var result = new RoadRoutingOutcome.Failure(
                REQUEST,
                PROVENANCE,
                RoadRoutingOutcome.FailureReason
                        .OUTSIDE_COVERAGE,
                "Requested location is outside provider coverage"
        );

        assertEquals(
                RoadRoutingOutcome.FailureReason
                        .OUTSIDE_COVERAGE,
                result.reason()
        );

        assertEquals(REQUEST, result.request());
    }

    @Test
    void representsProviderTimeout() {

        var result = new RoadRoutingOutcome.Failure(
                REQUEST,
                PROVENANCE,
                RoadRoutingOutcome.FailureReason
                        .PROVIDER_TIMEOUT,
                "Routing request timed out"
        );

        assertEquals(
                RoadRoutingOutcome.FailureReason
                        .PROVIDER_TIMEOUT,
                result.reason()
        );
    }

    @Test
    void rejectsBlankFailureMessage() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoadRoutingOutcome.Failure(
                        REQUEST,
                        PROVENANCE,
                        RoadRoutingOutcome.FailureReason
                                .NO_ROUTE_FOUND,
                        " "
                )
        );
    }

    private static RoadRoutingOutcome.Success
    successfulOutcome(List<RoadRouteLeg> legs) {

        return new RoadRoutingOutcome.Success(
                REQUEST,
                PROVENANCE,
                27831,
                Duration.ofMillis(2118656),
                legs,
                Set.of(
                        RoadRoutingOutcome.Limitation
                                .NO_LIVE_TRAFFIC
                )
        );
    }

    private static RoadRoutingRequest incompleteRequest() {

        return new RoadRoutingRequest(
                REQUEST.waypoints(),
                new TruckRoutingProfile(
                        null,
                        null,
                        null,
                        null,
                        null
                ),
                Optional.empty()
        );
    }
}