package com.charron.api.handling.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.handling.domain
        .HandlingDurationRangeEstimate.Source;

import com.charron.api.handling.domain
        .StopHandlingRangeEstimate.ResolutionLevel;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class StopHandlingRangeEstimateTest {

    private static final HandlingDurationProfile EMPTY =
            HandlingDurationProfile.empty();

    @Test
    void prefersLocationSpecificEstimate() {

        var location = profile(
                Activity.LOADING,
                declared(25)
        );

        var organization = profile(
                Activity.LOADING,
                declared(40)
        );

        var fallback = profile(
                Activity.LOADING,
                estimated(20, 60)
        );

        var result = StopHandlingRangeEstimate.resolve(
                Set.of(Activity.LOADING),
                location,
                organization,
                fallback
        );

        var resolved = result.resolvedActivities()
                .get(Activity.LOADING);

        assertEquals(
                ResolutionLevel.LOCATION_SPECIFIC,
                resolved.resolutionLevel()
        );

        assertEquals(
                Source.ORGANIZATION_PROVIDED,
                resolved.estimate().source()
        );

        assertEquals(
                range(25, 25),
                result.totalServiceDuration().orElseThrow()
        );
    }

    @Test
    void usesOrganizationDefaultWhenLocationIsUnconfigured() {

        var result = StopHandlingRangeEstimate.resolve(

                Set.of(Activity.LOADING),

                EMPTY,

                profile(
                        Activity.LOADING,
                        declared(40)
                ),

                profile(
                        Activity.LOADING,
                        estimated(20, 60)
                )
        );

        assertEquals(
                ResolutionLevel.ORGANIZATION_DEFAULT,
                result.resolvedActivities()
                        .get(Activity.LOADING)
                        .resolutionLevel()
        );

        assertEquals(
                range(40, 40),
                result.totalServiceDuration().orElseThrow()
        );
    }

    @Test
    void usesFallbackRangeWhenNoConfiguredEstimateExists() {

        var result = StopHandlingRangeEstimate.resolve(

                Set.of(Activity.LOADING),

                EMPTY,

                EMPTY,

                profile(
                        Activity.LOADING,
                        estimated(20, 60)
                )
        );

        var resolved = result.resolvedActivities()
                .get(Activity.LOADING);

        assertEquals(
                ResolutionLevel.FALLBACK,
                resolved.resolutionLevel()
        );

        assertEquals(
                Source.CHARRON_ESTIMATED,
                resolved.estimate().source()
        );

        assertEquals(
                range(20, 60),
                result.totalServiceDuration().orElseThrow()
        );
    }

    @Test
    void resolvesEachRequiredActivityIndependently() {

        var result = StopHandlingRangeEstimate.resolve(

                Set.of(
                        Activity.LOCATION_PROCESSING,
                        Activity.LOADING,
                        Activity.LOAD_RECONFIGURATION
                ),

                profile(
                        Activity.LOCATION_PROCESSING,
                        declared(25)
                ),

                profile(
                        Activity.LOAD_RECONFIGURATION,
                        declared(15)
                ),

                profile(
                        Activity.LOADING,
                        estimated(20, 60)
                )
        );

        assertTrue(result.isComplete());

        assertEquals(
                3,
                result.resolvedActivities().size()
        );

        assertEquals(
                range(60, 100),
                result.totalServiceDuration().orElseThrow()
        );

        assertFalse(
                result.isRequired(Activity.UNLOADING)
        );
    }

    @Test
    void excludesActivitiesThatAreNotRequired() {

        var organization = new HandlingDurationProfile(
                Map.of(
                        Activity.LOADING,
                        declared(30),

                        Activity.UNLOADING,
                        declared(60),

                        Activity.LOAD_RECONFIGURATION,
                        declared(45)
                )
        );

        var result = StopHandlingRangeEstimate.resolve(

                Set.of(Activity.LOADING),

                EMPTY,

                organization,

                EMPTY
        );

        assertTrue(result.isComplete());

        assertEquals(
                1,
                result.resolvedActivities().size()
        );

        assertEquals(
                range(30, 30),
                result.totalServiceDuration().orElseThrow()
        );
    }

    @Test
    void doesNotInventMissingEstimates() {

        var result = StopHandlingRangeEstimate.resolve(

                Set.of(
                        Activity.LOADING,
                        Activity.LOAD_RECONFIGURATION
                ),

                EMPTY,

                profile(
                        Activity.LOADING,
                        declared(30)
                ),

                EMPTY
        );

        assertFalse(result.isComplete());

        assertEquals(
                List.of(Activity.LOAD_RECONFIGURATION),
                result.missingActivities()
        );

        assertTrue(
                result.totalServiceDuration().isEmpty()
        );

        assertEquals(
                range(30, 30),
                result.knownServiceDuration()
        );
    }

    @Test
    void explicitZeroOverridesFallbackEstimate() {

        var result = StopHandlingRangeEstimate.resolve(

                Set.of(Activity.LOAD_RECONFIGURATION),

                profile(
                        Activity.LOAD_RECONFIGURATION,
                        declared(0)
                ),

                EMPTY,

                profile(
                        Activity.LOAD_RECONFIGURATION,
                        estimated(15, 45)
                )
        );

        assertTrue(result.isComplete());

        assertEquals(
                DurationRange.zero(),
                result.totalServiceDuration().orElseThrow()
        );
    }

    @Test
    void preservesHistoricalEstimationSource() {

        var historical =
                new HandlingDurationRangeEstimate(
                        range(40, 70),
                        Source.HISTORICALLY_DERIVED,
                        "test-observation-set-17"
                );

        var result = StopHandlingRangeEstimate.resolve(

                Set.of(Activity.LOADING),

                profile(
                        Activity.LOADING,
                        historical
                ),

                EMPTY,

                EMPTY
        );

        var resolved = result.resolvedActivities()
                .get(Activity.LOADING);

        assertEquals(
                ResolutionLevel.LOCATION_SPECIFIC,
                resolved.resolutionLevel()
        );

        assertEquals(
                Source.HISTORICALLY_DERIVED,
                resolved.estimate().source()
        );

        assertEquals(
                "test-observation-set-17",
                resolved.estimate().basisReference()
        );
    }

    @Test
    void noRequiredActivitiesProducesZeroDuration() {

        var result = StopHandlingRangeEstimate.resolve(

                Set.of(),

                EMPTY,

                EMPTY,

                EMPTY
        );

        assertTrue(result.isComplete());

        assertEquals(
                DurationRange.zero(),
                result.totalServiceDuration().orElseThrow()
        );
    }

    @Test
    void supportsOrganizationProvidedRange() {

        var estimate =
                HandlingDurationRangeEstimate.organizationProvided(
                        range(20, 40),
                        "test-organization-profile-1"
                );

        assertEquals(
                Source.ORGANIZATION_PROVIDED,
                estimate.source()
        );

        assertEquals(
                range(20, 40),
                estimate.durationRange()
        );
    }

    @Test
    void rejectsMissingEstimationBasis() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new HandlingDurationRangeEstimate(
                        range(20, 60),
                        Source.CHARRON_ESTIMATED,
                        " "
                )
        );
    }

    @Test
    void profileRetainsImmutableSnapshot() {

        Map<Activity, HandlingDurationRangeEstimate>
                estimates = new HashMap<>();

        estimates.put(
                Activity.LOADING,
                declared(30)
        );

        var profile =
                new HandlingDurationProfile(estimates);

        estimates.clear();

        assertTrue(
                profile.estimateFor(Activity.LOADING)
                        .isPresent()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> profile.estimates().clear()
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static HandlingDurationProfile profile(

            Activity activity,

            HandlingDurationRangeEstimate estimate

    ) {

        return new HandlingDurationProfile(
                Map.of(
                        activity,
                        estimate
                )
        );
    }

    private static HandlingDurationRangeEstimate declared(
            long minutes
    ) {

        return HandlingDurationRangeEstimate.organizationProvided(
                Duration.ofMinutes(minutes),
                "test-organization-profile-1"
        );
    }

    private static HandlingDurationRangeEstimate estimated(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new HandlingDurationRangeEstimate(

                range(
                        minimumMinutes,
                        maximumMinutes
                ),

                Source.CHARRON_ESTIMATED,

                "test-estimation-model-1"
        );
    }

    private static DurationRange range(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new DurationRange(
                Duration.ofMinutes(minimumMinutes),
                Duration.ofMinutes(maximumMinutes)
        );
    }
}