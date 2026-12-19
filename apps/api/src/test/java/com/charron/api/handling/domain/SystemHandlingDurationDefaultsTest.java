package com.charron.api.handling.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain
        .HandlingDurationRangeEstimate.Source;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.handling.domain
        .StopHandlingRangeEstimate.ResolutionLevel;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SystemHandlingDurationDefaultsTest {

    // ========================================================
    // Default profile completeness
    // ========================================================

    @Test
    void providesEveryHandlingActivity() {

        var profile =
                SystemHandlingDurationDefaults.profile();

        assertEquals(

                EnumSet.allOf(Activity.class),

                profile.estimates().keySet()
        );
    }

    @Test
    void providesExpectedDurationRanges() {

        assertRange(

                Activity.LOCATION_PROCESSING,

                10, 20
        );

        assertRange(

                Activity.UNLOADING,

                20, 45
        );

        assertRange(

                Activity.LOAD_RECONFIGURATION,

                10, 30
        );

        assertRange(

                Activity.LOADING,

                30, 60
        );
    }

    // ========================================================
    // Estimation provenance
    // ========================================================

    @Test
    void identifiesDefaultsAsVersionedCharronEstimates() {

        var profile =
                SystemHandlingDurationDefaults.profile();

        for (var estimate : profile.estimates().values()) {

            assertEquals(

                    Source.CHARRON_ESTIMATED,

                    estimate.source()
            );

            assertEquals(

                    "charron:handling-defaults:v1",

                    estimate.basisReference()
            );
        }
    }

    @Test
    void defaultProfileIsImmutable() {

        var profile =
                SystemHandlingDurationDefaults.profile();

        assertThrows(

                UnsupportedOperationException.class,

                () -> profile.estimates().clear()
        );
    }

    // ========================================================
    // Resolution behavior
    // ========================================================

    @Test
    void resolvesRequiredActivitiesWithoutConfiguredProfiles() {

        var resolved = StopHandlingRangeEstimate.resolve(

                Set.of(

                        Activity.LOCATION_PROCESSING,

                        Activity.LOADING
                ),

                HandlingDurationProfile.empty(),

                HandlingDurationProfile.empty(),

                SystemHandlingDurationDefaults.profile()
        );

        assertTrue(resolved.isComplete());

        assertEquals(

                Set.of(

                        Activity.LOCATION_PROCESSING,

                        Activity.LOADING
                ),

                resolved.resolvedActivities().keySet()
        );

        assertEquals(

                range(40, 80),

                resolved.totalServiceDuration().orElseThrow()
        );

        for (var activity :
                resolved.resolvedActivities().values()) {

            assertEquals(

                    ResolutionLevel.FALLBACK,

                    activity.resolutionLevel()
            );
        }
    }

    @Test
    void configuredProfilesOverrideDefaultsPerActivity() {

        var locationProfile = new HandlingDurationProfile(

                Map.of(

                        Activity.LOCATION_PROCESSING,

                        HandlingDurationRangeEstimate
                                .organizationProvided(

                                        DurationRange.zero(),

                                        "test-location-profile"
                                )
                )
        );

        var organizationProfile =
                new HandlingDurationProfile(

                        Map.of(

                                Activity.LOADING,

                                HandlingDurationRangeEstimate
                                        .organizationProvided(

                                                range(22, 33),

                                                "test-organization-profile"
                                        )
                        )
                );

        var resolved = StopHandlingRangeEstimate.resolve(

                Set.of(

                        Activity.LOCATION_PROCESSING,

                        Activity.UNLOADING,

                        Activity.LOADING
                ),

                locationProfile,

                organizationProfile,

                SystemHandlingDurationDefaults.profile()
        );

        assertTrue(resolved.isComplete());

        var processing = resolved.resolvedActivities()
                .get(Activity.LOCATION_PROCESSING);

        assertEquals(

                ResolutionLevel.LOCATION_SPECIFIC,

                processing.resolutionLevel()
        );

        assertEquals(

                DurationRange.zero(),

                processing.estimate().durationRange()
        );

        var loading = resolved.resolvedActivities()
                .get(Activity.LOADING);

        assertEquals(

                ResolutionLevel.ORGANIZATION_DEFAULT,

                loading.resolutionLevel()
        );

        assertEquals(

                range(22, 33),

                loading.estimate().durationRange()
        );

        var unloading = resolved.resolvedActivities()
                .get(Activity.UNLOADING);

        assertEquals(

                ResolutionLevel.FALLBACK,

                unloading.resolutionLevel()
        );

        assertEquals(

                range(20, 45),

                unloading.estimate().durationRange()
        );

        assertEquals(

                range(42, 78),

                resolved.totalServiceDuration().orElseThrow()
        );

        assertFalse(

                resolved.resolvedActivities().containsKey(

                        Activity.LOAD_RECONFIGURATION
                )
        );
    }

    @Test
    void defaultsDoNotIntroduceUnrequiredActivities() {

        var resolved = StopHandlingRangeEstimate.resolve(

                Set.of(),

                HandlingDurationProfile.empty(),

                HandlingDurationProfile.empty(),

                SystemHandlingDurationDefaults.profile()
        );

        assertTrue(resolved.isComplete());

        assertTrue(resolved.resolvedActivities().isEmpty());

        assertEquals(

                DurationRange.zero(),

                resolved.totalServiceDuration().orElseThrow()
        );
    }

    // ========================================================
    // Helpers
    // ========================================================

    private void assertRange(

            Activity activity,

            long minimumMinutes,

            long maximumMinutes

    ) {

        var estimate = SystemHandlingDurationDefaults
                .profile()
                .estimateFor(activity)
                .orElseThrow();

        assertEquals(

                range(minimumMinutes, maximumMinutes),

                estimate.durationRange()
        );
    }

    private DurationRange range(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new DurationRange(

                Duration.ofMinutes(minimumMinutes),

                Duration.ofMinutes(maximumMinutes)
        );
    }
}