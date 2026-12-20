package com.charron.api.routing.application;

import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.RoutingCoverageBounds;
import com.charron.api.routing.domain.RoutingProvenance;
import com.charron.api.routing.domain.TruckRoutingProfile;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class GuardedRoadRoutingProviderTest {

    private static final GeographicCoordinates DENVER =
            new GeographicCoordinates(
                    39.7392,
                    -104.9903
            );

    private static final GeographicCoordinates AURORA =
            new GeographicCoordinates(
                    39.7294,
                    -104.8214
            );

    private static final GeographicCoordinates BOULDER =
            new GeographicCoordinates(
                    40.0150,
                    -105.2705
            );

    private static final GeographicCoordinates NEW_JERSEY =
            new GeographicCoordinates(
                    40.6639,
                    -74.2107
            );

    private static final TruckRoutingProfile PROFILE =
            new TruckRoutingProfile(

                    new Weight(18_000_000L),

                    12_000L,

                    2_500L,

                    4_000L,

                    3
            );

    private static final RoutingCoverageBounds COLORADO =
            new RoutingCoverageBounds(
                    36.8,
                    -109.2,
                    41.2,
                    -101.8
            );

    private static final RoutingProvenance PROVENANCE =
            new RoutingProvenance(

                    "valhalla",

                    Optional.of("3.9.3"),

                    Optional.of("colorado-test"),

                    Instant.parse("2026-12-19T23:00:00Z")
            );

    @Test
    void delegatesRequestsWithinCoverage() {

        var count = new AtomicInteger();

        var request = request(
                DENVER,
                AURORA
        );

        var expected = providerFailure(request);

        var provider = guarded(

                ignored -> {

                    count.incrementAndGet();

                    return expected;
                },

                16,

                2
        );

        assertSame(
                expected,
                provider.route(request)
        );

        assertEquals(1, count.get());
    }

    @Test
    void rejectsOutsideCoverageWithoutDelegation() {

        var count = new AtomicInteger();

        var provider = guarded(

                request -> {

                    count.incrementAndGet();

                    return providerFailure(request);
                },

                16,

                2
        );

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .OUTSIDE_COVERAGE,

                provider.route(
                        request(DENVER, NEW_JERSEY)
                )
        );

        assertEquals(0, count.get());
    }

    @Test
    void rejectsIntermediateWaypointOutsideCoverage() {

        var provider = guarded(

                GuardedRoadRoutingProviderTest
                        ::providerFailure,

                16,

                2
        );

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .OUTSIDE_COVERAGE,

                provider.route(
                        request(
                                DENVER,
                                NEW_JERSEY,
                                AURORA
                        )
                )
        );
    }

    @Test
    void rejectsRequestsExceedingWaypointLimit() {

        var count = new AtomicInteger();

        var provider = guarded(

                request -> {

                    count.incrementAndGet();

                    return providerFailure(request);
                },

                2,

                2
        );

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .REQUEST_LIMIT_EXCEEDED,

                provider.route(
                        request(
                                DENVER,
                                BOULDER,
                                AURORA
                        )
                )
        );

        assertEquals(0, count.get());
    }

    @Test
    void rejectsRequestsWhenConcurrentCapacityIsReached()
            throws Exception {

        var entered = new CountDownLatch(1);

        var release = new CountDownLatch(1);

        var provider = guarded(

                request -> {

                    entered.countDown();

                    try {

                        if (!release.await(
                                5,
                                TimeUnit.SECONDS
                        )) {

                            throw new IllegalStateException(
                                    "Test request was not released"
                            );
                        }

                    } catch (InterruptedException failure) {

                        Thread.currentThread().interrupt();

                        throw new IllegalStateException(failure);
                    }

                    return providerFailure(request);
                },

                16,

                1
        );

        var executor =
                Executors.newSingleThreadExecutor();

        try {

            var first = executor.submit(

                    () -> provider.route(
                            request(DENVER, AURORA)
                    )
            );

            assertTrue(
                    entered.await(2, TimeUnit.SECONDS)
            );

            assertFailure(

                    RoadRoutingOutcome.FailureReason
                            .CAPACITY_EXCEEDED,

                    provider.route(
                            request(DENVER, BOULDER)
                    )
            );

            release.countDown();

            assertNotNull(
                    first.get(2, TimeUnit.SECONDS)
            );

        } finally {

            release.countDown();

            executor.shutdownNow();
        }
    }

    @Test
    void releasesCapacityWhenProviderThrows() {

        var count = new AtomicInteger();

        var provider = guarded(

                request -> {

                    if (count.incrementAndGet() == 1) {

                        throw new IllegalStateException(
                                "Unexpected provider failure"
                        );
                    }

                    return providerFailure(request);
                },

                16,

                1
        );

        var request = request(DENVER, AURORA);

        assertThrows(

                IllegalStateException.class,

                () -> provider.route(request)
        );

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .NO_ROUTE_FOUND,

                provider.route(request)
        );

        assertEquals(2, count.get());
    }

    @Test
    void rejectsInvalidWaypointLimit() {

        assertThrows(

                IllegalArgumentException.class,

                () -> guarded(

                        GuardedRoadRoutingProviderTest
                                ::providerFailure,

                        1,

                        2
                )
        );
    }

    @Test
    void rejectsInvalidConcurrentRequestLimit() {

        assertThrows(

                IllegalArgumentException.class,

                () -> guarded(

                        GuardedRoadRoutingProviderTest
                                ::providerFailure,

                        16,

                        0
                )
        );
    }

    private static GuardedRoadRoutingProvider guarded(

            RoadRoutingProvider delegate,

            int maximumWaypoints,

            int maximumConcurrentRequests

    ) {

        return new GuardedRoadRoutingProvider(

                delegate,

                Optional.of(COLORADO),

                maximumWaypoints,

                maximumConcurrentRequests,

                () -> PROVENANCE
        );
    }

    private static RoadRoutingRequest request(

            GeographicCoordinates... coordinates

    ) {

        return new RoadRoutingRequest(

                List.of(coordinates),

                PROFILE,

                Optional.empty()
        );
    }

    private static RoadRoutingOutcome.Failure providerFailure(

            RoadRoutingRequest request

    ) {

        return new RoadRoutingOutcome.Failure(

                request,

                PROVENANCE,

                RoadRoutingOutcome.FailureReason
                        .NO_ROUTE_FOUND,

                "Test provider outcome"
        );
    }

    private static void assertFailure(

            RoadRoutingOutcome.FailureReason reason,

            RoadRoutingOutcome outcome

    ) {

        var failure = assertInstanceOf(

                RoadRoutingOutcome.Failure.class,

                outcome
        );

        assertEquals(reason, failure.reason());
    }
}