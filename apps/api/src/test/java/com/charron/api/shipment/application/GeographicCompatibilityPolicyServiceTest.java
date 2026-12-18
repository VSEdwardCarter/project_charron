package com.charron.api.shipment.application;

import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.dao.OptimisticLockingFailureException;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GeographicCompatibilityPolicyServiceTest {

    private GeographicCompatibilityPolicyRepository repository;

    private GeographicCompatibilityPolicyService service;

    private UUID organizationId;

    @BeforeEach
    void setUp() {

        repository = mock(
                GeographicCompatibilityPolicyRepository.class
        );

        service = new GeographicCompatibilityPolicyService(
                repository
        );

        organizationId = UUID.randomUUID();
    }

    @Test
    void returnsUnconfiguredSnapshotWhenPolicyDoesNotExist() {

        when(
                repository.findByOrganizationId(
                        organizationId
                )
        ).thenReturn(Optional.empty());

        GeographicCompatibilityPolicySnapshot snapshot =
                service.get(organizationId);

        assertEquals(
                organizationId,
                snapshot.policy().organizationId()
        );

        assertEquals(0L, snapshot.policyRevision());

        assertFalse(snapshot.isPersisted());

        assertFalse(
                snapshot.policy().hasConfiguredCriteria()
        );

        verify(repository).findByOrganizationId(
                organizationId
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void retrievesExistingPolicy() {

        GeographicCompatibilityPolicySnapshot existing =
                new GeographicCompatibilityPolicySnapshot(
                        configuredPolicy(organizationId),
                        3L
                );

        when(
                repository.findByOrganizationId(
                        organizationId
                )
        ).thenReturn(Optional.of(existing));

        assertEquals(
                existing,
                service.get(organizationId)
        );
    }

    @Test
    void createsPolicyAtExpectedRevisionZero() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationId);

        GeographicCompatibilityPolicySnapshot persisted =
                new GeographicCompatibilityPolicySnapshot(
                        policy,
                        1L
                );

        when(
                repository.save(
                        organizationId,
                        policy,
                        0L
                )
        ).thenReturn(Optional.of(persisted));

        assertEquals(
                persisted,
                service.save(
                        organizationId,
                        policy,
                        0L
                )
        );

        verify(repository).save(
                organizationId,
                policy,
                0L
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void modifiesExistingPolicyUsingExpectedRevision() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationId);

        GeographicCompatibilityPolicySnapshot persisted =
                new GeographicCompatibilityPolicySnapshot(
                        policy,
                        4L
                );

        when(
                repository.save(
                        organizationId,
                        policy,
                        3L
                )
        ).thenReturn(Optional.of(persisted));

        assertEquals(
                persisted,
                service.save(
                        organizationId,
                        policy,
                        3L
                )
        );
    }

    @Test
    void rejectsStalePolicyRevision() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationId);

        when(
                repository.save(
                        organizationId,
                        policy,
                        2L
                )
        ).thenReturn(Optional.empty());

        assertThrows(
                OptimisticLockingFailureException.class,
                () -> service.save(
                        organizationId,
                        policy,
                        2L
                )
        );
    }

    @Test
    void rejectsCompetingInitialCreation() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationId);

        when(
                repository.save(
                        organizationId,
                        policy,
                        0L
                )
        ).thenReturn(Optional.empty());

        assertThrows(
                OptimisticLockingFailureException.class,
                () -> service.save(
                        organizationId,
                        policy,
                        0L
                )
        );
    }

    @Test
    void rejectsMismatchedOrganizationBeforePersistence() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(UUID.randomUUID());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.save(
                        organizationId,
                        policy,
                        0L
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsNegativeRevisionBeforePersistence() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.save(
                        organizationId,
                        configuredPolicy(organizationId),
                        -1L
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> service.save(
                        organizationId,
                        null,
                        0L
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingOrganization() {

        assertThrows(
                NullPointerException.class,
                () -> service.get(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> service.save(
                        null,
                        configuredPolicy(organizationId),
                        0L
                )
        );

        verifyNoInteractions(repository);
    }

    private GeographicCompatibilityPolicy configuredPolicy(
            UUID organizationId
    ) {

        return new GeographicCompatibilityPolicy(
                organizationId,
                OptionalDouble.of(5000.0),
                OptionalDouble.of(0.15),
                OptionalDouble.empty(),
                OptionalDouble.empty()
        );
    }
}