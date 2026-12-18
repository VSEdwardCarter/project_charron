package com.charron.api.handling.domain;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record HandlingProfileSnapshot(

        Optional<UUID> profileId,

        HandlingProfileConfiguration configuration,

        long profileRevision

) {

    public HandlingProfileSnapshot {

        Objects.requireNonNull(profileId);

        Objects.requireNonNull(configuration);

        if (profileRevision < 0L) {

            throw new IllegalArgumentException(
                    "Profile revision cannot be negative"
            );
        }

        if (profileRevision == 0L) {

            if (profileId.isPresent()) {

                throw new IllegalArgumentException(
                        "An unsaved profile cannot have "
                                + "a persisted identity"
                );
            }

            if (configuration.hasConfiguredDurations()) {

                throw new IllegalArgumentException(
                        "An unsaved profile cannot contain "
                                + "configured durations"
                );
            }

        } else if (profileId.isEmpty()) {

            throw new IllegalArgumentException(
                    "A persisted profile requires an identity"
            );
        }
    }

    public static HandlingProfileSnapshot unconfigured(

            UUID organizationId,

            Optional<UUID> locationId

    ) {

        return new HandlingProfileSnapshot(

                Optional.empty(),

                HandlingProfileConfiguration.unconfigured(

                        organizationId,

                        locationId
                ),

                0L
        );
    }

    public boolean isPersisted() {

        return profileRevision > 0L;
    }

    public Optional<String> basisReference() {

        return profileId.map(

                id -> "handling-profile:"

                        + id

                        + ":revision:"

                        + profileRevision
        );
    }

    // ========================================================
    // Conversion to planning estimates
    // ========================================================

    public HandlingDurationProfile toHandlingDurationProfile() {

        if (!configuration.hasConfiguredDurations()) {

            return HandlingDurationProfile.empty();
        }

        String basis =
                basisReference().orElseThrow();

        Map<Activity, HandlingDurationRangeEstimate> estimates =
                new EnumMap<>(Activity.class);

        configuration.durations().forEach(

                (activity, durationRange) ->

                        estimates.put(

                                activity,

                                HandlingDurationRangeEstimate
                                        .organizationProvided(

                                                durationRange,

                                                basis
                                        )
                        )
        );

        return new HandlingDurationProfile(estimates);
    }
}