package com.charron.api.travel.domain;

import com.charron.api.common.measurement.DurationRange;

import java.time.Duration;
import java.util.Objects;

public record TravelDurationRangeEstimate(

        DurationRange durationRange,

        TravelDurationEstimate.Source source,

        String basisReference

) {

    public TravelDurationRangeEstimate {

        Objects.requireNonNull(durationRange);
        Objects.requireNonNull(source);
        Objects.requireNonNull(basisReference);

        if (basisReference.isBlank()) {

            throw new IllegalArgumentException(
                    "Travel estimation basis is required"
            );
        }

        basisReference = basisReference.trim();
    }

    public static TravelDurationRangeEstimate operatorProvided(

            Duration duration,

            String basisReference

    ) {

        return operatorProvided(
                DurationRange.exact(duration),
                basisReference
        );
    }

    public static TravelDurationRangeEstimate operatorProvided(

            DurationRange durationRange,

            String basisReference

    ) {

        return new TravelDurationRangeEstimate(

                durationRange,

                TravelDurationEstimate.Source.OPERATOR_PROVIDED,

                basisReference
        );
    }

    public static TravelDurationRangeEstimate fromExactEstimate(

            TravelDurationEstimate estimate,

            String basisReference

    ) {

        Objects.requireNonNull(estimate);

        return new TravelDurationRangeEstimate(

                DurationRange.exact(
                        estimate.duration()
                ),

                estimate.source(),

                basisReference
        );
    }
}