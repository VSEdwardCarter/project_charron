package com.charron.api.handling.web;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record HandlingProfileResponse(

        UUID profileId,

        UUID locationId,

        long profileRevision,

        boolean persisted,

        boolean configured,

        RangeResponse locationProcessing,

        RangeResponse unloading,

        RangeResponse loadReconfiguration,

        RangeResponse loading

) {

    public record RangeResponse(

            long minimumSeconds,

            long maximumSeconds

    ) {

        public static RangeResponse from(
                DurationRange range
        ) {

            return new RangeResponse(

                    range.minimum().getSeconds(),

                    range.maximum().getSeconds()
            );
        }
    }

    // ========================================================
    // Snapshot representation
    // ========================================================

    public static HandlingProfileResponse from(
            HandlingProfileSnapshot snapshot
    ) {

        Objects.requireNonNull(snapshot);

        var configuration =
                snapshot.configuration();

        return new HandlingProfileResponse(

                snapshot.profileId().orElse(null),

                configuration.locationId().orElse(null),

                snapshot.profileRevision(),

                snapshot.isPersisted(),

                configuration.hasConfiguredDurations(),

                nullable(
                        configuration.durationFor(
                                Activity.LOCATION_PROCESSING
                        )
                ),

                nullable(
                        configuration.durationFor(
                                Activity.UNLOADING
                        )
                ),

                nullable(
                        configuration.durationFor(
                                Activity.LOAD_RECONFIGURATION
                        )
                ),

                nullable(
                        configuration.durationFor(
                                Activity.LOADING
                        )
                )
        );
    }

    private static RangeResponse nullable(
            Optional<DurationRange> duration
    ) {

        return duration.map(
                RangeResponse::from
        ).orElse(null);
    }
}