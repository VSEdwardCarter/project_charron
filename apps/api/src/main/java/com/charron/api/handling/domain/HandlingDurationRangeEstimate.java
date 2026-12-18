package com.charron.api.handling.domain;

import com.charron.api.common.measurement.DurationRange;

import java.time.Duration;
import java.util.Objects;

public record HandlingDurationRangeEstimate(

        DurationRange durationRange,

        Source source,

        String basisReference

) {

    public enum Source {

        ORGANIZATION_PROVIDED,

        CHARRON_ESTIMATED,

        HISTORICALLY_DERIVED
    }

    public HandlingDurationRangeEstimate {

        Objects.requireNonNull(durationRange);
        Objects.requireNonNull(source);
        Objects.requireNonNull(basisReference);

        if (basisReference.isBlank()) {

            throw new IllegalArgumentException(
                    "Estimation basis reference is required"
            );
        }

        basisReference = basisReference.trim();
    }

    public static HandlingDurationRangeEstimate
    organizationProvided(

            Duration duration,

            String basisReference

    ) {

        return new HandlingDurationRangeEstimate(
                DurationRange.exact(duration),
                Source.ORGANIZATION_PROVIDED,
                basisReference
        );
    }

    public static HandlingDurationRangeEstimate
    organizationProvided(

            DurationRange durationRange,

            String basisReference

    ) {

        return new HandlingDurationRangeEstimate(
                durationRange,
                Source.ORGANIZATION_PROVIDED,
                basisReference
        );
    }
}