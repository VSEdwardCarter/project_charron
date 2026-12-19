package com.charron.api.handling.web;

import com.charron.api.handling.domain
        .HandlingDurationRangeEstimate.Source;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.handling.domain
        .StopHandlingRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingRangeEstimate.ResolutionLevel;

import java.util.Objects;
import java.util.UUID;

public record EffectiveHandlingProfileResponse(

        UUID locationId,

        ActivityResponse locationProcessing,

        ActivityResponse unloading,

        ActivityResponse loadReconfiguration,

        ActivityResponse loading

) {

    public record ActivityResponse(

            long minimumSeconds,

            long maximumSeconds,

            Source source,

            ResolutionLevel resolutionLevel,

            String basisReference

    ) {
    }

    // ========================================================
    // Resolved planning representation
    // ========================================================

    public static EffectiveHandlingProfileResponse from(

            UUID locationId,

            StopHandlingRangeEstimate estimate

    ) {

        Objects.requireNonNull(estimate);

        if (!estimate.isComplete()) {

            throw new IllegalArgumentException(

                    "Effective handling profile is incomplete"
            );
        }

        return new EffectiveHandlingProfileResponse(

                locationId,

                activity(estimate, Activity.LOCATION_PROCESSING),

                activity(estimate, Activity.UNLOADING),

                activity(estimate, Activity.LOAD_RECONFIGURATION),

                activity(estimate, Activity.LOADING)
        );
    }

    private static ActivityResponse activity(

            StopHandlingRangeEstimate estimate,

            Activity activity

    ) {

        var resolved = Objects.requireNonNull(

                estimate.resolvedActivities().get(activity),

                "Required effective handling activity is missing"
        );

        var durationEstimate = resolved.estimate();

        var range = durationEstimate.durationRange();

        return new ActivityResponse(

                range.minimum().getSeconds(),

                range.maximum().getSeconds(),

                durationEstimate.source(),

                resolved.resolutionLevel(),

                durationEstimate.basisReference()
        );
    }
}