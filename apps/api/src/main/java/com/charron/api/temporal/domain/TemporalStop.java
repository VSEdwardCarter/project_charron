package com.charron.api.temporal.domain;

import java.time.Duration;
import java.util.Objects;

public record TemporalStop(

        String reference,

        TemporalServiceWindow serviceWindow,

        Duration serviceDuration

) {

    public TemporalStop {

        Objects.requireNonNull(
                reference,
                "Temporal stop reference is required"
        );

        if (reference.isBlank()) {

            throw new IllegalArgumentException(
                    "Temporal stop reference cannot be blank"
            );
        }

        Objects.requireNonNull(
                serviceWindow,
                "Temporal service window is required"
        );

        Objects.requireNonNull(
                serviceDuration,
                "Service duration is required"
        );

        if (serviceDuration.isNegative()) {

            throw new IllegalArgumentException(
                    "Service duration cannot be negative"
            );
        }
    }
}