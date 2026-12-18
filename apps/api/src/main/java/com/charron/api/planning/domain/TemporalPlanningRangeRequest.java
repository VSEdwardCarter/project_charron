package com.charron.api.planning.domain;

import com.charron.api.handling.domain.StopHandlingRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.temporal.domain.TemporalServiceWindow;

import com.charron.api.travel.domain.TravelDurationRangeEstimate;

import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public record TemporalPlanningRangeRequest(

        Instant initialArrivalAt,

        List<Stop> stops,

        List<Optional<TravelDurationRangeEstimate>>
        transferEstimates

) {

    public TemporalPlanningRangeRequest {

        Objects.requireNonNull(initialArrivalAt);

        stops = List.copyOf(
                Objects.requireNonNull(stops)
        );

        transferEstimates = List.copyOf(
                Objects.requireNonNull(transferEstimates)
        );

        if (stops.isEmpty()) {

            throw new IllegalArgumentException(
                    "Planning requires at least one stop"
            );
        }

        if (transferEstimates.size() != stops.size() - 1) {

            throw new IllegalArgumentException(
                    "Expected one transfer estimate "
                            + "between consecutive stops"
            );
        }

        Set<String> references = new HashSet<>();

        for (Stop stop : stops) {

            if (!references.add(stop.reference())) {

                throw new IllegalArgumentException(
                        "Duplicate planning stop reference: "
                                + stop.reference()
                );
            }
        }
    }

    public record Stop(

            String reference,

            TemporalServiceWindow serviceWindow,

            StopHandlingRangeEstimate handlingEstimate,

            Set<Activity> undeterminedActivities

    ) {

        public Stop {

            Objects.requireNonNull(reference);
            Objects.requireNonNull(serviceWindow);
            Objects.requireNonNull(handlingEstimate);

            undeterminedActivities = Set.copyOf(
                    Objects.requireNonNull(
                            undeterminedActivities
                    )
            );

            if (reference.isBlank()) {

                throw new IllegalArgumentException(
                        "Planning stop reference is required"
                );
            }

            if (!Collections.disjoint(

                    handlingEstimate.requiredActivities(),

                    undeterminedActivities

            )) {

                throw new IllegalArgumentException(
                        "An activity cannot be both required "
                                + "and undetermined"
                );
            }
        }
    }
}