package com.charron.api.handling.application;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.location.application.OperationalLocationRepository;
import com.charron.api.location.domain.OperationalLocation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Duration;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HandlingProfileServiceTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID LOCATION =
            UUID.randomUUID();

    private HandlingProfileRepository profileRepository;

    private OperationalLocationRepository locationRepository;

    private HandlingProfileService service;

    @BeforeEach
    void setUp() {

        profileRepository =
                mock(HandlingProfileRepository.class);

        locationRepository =
                mock(OperationalLocationRepository.class);

        service = new HandlingProfileService(

                profileRepository,

                locationRepository
        );
    }

    // ========================================================
    // Organization-wide profiles
    // ========================================================

    @Test
    void missingOrganizationProfileReturnsUnconfiguredSnapshot() {

        when(profileRepository.findByScope(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(Optional.empty());

        var result = service.get(

                ORGANIZATION,

                Optional.empty()
        );

        assertEquals(

                HandlingProfileSnapshot.unconfigured(
                        ORGANIZATION,
                        Optional.empty()
                ),

                result
        );

        assertEquals(
                0L,
                result.profileRevision()
        );

        assertFalse(result.isPersisted());

        verifyNoInteractions(locationRepository);
    }

    @Test
    void returnsPersistedOrganizationProfile() {

        var configuration = organizationConfiguration();

        var persisted = snapshot(
                configuration,
                3L
        );

        when(profileRepository.findByScope(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(Optional.of(persisted));

        assertSame(

                persisted,

                service.get(
                        ORGANIZATION,
                        Optional.empty()
                )
        );

        verifyNoInteractions(locationRepository);
    }

    @Test
    void preservesPersistedEmptyProfile() {

        var configuration =
                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of()
                );

        var persisted = snapshot(
                configuration,
                4L
        );

        when(profileRepository.findByScope(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(Optional.of(persisted));

        var result = service.get(

                ORGANIZATION,

                Optional.empty()
        );

        assertTrue(result.isPersisted());

        assertEquals(
                4L,
                result.profileRevision()
        );

        assertFalse(
                result.configuration().hasConfiguredDurations()
        );

        assertSame(persisted, result);
    }

    // ========================================================
    // Location-specific profiles
    // ========================================================

    @Test
    void validLocationWithoutProfileReturnsUnconfiguredSnapshot() {

        existingLocation();

        when(profileRepository.findByScope(

                ORGANIZATION,

                Optional.of(LOCATION)

        )).thenReturn(Optional.empty());

        var result = service.get(

                ORGANIZATION,

                Optional.of(LOCATION)
        );

        assertEquals(

                HandlingProfileSnapshot.unconfigured(
                        ORGANIZATION,
                        Optional.of(LOCATION)
                ),

                result
        );

        assertFalse(result.isPersisted());

        var order = inOrder(

                locationRepository,

                profileRepository
        );

        order.verify(locationRepository).findById(
                ORGANIZATION,
                LOCATION
        );

        order.verify(profileRepository).findByScope(
                ORGANIZATION,
                Optional.of(LOCATION)
        );
    }

    @Test
    void returnsPersistedLocationProfile() {

        existingLocation();

        var configuration = locationConfiguration();

        var persisted = snapshot(
                configuration,
                2L
        );

        when(profileRepository.findByScope(

                ORGANIZATION,

                Optional.of(LOCATION)

        )).thenReturn(Optional.of(persisted));

        assertSame(

                persisted,

                service.get(
                        ORGANIZATION,
                        Optional.of(LOCATION)
                )
        );
    }

    @Test
    void rejectsMissingOrInaccessibleLocationOnRetrieval() {

        when(locationRepository.findById(

                ORGANIZATION,

                LOCATION

        )).thenReturn(Optional.empty());

        assertThrows(

                NoSuchElementException.class,

                () -> service.get(
                        ORGANIZATION,
                        Optional.of(LOCATION)
                )
        );

        verifyNoInteractions(profileRepository);
    }

    // ========================================================
    // Profile persistence
    // ========================================================

    @Test
    void createsOrganizationProfileWithExpectedRevisionZero() {

        var configuration = organizationConfiguration();

        var persisted = snapshot(
                configuration,
                1L
        );

        when(profileRepository.save(

                ORGANIZATION,

                configuration,

                0L

        )).thenReturn(Optional.of(persisted));

        assertSame(

                persisted,

                service.save(
                        ORGANIZATION,
                        configuration,
                        0L
                )
        );

        verify(profileRepository).save(
                ORGANIZATION,
                configuration,
                0L
        );

        verifyNoInteractions(locationRepository);
    }

    @Test
    void validatesLocationBeforeSavingOverride() {

        existingLocation();

        var configuration = locationConfiguration();

        var persisted = snapshot(
                configuration,
                2L
        );

        when(profileRepository.save(

                ORGANIZATION,

                configuration,

                1L

        )).thenReturn(Optional.of(persisted));

        assertSame(

                persisted,

                service.save(
                        ORGANIZATION,
                        configuration,
                        1L
                )
        );

        var order = inOrder(

                locationRepository,

                profileRepository
        );

        order.verify(locationRepository).findById(
                ORGANIZATION,
                LOCATION
        );

        order.verify(profileRepository).save(
                ORGANIZATION,
                configuration,
                1L
        );
    }

    @Test
    void rejectsMissingOrInaccessibleLocationOnPersistence() {

        when(locationRepository.findById(

                ORGANIZATION,

                LOCATION

        )).thenReturn(Optional.empty());

        assertThrows(

                NoSuchElementException.class,

                () -> service.save(

                        ORGANIZATION,

                        locationConfiguration(),

                        0L
                )
        );

        verifyNoInteractions(profileRepository);
    }

    @Test
    void rejectsCompetingInitialCreation() {

        var configuration = organizationConfiguration();

        when(profileRepository.save(

                ORGANIZATION,

                configuration,

                0L

        )).thenReturn(Optional.empty());

        assertThrows(

                OptimisticLockingFailureException.class,

                () -> service.save(
                        ORGANIZATION,
                        configuration,
                        0L
                )
        );
    }

    @Test
    void rejectsStaleProfileRevision() {

        var configuration = organizationConfiguration();

        when(profileRepository.save(

                ORGANIZATION,

                configuration,

                2L

        )).thenReturn(Optional.empty());

        assertThrows(

                OptimisticLockingFailureException.class,

                () -> service.save(
                        ORGANIZATION,
                        configuration,
                        2L
                )
        );
    }

    @Test
    void permitsClearingPreviouslyConfiguredDurations() {

        var configuration =
                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of()
                );

        var persisted = snapshot(
                configuration,
                2L
        );

        when(profileRepository.save(

                ORGANIZATION,

                configuration,

                1L

        )).thenReturn(Optional.of(persisted));

        var result = service.save(

                ORGANIZATION,

                configuration,

                1L
        );

        assertTrue(result.isPersisted());

        assertFalse(
                result.configuration().hasConfiguredDurations()
        );

        assertSame(persisted, result);
    }

    // ========================================================
    // Request validation
    // ========================================================

    @Test
    void rejectsCrossOrganizationConfiguration() {

        assertThrows(

                IllegalArgumentException.class,

                () -> service.save(

                        UUID.randomUUID(),

                        locationConfiguration(),

                        0L
                )
        );

        verifyNoInteractions(

                profileRepository,

                locationRepository
        );
    }

    @Test
    void rejectsNegativeExpectedRevision() {

        assertThrows(

                IllegalArgumentException.class,

                () -> service.save(

                        ORGANIZATION,

                        locationConfiguration(),

                        -1L
                )
        );

        verifyNoInteractions(

                profileRepository,

                locationRepository
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private void existingLocation() {

        when(locationRepository.findById(

                ORGANIZATION,

                LOCATION

        )).thenReturn(

                Optional.of(
                        mock(OperationalLocation.class)
                )
        );
    }

    private static HandlingProfileConfiguration
    organizationConfiguration() {

        return HandlingProfileConfiguration.organizationDefault(

                ORGANIZATION,

                Map.of(

                        Activity.LOADING,

                        durationRange(600, 1200)
                )
        );
    }

    private static HandlingProfileConfiguration
    locationConfiguration() {

        return HandlingProfileConfiguration.locationOverride(

                ORGANIZATION,

                LOCATION,

                Map.of(

                        Activity.LOADING,

                        durationRange(300, 600)
                )
        );
    }

    private static HandlingProfileSnapshot snapshot(

            HandlingProfileConfiguration configuration,

            long revision

    ) {

        return new HandlingProfileSnapshot(

                Optional.of(UUID.randomUUID()),

                configuration,

                revision
        );
    }

    private static DurationRange durationRange(

            long minimumSeconds,

            long maximumSeconds

    ) {

        return new DurationRange(

                Duration.ofSeconds(minimumSeconds),

                Duration.ofSeconds(maximumSeconds)
        );
    }
}