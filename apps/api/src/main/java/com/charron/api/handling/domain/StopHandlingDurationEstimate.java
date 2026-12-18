package com.charron.api.handling.domain;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public record StopHandlingDurationEstimate(

        Optional<Duration> locationProcessingDuration,

        Optional<Duration> unloadingDuration,

        Optional<Duration> loadReconfigurationDuration,

        Optional<Duration> loadingDuration

) {

    public enum Activity {

        LOCATION_PROCESSING,

        UNLOADING,

        LOAD_RECONFIGURATION,

        LOADING
    }

    public StopHandlingDurationEstimate {

        validateDuration(

                locationProcessingDuration,

                "Location processing"
        );

        validateDuration(

                unloadingDuration,

                "Unloading"
        );

        validateDuration(

                loadReconfigurationDuration,

                "Load reconfiguration"
        );

        validateDuration(

                loadingDuration,

                "Loading"
        );
    }

    // ========================================================
    // Estimate completeness
    // ========================================================

    public List<Activity> missingActivities() {

        List<Activity> missing = new ArrayList<>();

        if (locationProcessingDuration.isEmpty()) {

            missing.add(Activity.LOCATION_PROCESSING);
        }

        if (unloadingDuration.isEmpty()) {

            missing.add(Activity.UNLOADING);
        }

        if (loadReconfigurationDuration.isEmpty()) {

            missing.add(Activity.LOAD_RECONFIGURATION);
        }

        if (loadingDuration.isEmpty()) {

            missing.add(Activity.LOADING);
        }

        return List.copyOf(missing);
    }

    public boolean isComplete() {

        return missingActivities().isEmpty();
    }

    // ========================================================
    // Aggregate service duration
    // ========================================================

    public Optional<Duration> totalServiceDuration() {

        if (!isComplete()) {

            return Optional.empty();
        }

        return Optional.of(

                locationProcessingDuration.orElseThrow()

                        .plus(unloadingDuration.orElseThrow())

                        .plus(loadReconfigurationDuration.orElseThrow())

                        .plus(loadingDuration.orElseThrow())
        );
    }

    public Duration knownServiceDuration() {

        return locationProcessingDuration
                .orElse(Duration.ZERO)

                .plus(
                        unloadingDuration.orElse(Duration.ZERO)
                )

                .plus(
                        loadReconfigurationDuration.orElse(Duration.ZERO)
                )

                .plus(
                        loadingDuration.orElse(Duration.ZERO)
                );
    }

    // ========================================================
    // Validation
    // ========================================================

    private static void validateDuration(

            Optional<Duration> duration,

            String activity

    ) {

        Objects.requireNonNull(

                duration,

                activity + " duration optional is required"
        );

        duration.ifPresent(value -> {

            if (value.isNegative()) {

                throw new IllegalArgumentException(

                        activity + " duration cannot be negative"
                );
            }
        });
    }
}