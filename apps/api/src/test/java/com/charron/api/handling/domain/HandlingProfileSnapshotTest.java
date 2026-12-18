package com.charron.api.handling.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HandlingProfileSnapshotTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID LOCATION =
            UUID.randomUUID();

    @Test
    void supportsOrganizationDefaultConfiguration() {

        var configuration =
                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of(
                                Activity.LOADING,
                                range(1200, 1800)
                        )
                );

        assertEquals(

                ORGANIZATION,

                configuration.organizationId()
        );

        assertTrue(
                configuration.isOrganizationDefault()
        );

        assertFalse(
                configuration.isLocationOverride()
        );

        assertTrue(
                configuration.hasConfiguredDurations()
        );

        assertEquals(

                range(1200, 1800),

                configuration.durationFor(
                        Activity.LOADING
                ).orElseThrow()
        );
    }

    @Test
    void supportsLocationSpecificConfiguration() {

        var configuration =
                HandlingProfileConfiguration.locationOverride(

                        ORGANIZATION,

                        LOCATION,

                        Map.of(
                                Activity.UNLOADING,
                                range(600, 900)
                        )
                );

        assertTrue(
                configuration.isLocationOverride()
        );

        assertEquals(

                Optional.of(LOCATION),

                configuration.locationId()
        );
    }

    @Test
    void unconfiguredOrganizationProfileIsNotPersisted() {

        var snapshot =
                HandlingProfileSnapshot.unconfigured(

                        ORGANIZATION,

                        Optional.empty()
                );

        assertFalse(snapshot.isPersisted());

        assertEquals(
                0L,
                snapshot.profileRevision()
        );

        assertTrue(
                snapshot.profileId().isEmpty()
        );

        assertTrue(
                snapshot.basisReference().isEmpty()
        );

        assertTrue(

                snapshot.toHandlingDurationProfile()
                        .isEmpty()
        );
    }

    @Test
    void unconfiguredLocationRetainsScope() {

        var snapshot =
                HandlingProfileSnapshot.unconfigured(

                        ORGANIZATION,

                        Optional.of(LOCATION)
                );

        assertEquals(

                Optional.of(LOCATION),

                snapshot.configuration().locationId()
        );

        assertFalse(snapshot.isPersisted());
    }

    @Test
    void convertsConfiguredValuesToOrganizationProvidedEstimates() {

        UUID profileId = UUID.randomUUID();

        var snapshot = new HandlingProfileSnapshot(

                Optional.of(profileId),

                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of(

                                Activity.LOADING,
                                range(1200, 1800),

                                Activity.UNLOADING,
                                range(600, 900)
                        )
                ),

                7L
        );

        var profile =
                snapshot.toHandlingDurationProfile();

        var loading =
                profile.estimateFor(
                        Activity.LOADING
                ).orElseThrow();

        assertEquals(

                HandlingDurationRangeEstimate
                        .Source.ORGANIZATION_PROVIDED,

                loading.source()
        );

        assertEquals(

                range(1200, 1800),

                loading.durationRange()
        );

        assertEquals(

                "handling-profile:"
                        + profileId
                        + ":revision:7",

                loading.basisReference()
        );

        assertEquals(

                loading.basisReference(),

                profile.estimateFor(Activity.UNLOADING)
                        .orElseThrow()
                        .basisReference()
        );

        assertTrue(

                profile.estimateFor(
                        Activity.LOAD_RECONFIGURATION
                ).isEmpty()
        );
    }

    @Test
    void preservesExplicitZeroDuration() {

        var snapshot = new HandlingProfileSnapshot(

                Optional.of(UUID.randomUUID()),

                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of(

                                Activity.LOADING,

                                DurationRange.zero()
                        )
                ),

                1L
        );

        assertEquals(

                DurationRange.zero(),

                snapshot.toHandlingDurationProfile()
                        .estimateFor(Activity.LOADING)
                        .orElseThrow()
                        .durationRange()
        );
    }

    @Test
    void persistedEmptyProfileIsPermitted() {

        UUID profileId = UUID.randomUUID();

        var snapshot = new HandlingProfileSnapshot(

                Optional.of(profileId),

                HandlingProfileConfiguration.unconfigured(

                        ORGANIZATION,

                        Optional.empty()
                ),

                3L
        );

        assertTrue(snapshot.isPersisted());

        assertTrue(

                snapshot.toHandlingDurationProfile()
                        .isEmpty()
        );

        assertEquals(

                3L,

                snapshot.profileRevision()
        );
    }

    @Test
    void rejectsNegativeRevision() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new HandlingProfileSnapshot(

                        Optional.empty(),

                        HandlingProfileConfiguration.unconfigured(

                                ORGANIZATION,

                                Optional.empty()
                        ),

                        -1L
                )
        );
    }

    @Test
    void rejectsPersistedProfileWithoutIdentity() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new HandlingProfileSnapshot(

                        Optional.empty(),

                        HandlingProfileConfiguration.unconfigured(

                                ORGANIZATION,

                                Optional.empty()
                        ),

                        1L
                )
        );
    }

    @Test
    void rejectsUnsavedProfileWithPersistedIdentity() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new HandlingProfileSnapshot(

                        Optional.of(UUID.randomUUID()),

                        HandlingProfileConfiguration.unconfigured(

                                ORGANIZATION,

                                Optional.empty()
                        ),

                        0L
                )
        );
    }

    @Test
    void rejectsConfiguredValuesAtRevisionZero() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new HandlingProfileSnapshot(

                        Optional.empty(),

                        HandlingProfileConfiguration
                                .organizationDefault(

                                        ORGANIZATION,

                                        Map.of(

                                                Activity.LOADING,

                                                range(1200, 1800)
                                        )
                                ),

                        0L
                )
        );
    }

    @Test
    void rejectsSubsecondConfigurationPrecision() {

        assertThrows(

                IllegalArgumentException.class,

                () -> HandlingProfileConfiguration
                        .organizationDefault(

                                ORGANIZATION,

                                Map.of(

                                        Activity.LOADING,

                                        DurationRange.exact(
                                                Duration.ofMillis(1500)
                                        )
                                )
                        )
        );
    }

    @Test
    void configurationIsImmutable() {

        Map<Activity, DurationRange> durations =
                new HashMap<>();

        durations.put(

                Activity.LOADING,

                range(1200, 1800)
        );

        var configuration =
                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        durations
                );

        durations.clear();

        assertTrue(

                configuration.durationFor(
                        Activity.LOADING
                ).isPresent()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> configuration.durations()
                        .clear()
        );
    }

    @Test
    void revisedProfileProducesIndependentEstimationProvenance() {

        UUID profileId = UUID.randomUUID();

        var first = new HandlingProfileSnapshot(

                Optional.of(profileId),

                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of(

                                Activity.LOADING,

                                range(1200, 1800)
                        )
                ),

                1L
        );

        var second = new HandlingProfileSnapshot(

                Optional.of(profileId),

                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of(

                                Activity.LOADING,

                                range(1800, 2400)
                        )
                ),

                2L
        );

        var originalEstimate =
                first.toHandlingDurationProfile()
                        .estimateFor(Activity.LOADING)
                        .orElseThrow();

        var revisedEstimate =
                second.toHandlingDurationProfile()
                        .estimateFor(Activity.LOADING)
                        .orElseThrow();

        assertNotEquals(

                originalEstimate.basisReference(),

                revisedEstimate.basisReference()
        );

        assertEquals(

                range(1200, 1800),

                originalEstimate.durationRange()
        );

        assertEquals(

                range(1800, 2400),

                revisedEstimate.durationRange()
        );
    }

    private static DurationRange range(

            long minimumSeconds,

            long maximumSeconds

    ) {

        return new DurationRange(

                Duration.ofSeconds(minimumSeconds),

                Duration.ofSeconds(maximumSeconds)
        );
    }
}