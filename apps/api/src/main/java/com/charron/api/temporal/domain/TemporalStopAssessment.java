package com.charron.api.temporal.domain;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public record TemporalStopAssessment(

        TemporalStop stop,

        Instant arrivalAt

) {

    public TemporalStopAssessment {

        Objects.requireNonNull(
                stop,
                "Temporal stop is required"
        );

        Objects.requireNonNull(
                arrivalAt,
                "Arrival timestamp is required"
        );

        try {

            stop.serviceWindow()
                    .earliestStartAtOrAfter(arrivalAt)
                    .plus(stop.serviceDuration());

        } catch (DateTimeException | ArithmeticException failure) {

            throw new IllegalArgumentException(
                    "Service completion exceeds supported timestamp range",
                    failure
            );
        }
    }

    public Instant serviceStartAt() {

        return stop.serviceWindow()
                .earliestStartAtOrAfter(arrivalAt);
    }

    public Instant serviceCompletionAt() {

        return serviceStartAt()
                .plus(stop.serviceDuration());
    }

    public Duration waitingDuration() {

        return Duration.between(
                arrivalAt,
                serviceStartAt()
        );
    }

    public Duration serviceDuration() {

        return stop.serviceDuration();
    }

    public Optional<Duration> deadlineSlack() {

        return stop.serviceWindow()
                .latestServiceCompletion()
                .map(deadline ->
                        Duration.between(
                                serviceCompletionAt(),
                                deadline
                        )
                );
    }

    public Duration latenessDuration() {

        return deadlineSlack()

                .filter(Duration::isNegative)

                .map(Duration::negated)

                .orElse(Duration.ZERO);
    }

    public boolean satisfiesServiceWindow() {

        return stop.serviceWindow()
                .isCompletionWithinWindow(
                        serviceCompletionAt()
                );
    }
}