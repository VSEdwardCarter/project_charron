package com.charron.api.handling.application;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.handling.domain
        .StopHandlingRangeEstimate.ResolutionLevel;

import com.charron.api.location.application.OperationalLocationRepository;
import com.charron.api.location.domain.OperationalLocation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EffectiveHandlingProfileServiceTest {

    private HandlingProfileRepository profileRepository;

    private OperationalLocationRepository locationRepository;

    private HandlingProfileService service;

    private UUID organizationId;

    private UUID locationId;

    @BeforeEach
    void setUp() {

        profileRepository = mock(
                HandlingProfileRepository.class
        );

        locationRepository = mock(
                OperationalLocationRepository.class
        );

        service = new HandlingProfileService(

                profileRepository,

                locationRepository
        );

        organizationId = UUID.randomUUID();

        locationId = UUID.randomUUID();
    }

    // ========================================================
    // System fallback
    // ========================================================

    @Test
    void returnsDefaultsForUnconfiguredOrganization() {

        when(profileRepository.findByScope(

                organizationId,

                Optional.empty()

        )).thenReturn(Optional.empty());

        var result = service.getEffective(

                organizationId,

                Optional.empty()
        );

        assertTrue(result.isComplete());

        assertEquals(

                4,

                result.resolvedActivities().size()
        );

        var loading = result.resolvedActivities()
                .get(Activity.LOADING);

        assertEquals(

                range(30, 60),

                loading.estimate().durationRange()
        );

        assertEquals(

                ResolutionLevel.FALLBACK,

                loading.resolutionLevel()
        );

        verifyNoInteractions(locationRepository);

        verify(profileRepository).findByScope(

                organizationId,

                Optional.empty()
        );

        verifyNoMoreInteractions(profileRepository);
    }

    // ========================================================
    // Independent activity inheritance
    // ========================================================

    @Test
    void resolvesLocationOrganizationAndSystemValues() {

        when(locationRepository.findById(

                organizationId,

                locationId

        )).thenReturn(

                Optional.of(mock(OperationalLocation.class))
        );

        UUID organizationProfileId =
                UUID.randomUUID();

        UUID locationProfileId =
                UUID.randomUUID();

        var organizationProfile =
                new HandlingProfileSnapshot(

                        Optional.of(organizationProfileId),

                        HandlingProfileConfiguration
                                .organizationDefault(

                                        organizationId,

                                        Map.of(

                                                Activity.UNLOADING,

                                                range(15, 30)
                                        )
                                ),

                        1L
                );

        var locationProfile =
                new HandlingProfileSnapshot(

                        Optional.of(locationProfileId),

                        HandlingProfileConfiguration
                                .locationOverride(

                                        organizationId,

                                        locationId,

                                        Map.of(

                                                Activity.LOADING,

                                                range(45, 90)
                                        )
                                ),

                        2L
                );

        when(profileRepository.findByScope(

                organizationId,

                Optional.empty()

        )).thenReturn(Optional.of(organizationProfile));

        when(profileRepository.findByScope(

                organizationId,

                Optional.of(locationId)

        )).thenReturn(Optional.of(locationProfile));

        var result = service.getEffective(

                organizationId,

                Optional.of(locationId)
        );

        assertTrue(result.isComplete());

        var unloading = result.resolvedActivities()
                .get(Activity.UNLOADING);

        assertEquals(

                ResolutionLevel.ORGANIZATION_DEFAULT,

                unloading.resolutionLevel()
        );

        assertEquals(

                range(15, 30),

                unloading.estimate().durationRange()
        );

        assertEquals(

                "handling-profile:"
                        + organizationProfileId
                        + ":revision:1",

                unloading.estimate().basisReference()
        );

        var loading = result.resolvedActivities()
                .get(Activity.LOADING);

        assertEquals(

                ResolutionLevel.LOCATION_SPECIFIC,

                loading.resolutionLevel()
        );

        assertEquals(

                range(45, 90),

                loading.estimate().durationRange()
        );

        assertEquals(

                "handling-profile:"
                        + locationProfileId
                        + ":revision:2",

                loading.estimate().basisReference()
        );

        assertEquals(

                ResolutionLevel.FALLBACK,

                result.resolvedActivities()
                        .get(Activity.LOCATION_PROCESSING)
                        .resolutionLevel()
        );

        assertEquals(

                ResolutionLevel.FALLBACK,

                result.resolvedActivities()
                        .get(Activity.LOAD_RECONFIGURATION)
                        .resolutionLevel()
        );

        verify(profileRepository).findByScope(

                organizationId,

                Optional.empty()
        );

        verify(profileRepository).findByScope(

                organizationId,

                Optional.of(locationId)
        );

        verifyNoMoreInteractions(profileRepository);
    }

    // ========================================================
    // Organization location scope
    // ========================================================

    @Test
    void rejectsUnavailableLocationBeforeProfileResolution() {

        when(locationRepository.findById(

                organizationId,

                locationId

        )).thenReturn(Optional.empty());

        assertThrows(

                NoSuchElementException.class,

                () -> service.getEffective(

                        organizationId,

                        Optional.of(locationId)
                )
        );

        verifyNoInteractions(profileRepository);
    }

    // ========================================================
    // Helpers
    // ========================================================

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