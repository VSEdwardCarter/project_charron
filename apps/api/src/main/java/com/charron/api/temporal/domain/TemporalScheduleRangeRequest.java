package com.charron.api.temporal.domain;

import com.charron.api.common.measurement.DurationRange;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record TemporalScheduleRangeRequest(

        Instant initialArrivalAt,

        List<Stop> stops,

        List<DurationRange> transferDurations

) {

    public TemporalScheduleRangeRequest {

        Objects.requireNonNull(initialArrivalAt);

        stops = List.copyOf(
                Objects.requireNonNull(stops)
        );

        transferDurations = List.copyOf(
                Objects.requireNonNull(transferDurations)
        );

        if (stops.isEmpty()) {

            throw new IllegalArgumentException(
                    "Schedule requires at least one stop"
            );
        }

        if (transferDurations.size() != stops.size() - 1) {

            throw new IllegalArgumentException(
                    "Expected one transfer duration between consecutive stops"
            );
        }

        Set<String> references = new HashSet<>();

        for (Stop stop : stops) {

            if (!references.add(stop.reference())) {

                throw new IllegalArgumentException(
                        "Duplicate stop reference: "
                                + stop.reference()
                );
            }
        }
    }

    public record Stop(

            String reference,

            TemporalServiceWindow serviceWindow,

            DurationRange serviceDuration

    ) {

        public Stop {

            Objects.requireNonNull(reference);
            Objects.requireNonNull(serviceWindow);
            Objects.requireNonNull(serviceDuration);

            if (reference.isBlank()) {

                throw new IllegalArgumentException(
                        "Stop reference is required"
                );
            }
        }
    }

    // ========================================================
    // Minimum-duration scenario
    // ========================================================

    public TemporalScheduleRequest minimumSchedule() {

        return new TemporalScheduleRequest(

                initialArrivalAt,

                stops.stream()
                        .map(stop -> new TemporalStop(
                                stop.reference(),
                                stop.serviceWindow(),
                                stop.serviceDuration().minimum()
                        ))
                        .toList(),

                transferDurations.stream()
                        .map(DurationRange::minimum)
                        .toList()
        );
    }

    // ========================================================
    // Maximum-duration scenario
    // ========================================================

    public TemporalScheduleRequest maximumSchedule() {

        return new TemporalScheduleRequest(

                initialArrivalAt,

                stops.stream()
                        .map(stop -> new TemporalStop(
                                stop.reference(),
                                stop.serviceWindow(),
                                stop.serviceDuration().maximum()
                        ))
                        .toList(),

                transferDurations.stream()
                        .map(DurationRange::maximum)
                        .toList()
        );
    }
}