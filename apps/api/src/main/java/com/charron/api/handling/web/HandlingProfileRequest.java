package com.charron.api.handling.web;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingProfileConfiguration;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import java.math.BigDecimal;
import java.time.Duration;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public record HandlingProfileRequest(

        BigDecimal expectedProfileRevision,

        RangeRequest locationProcessing,

        RangeRequest unloading,

        RangeRequest loadReconfiguration,

        RangeRequest loading

) {

    public record RangeRequest(

            BigDecimal minimumSeconds,

            BigDecimal maximumSeconds

    ) {

        public DurationRange toDurationRange(
                Activity activity
        ) {

            long minimum = requireNonnegativeInteger(

                    minimumSeconds,

                    activity.name() + " minimum duration"
            );

            long maximum = requireNonnegativeInteger(

                    maximumSeconds,

                    activity.name() + " maximum duration"
            );

            return new DurationRange(

                    Duration.ofSeconds(minimum),

                    Duration.ofSeconds(maximum)
            );
        }
    }

    // ========================================================
    // Expected profile revision
    // ========================================================

    public long requireExpectedRevision() {

        return requireNonnegativeInteger(

                expectedProfileRevision,

                "Expected profile revision"
        );
    }

    // ========================================================
    // Domain configuration construction
    // ========================================================

    public HandlingProfileConfiguration toConfiguration(

            UUID organizationId,

            Optional<UUID> locationId

    ) {

        Map<Activity, DurationRange> durations =
                new EnumMap<>(Activity.class);

        addDuration(

                durations,

                Activity.LOCATION_PROCESSING,

                locationProcessing
        );

        addDuration(

                durations,

                Activity.UNLOADING,

                unloading
        );

        addDuration(

                durations,

                Activity.LOAD_RECONFIGURATION,

                loadReconfiguration
        );

        addDuration(

                durations,

                Activity.LOADING,

                loading
        );

        return new HandlingProfileConfiguration(

                organizationId,

                locationId,

                durations
        );
    }

    private static void addDuration(

            Map<Activity, DurationRange> durations,

            Activity activity,

            RangeRequest request

    ) {

        if (request != null) {

            durations.put(

                    activity,

                    request.toDurationRange(activity)
            );
        }
    }

    // ========================================================
    // Exact whole-number validation
    // ========================================================

    private static long requireNonnegativeInteger(

            BigDecimal value,

            String field

    ) {

        if (value == null) {

            throw new IllegalArgumentException(
                    field + " is required"
            );
        }

        final long integer;

        try {

            integer = value.longValueExact();

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(

                    field + " must be a supported whole number",

                    exception
            );
        }

        if (integer < 0L) {

            throw new IllegalArgumentException(
                    field + " cannot be negative"
            );
        }

        return integer;
    }
}