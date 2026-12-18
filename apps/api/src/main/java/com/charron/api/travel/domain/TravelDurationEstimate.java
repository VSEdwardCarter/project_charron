package com.charron.api.travel.domain;

import java.time.Duration;
import java.util.Objects;

public record TravelDurationEstimate(

        Duration duration,

        Source source

) {

    public enum Source {

        OPERATOR_PROVIDED,

        GEOGRAPHIC_APPROXIMATION,

        ROUTING_ESTIMATE,

        HISTORICAL_ESTIMATE
    }

    public TravelDurationEstimate {

        Objects.requireNonNull(

                duration,

                "Travel duration is required"
        );

        Objects.requireNonNull(

                source,

                "Travel duration estimation source is required"
        );

        if (duration.isNegative()) {

            throw new IllegalArgumentException(

                    "Travel duration cannot be negative"
            );
        }
    }

    public static TravelDurationEstimate operatorProvided(
            Duration duration
    ) {

        return new TravelDurationEstimate(

                duration,

                Source.OPERATOR_PROVIDED
        );
    }
}