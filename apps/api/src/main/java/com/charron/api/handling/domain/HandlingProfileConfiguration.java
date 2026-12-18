package com.charron.api.handling.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record HandlingProfileConfiguration(

        UUID organizationId,

        Optional<UUID> locationId,

        Map<Activity, DurationRange> durations

) {

    public HandlingProfileConfiguration {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(locationId);

        durations = Map.copyOf(
                Objects.requireNonNull(durations)
        );

        for (DurationRange range : durations.values()) {

            validatePrecision(range);
        }
    }

    public static HandlingProfileConfiguration
    organizationDefault(

            UUID organizationId,

            Map<Activity, DurationRange> durations

    ) {

        return new HandlingProfileConfiguration(

                organizationId,

                Optional.empty(),

                durations
        );
    }

    public static HandlingProfileConfiguration
    locationOverride(

            UUID organizationId,

            UUID locationId,

            Map<Activity, DurationRange> durations

    ) {

        return new HandlingProfileConfiguration(

                organizationId,

                Optional.of(
                        Objects.requireNonNull(locationId)
                ),

                durations
        );
    }

    public static HandlingProfileConfiguration unconfigured(

            UUID organizationId,

            Optional<UUID> locationId

    ) {

        return new HandlingProfileConfiguration(

                organizationId,

                locationId,

                Map.of()
        );
    }

    public boolean isOrganizationDefault() {

        return locationId.isEmpty();
    }

    public boolean isLocationOverride() {

        return locationId.isPresent();
    }

    public boolean hasConfiguredDurations() {

        return !durations.isEmpty();
    }

    public Optional<DurationRange> durationFor(
            Activity activity
    ) {

        Objects.requireNonNull(activity);

        return Optional.ofNullable(
                durations.get(activity)
        );
    }

    // ========================================================
    // Persistence precision
    // ========================================================

    private static void validatePrecision(
            DurationRange range
    ) {

        if (range.minimum().getNano() != 0

                || range.maximum().getNano() != 0) {

            throw new IllegalArgumentException(

                    "Configured handling durations "
                            + "must use whole-second precision"
            );
        }
    }
}