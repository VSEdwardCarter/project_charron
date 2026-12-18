package com.charron.api.temporal.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record TemporalScheduleRequest(

        Instant initialArrivalAt,

        List<TemporalStop> stops,

        List<Duration> transferDurations

) {

    public TemporalScheduleRequest {

        Objects.requireNonNull(
                initialArrivalAt,
                "Initial arrival timestamp is required"
        );

        stops = List.copyOf(
                Objects.requireNonNull(
                        stops,
                        "Temporal stops are required"
                )
        );

        transferDurations = List.copyOf(
                Objects.requireNonNull(
                        transferDurations,
                        "Transfer durations are required"
                )
        );

        if (stops.isEmpty()) {

            throw new IllegalArgumentException(
                    "A temporal schedule requires at least one stop"
            );
        }

        if (transferDurations.size() != stops.size() - 1) {

            throw new IllegalArgumentException(
                    "A transfer duration is required "
                            + "between each consecutive pair of stops"
            );
        }

        Set<String> references = new HashSet<>();

        for (TemporalStop stop : stops) {

            if (!references.add(stop.reference())) {

                throw new IllegalArgumentException(
                        "Duplicate temporal stop reference: "
                                + stop.reference()
                );
            }
        }

        for (Duration transferDuration : transferDurations) {

            if (transferDuration.isNegative()) {

                throw new IllegalArgumentException(
                        "Transfer duration cannot be negative"
                );
            }
        }
    }
}