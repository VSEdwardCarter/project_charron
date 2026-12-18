package com.charron.api.planning.domain;

import com.charron.api.handling.domain.StopHandlingDurationEstimate;
import com.charron.api.temporal.domain.TemporalServiceWindow;
import com.charron.api.travel.domain.TravelDurationEstimate;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public record TemporalPlanningRequest(

        Instant initialArrivalAt,

        List<Stop> stops,

        List<Optional<TravelDurationEstimate>> transferEstimates

) {

    public TemporalPlanningRequest {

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
                    "Expected one transfer estimate between consecutive stops"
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

            StopHandlingDurationEstimate handlingEstimate

    ) {

        public Stop {

            Objects.requireNonNull(reference);
            Objects.requireNonNull(serviceWindow);
            Objects.requireNonNull(handlingEstimate);

            if (reference.isBlank()) {

                throw new IllegalArgumentException(
                        "Planning stop reference is required"
                );
            }
        }
    }
}