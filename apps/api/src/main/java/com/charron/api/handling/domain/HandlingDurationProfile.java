package com.charron.api.handling.domain;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public record HandlingDurationProfile(

        Map<Activity, HandlingDurationRangeEstimate> estimates

) {

    public HandlingDurationProfile {

        estimates = Map.copyOf(
                Objects.requireNonNull(estimates)
        );
    }

    public static HandlingDurationProfile empty() {

        return new HandlingDurationProfile(
                Map.of()
        );
    }

    public Optional<HandlingDurationRangeEstimate> estimateFor(
            Activity activity
    ) {

        Objects.requireNonNull(activity);

        return Optional.ofNullable(
                estimates.get(activity)
        );
    }

    public boolean isEmpty() {

        return estimates.isEmpty();
    }
}