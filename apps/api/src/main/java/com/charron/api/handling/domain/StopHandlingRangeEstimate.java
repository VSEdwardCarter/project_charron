package com.charron.api.handling.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class StopHandlingRangeEstimate {

    public enum ResolutionLevel {

        LOCATION_SPECIFIC,

        ORGANIZATION_DEFAULT,

        FALLBACK
    }

    public record ResolvedActivity(

            HandlingDurationRangeEstimate estimate,

            ResolutionLevel resolutionLevel

    ) {

        public ResolvedActivity {

            Objects.requireNonNull(estimate);
            Objects.requireNonNull(resolutionLevel);
        }
    }

    private final Set<Activity> requiredActivities;

    private final Map<Activity, ResolvedActivity>
            resolvedActivities;

    private StopHandlingRangeEstimate(

            Set<Activity> requiredActivities,

            Map<Activity, ResolvedActivity> resolvedActivities

    ) {

        this.requiredActivities =
                Set.copyOf(requiredActivities);

        this.resolvedActivities =
                Map.copyOf(resolvedActivities);
    }

    // ========================================================
    // Estimate resolution
    // ========================================================

    public static StopHandlingRangeEstimate resolve(

            Set<Activity> requiredActivities,

            HandlingDurationProfile locationProfile,

            HandlingDurationProfile organizationProfile,

            HandlingDurationProfile fallbackProfile

    ) {

        Set<Activity> required = Set.copyOf(
                Objects.requireNonNull(requiredActivities)
        );

        Objects.requireNonNull(locationProfile);
        Objects.requireNonNull(organizationProfile);
        Objects.requireNonNull(fallbackProfile);

        Map<Activity, ResolvedActivity> resolved =
                new EnumMap<>(Activity.class);

        for (Activity activity : required) {

            resolveActivity(
                    activity,
                    locationProfile,
                    organizationProfile,
                    fallbackProfile
            ).ifPresent(
                    estimate -> resolved.put(
                            activity,
                            estimate
                    )
            );
        }

        return new StopHandlingRangeEstimate(
                required,
                resolved
        );
    }

    private static Optional<ResolvedActivity> resolveActivity(

            Activity activity,

            HandlingDurationProfile locationProfile,

            HandlingDurationProfile organizationProfile,

            HandlingDurationProfile fallbackProfile

    ) {

        return locationProfile.estimateFor(activity)

                .map(estimate -> new ResolvedActivity(
                        estimate,
                        ResolutionLevel.LOCATION_SPECIFIC
                ))

                .or(() ->
                        organizationProfile.estimateFor(activity)

                                .map(estimate ->
                                        new ResolvedActivity(
                                                estimate,
                                                ResolutionLevel
                                                        .ORGANIZATION_DEFAULT
                                        )
                                )
                )

                .or(() ->
                        fallbackProfile.estimateFor(activity)

                                .map(estimate ->
                                        new ResolvedActivity(
                                                estimate,
                                                ResolutionLevel.FALLBACK
                                        )
                                )
                );
    }

    // ========================================================
    // Activity applicability
    // ========================================================

    public Set<Activity> requiredActivities() {

        return requiredActivities;
    }

    public boolean isRequired(Activity activity) {

        Objects.requireNonNull(activity);

        return requiredActivities.contains(activity);
    }

    public Map<Activity, ResolvedActivity>
    resolvedActivities() {

        return resolvedActivities;
    }

    public List<Activity> missingActivities() {

        return Arrays.stream(Activity.values())

                .filter(requiredActivities::contains)

                .filter(activity ->
                        !resolvedActivities.containsKey(activity)
                )

                .toList();
    }

    public boolean isComplete() {

        return missingActivities().isEmpty();
    }

    // ========================================================
    // Aggregate handling duration
    // ========================================================

    public Optional<DurationRange> totalServiceDuration() {

        if (!isComplete()) {

            return Optional.empty();
        }

        return Optional.of(
                knownServiceDuration()
        );
    }

    public DurationRange knownServiceDuration() {

        return resolvedActivities.values()
                .stream()
                .map(ResolvedActivity::estimate)
                .map(
                        HandlingDurationRangeEstimate::durationRange
                )
                .reduce(
                        DurationRange.zero(),
                        DurationRange::plus
                );
    }
}