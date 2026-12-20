package com.charron.api.routing.application;

import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.RoutingCoverageBounds;
import com.charron.api.routing.domain.RoutingProvenance;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

public final class GuardedRoadRoutingProvider
        implements RoadRoutingProvider {

    private final RoadRoutingProvider delegate;

    private final Optional<RoutingCoverageBounds> coverageBounds;

    private final int maximumWaypoints;

    private final Semaphore concurrentRequests;

    private final Supplier<RoutingProvenance> provenanceSupplier;

    public GuardedRoadRoutingProvider(

            RoadRoutingProvider delegate,

            Optional<RoutingCoverageBounds> coverageBounds,

            int maximumWaypoints,

            int maximumConcurrentRequests,

            Supplier<RoutingProvenance> provenanceSupplier

    ) {

        this.delegate = Objects.requireNonNull(delegate);

        this.coverageBounds = Objects.requireNonNull(
                coverageBounds
        );

        if (maximumWaypoints < 2) {

            throw new IllegalArgumentException(
                    "Maximum waypoints must be at least two"
            );
        }

        if (maximumConcurrentRequests < 1) {

            throw new IllegalArgumentException(
                    "Maximum concurrent requests must be positive"
            );
        }

        this.maximumWaypoints = maximumWaypoints;

        this.concurrentRequests = new Semaphore(
                maximumConcurrentRequests
        );

        this.provenanceSupplier = Objects.requireNonNull(
                provenanceSupplier
        );
    }

    @Override
    public RoadRoutingOutcome route(

            RoadRoutingRequest request

    ) {

        Objects.requireNonNull(request);

        if (request.waypoints().size()
                > maximumWaypoints) {

            return failure(

                    request,

                    RoadRoutingOutcome.FailureReason
                            .REQUEST_LIMIT_EXCEEDED,

                    "Routing request exceeds the configured "
                            + "maximum of "
                            + maximumWaypoints
                            + " waypoints"
            );
        }

        if (coverageBounds.isPresent()) {

            var bounds = coverageBounds.get();

            for (int index = 0;
                 index < request.waypoints().size();
                 index++) {

                if (!bounds.contains(
                        request.waypoints().get(index)
                )) {

                    return failure(

                            request,

                            RoadRoutingOutcome.FailureReason
                                    .OUTSIDE_COVERAGE,

                            "Waypoint "
                                    + index
                                    + " is outside the configured "
                                    + "routing coverage envelope"
                    );
                }
            }
        }

        if (!concurrentRequests.tryAcquire()) {

            return failure(

                    request,

                    RoadRoutingOutcome.FailureReason
                            .CAPACITY_EXCEEDED,

                    "Routing provider concurrent request "
                            + "capacity has been reached"
            );
        }

        try {

            return delegate.route(request);

        } finally {

            concurrentRequests.release();
        }
    }

    private RoadRoutingOutcome.Failure failure(

            RoadRoutingRequest request,

            RoadRoutingOutcome.FailureReason reason,

            String message

    ) {

        return new RoadRoutingOutcome.Failure(

                request,

                provenanceSupplier.get(),

                reason,

                message
        );
    }
}