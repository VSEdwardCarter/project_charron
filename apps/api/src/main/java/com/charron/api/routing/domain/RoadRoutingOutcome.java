package com.charron.api.routing.domain;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public sealed interface RoadRoutingOutcome

        permits RoadRoutingOutcome.Success,
        RoadRoutingOutcome.Failure {

    RoadRoutingRequest request();

    RoutingProvenance provenance();

    enum FailureReason {

        INVALID_REQUEST,

        REQUEST_LIMIT_EXCEEDED,

        CAPACITY_EXCEEDED,

        INCOMPLETE_VEHICLE_PROFILE,

        UNSUPPORTED_REQUEST,

        OUTSIDE_COVERAGE,

        NO_ROUTE_FOUND,

        PROVIDER_REJECTED_REQUEST,

        PROVIDER_UNAVAILABLE,

        PROVIDER_TIMEOUT,

        INVALID_PROVIDER_RESPONSE
    }

    enum Limitation {

        INCOMPLETE_VEHICLE_CHARACTERISTICS,

        PROVIDER_VEHICLE_DEFAULTS,

        REGIONAL_GRAPH_COVERAGE,

        INCOMPLETE_ADMINISTRATIVE_DATA,

        NO_LIVE_TRAFFIC,

        NO_ELEVATION_DATA,

        PARTIAL_CONDITIONAL_RESTRICTIONS
    }

    record Success(

            RoadRoutingRequest request,

            RoutingProvenance provenance,

            long distanceMeters,

            Duration travelDuration,

            List<RoadRouteLeg> legs,

            Set<Limitation> limitations

    ) implements RoadRoutingOutcome {

        public Success {

            Objects.requireNonNull(request);

            Objects.requireNonNull(provenance);

            Objects.requireNonNull(travelDuration);

            if (distanceMeters < 0) {

                throw new IllegalArgumentException(
                        "Route distance cannot be negative"
                );
            }

            if (travelDuration.isNegative()) {

                throw new IllegalArgumentException(
                        "Route duration cannot be negative"
                );
            }

            legs = List.copyOf(
                    Objects.requireNonNull(legs)
            );

            limitations = Set.copyOf(
                    Objects.requireNonNull(limitations)
            );

            if (legs.size()
                    != request.expectedLegCount()) {

                throw new IllegalArgumentException(
                        "Route leg count does not match request"
                );
            }

            for (int index = 0; index < legs.size(); index++) {

                if (legs.get(index).legIndex() != index) {

                    throw new IllegalArgumentException(
                            "Route legs must be ordered "
                                    + "and sequentially indexed"
                    );
                }
            }

            if (!request.vehicleProfile()
                    .hasCompleteCharacteristics()
                    && !limitations.contains(
                    Limitation
                            .INCOMPLETE_VEHICLE_CHARACTERISTICS
            )) {

                throw new IllegalArgumentException(
                        "Incomplete vehicle characteristics "
                                + "must be disclosed"
                );
            }
        }

        public long summedLegDistanceMeters() {

            long total = 0;

            for (var leg : legs) {

                total = Math.addExact(
                        total,
                        leg.distanceMeters()
                );
            }

            return total;
        }

        public Duration summedLegTravelDuration() {

            Duration total = Duration.ZERO;

            for (var leg : legs) {

                total = total.plus(
                        leg.travelDuration()
                );
            }

            return total;
        }
    }

    record Failure(

            RoadRoutingRequest request,

            RoutingProvenance provenance,

            FailureReason reason,

            String message

    ) implements RoadRoutingOutcome {

        public Failure {

            Objects.requireNonNull(request);

            Objects.requireNonNull(provenance);

            Objects.requireNonNull(reason);

            Objects.requireNonNull(message);

            if (message.isBlank()) {

                throw new IllegalArgumentException(
                        "Routing failure message is required"
                );
            }

            message = message.trim();
        }
    }
}