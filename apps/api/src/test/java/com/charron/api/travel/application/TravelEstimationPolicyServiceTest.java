package com.charron.api.travel.application;

import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;
import com.charron.api.travel.domain.SystemGeographicTravelTimeDefaults;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TravelEstimationPolicyServiceTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private TravelEstimationPolicyRepository repository;

    private TravelEstimationPolicyService service;

    @BeforeEach
    void setUp() {

        repository =
                mock(TravelEstimationPolicyRepository.class);

        service =
                new TravelEstimationPolicyService(repository);
    }

    @Test
    void returnsSystemDefaultsWhenNoPolicyExists() {

        when(repository.findByOrganizationId(ORGANIZATION))
                .thenReturn(Optional.empty());

        var result = service.get(ORGANIZATION);

        assertFalse(result.isPersisted());

        assertFalse(result.policy().isConfigured());

        assertEquals(0L, result.policyRevision());

        assertEquals(

                SystemGeographicTravelTimeDefaults.model(),

                result.effectiveModel()
        );

        verify(repository)
                .findByOrganizationId(ORGANIZATION);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void returnsPersistedOrganizationPolicy() {

        var snapshot =
                new TravelEstimationPolicySnapshot(

                        configuredPolicy(),

                        3L
                );

        when(repository.findByOrganizationId(ORGANIZATION))
                .thenReturn(Optional.of(snapshot));

        var result = service.get(ORGANIZATION);

        assertEquals(snapshot, result);

        assertTrue(result.isPersisted());

        assertEquals(

                TravelEstimationPolicySnapshot
                        .ResolutionLevel.ORGANIZATION_DEFAULT,

                result.resolutionLevel()
        );

        verify(repository)
                .findByOrganizationId(ORGANIZATION);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void delegatesInitialConfigurationWithExpectedRevision() {

        var policy = configuredPolicy();

        var snapshot =
                new TravelEstimationPolicySnapshot(
                        policy,
                        1L
                );

        when(repository.save(
                ORGANIZATION,
                policy,
                0L
        )).thenReturn(Optional.of(snapshot));

        assertEquals(

                snapshot,

                service.save(
                        ORGANIZATION,
                        policy,
                        0L
                )
        );

        verify(repository).save(
                ORGANIZATION,
                policy,
                0L
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void clearingPolicyPreservesPersistedRevision() {

        var policy =
                TravelEstimationPolicy.unconfigured(
                        ORGANIZATION
                );

        var snapshot =
                new TravelEstimationPolicySnapshot(
                        policy,
                        4L
                );

        when(repository.save(
                ORGANIZATION,
                policy,
                3L
        )).thenReturn(Optional.of(snapshot));

        var result = service.save(

                ORGANIZATION,

                policy,

                3L
        );

        assertTrue(result.isPersisted());

        assertFalse(result.policy().isConfigured());

        assertEquals(4L, result.policyRevision());

        assertEquals(

                SystemGeographicTravelTimeDefaults.model(),

                result.effectiveModel()
        );

        verify(repository).save(
                ORGANIZATION,
                policy,
                3L
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void staleRevisionProducesOptimisticLockingConflict() {

        var policy = configuredPolicy();

        when(repository.save(
                ORGANIZATION,
                policy,
                1L
        )).thenReturn(Optional.empty());

        assertThrows(

                OptimisticLockingFailureException.class,

                () -> service.save(

                        ORGANIZATION,

                        policy,

                        1L
                )
        );

        verify(repository).save(
                ORGANIZATION,
                policy,
                1L
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void rejectsMismatchedOrganizationBeforePersistence() {

        assertThrows(

                IllegalArgumentException.class,

                () -> service.save(

                        UUID.randomUUID(),

                        configuredPolicy(),

                        0L
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsNegativeExpectedRevisionBeforePersistence() {

        assertThrows(

                IllegalArgumentException.class,

                () -> service.save(

                        ORGANIZATION,

                        configuredPolicy(),

                        -1L
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingOrganizationBeforeRetrieval() {

        assertThrows(

                NullPointerException.class,

                () -> service.get(null)
        );

        verifyNoInteractions(repository);
    }

    private static TravelEstimationPolicy configuredPolicy() {

        return new TravelEstimationPolicy(

                ORGANIZATION,

                Optional.of(

                        new TravelEstimationPolicy.Parameters(

                                10.0,

                                20.0,

                                1.1,

                                1.6
                        )
                )
        );
    }
}