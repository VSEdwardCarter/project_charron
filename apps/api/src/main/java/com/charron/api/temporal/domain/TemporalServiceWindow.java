package com.charron.api.temporal.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public record TemporalServiceWindow(

        Instant earliestServiceStart,

        Optional<Instant> latestServiceCompletion

) {

    public TemporalServiceWindow {

        Objects.requireNonNull(
                earliestServiceStart,
                "Earliest service start is required"
        );

        Objects.requireNonNull(
                latestServiceCompletion,
                "Latest service completion optional is required"
        );

        latestServiceCompletion.ifPresent(deadline -> {

            if (deadline.isBefore(earliestServiceStart)) {

                throw new IllegalArgumentException(
                        "Service completion deadline cannot "
                                + "precede earliest service start"
                );
            }
        });
    }

    public static TemporalServiceWindow startingAt(
            Instant earliestServiceStart
    ) {

        return new TemporalServiceWindow(

                earliestServiceStart,

                Optional.empty()
        );
    }

    public static TemporalServiceWindow between(

            Instant earliestServiceStart,

            Instant latestServiceCompletion

    ) {

        return new TemporalServiceWindow(

                earliestServiceStart,

                Optional.of(
                        Objects.requireNonNull(
                                latestServiceCompletion,
                                "Latest service completion is required"
                        )
                )
        );
    }

    public Instant earliestStartAtOrAfter(
            Instant arrival
    ) {

        Objects.requireNonNull(
                arrival,
                "Arrival timestamp is required"
        );

        return arrival.isBefore(earliestServiceStart)
                ? earliestServiceStart
                : arrival;
    }

    public boolean isCompletionWithinWindow(
            Instant completion
    ) {

        Objects.requireNonNull(
                completion,
                "Service completion timestamp is required"
        );

        if (completion.isBefore(earliestServiceStart)) {

            return false;
        }

        return latestServiceCompletion
                .map(deadline ->
                        !completion.isAfter(deadline)
                )
                .orElse(true);
    }
}