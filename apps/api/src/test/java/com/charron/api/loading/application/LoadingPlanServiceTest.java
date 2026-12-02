package com.charron.api.loading.application;

import com.charron.api.loading.domain.LoadingPlan;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LoadingPlanServiceTest {

    private LoadingPlanRepository repository;
    private CargoSpaceOwnershipChecker ownershipChecker;
    private LoadingPlanEligibilityChecker eligibilityChecker;
    private LoadingMovementLock movementLock;
    private LoadingPlanService service;

    private UUID organizationId;
    private UUID movementId;
    private UUID equipmentId;
    private UUID cargoSpaceId;

    @BeforeEach
    void setUp() {

        repository = mock(LoadingPlanRepository.class);
        ownershipChecker = mock(CargoSpaceOwnershipChecker.class);
        eligibilityChecker = mock(LoadingPlanEligibilityChecker.class);
        movementLock = mock(LoadingMovementLock.class);

        service = new LoadingPlanService(
                repository,
                ownershipChecker,
                eligibilityChecker,
                movementLock
        );

        organizationId = UUID.randomUUID();
        movementId = UUID.randomUUID();
        equipmentId = UUID.randomUUID();
        cargoSpaceId = UUID.randomUUID();

        when(movementLock.acquire(organizationId, movementId))
                .thenReturn(true);

        when(eligibilityChecker.movementExists(
                organizationId, movementId
        )).thenReturn(true);

        when(eligibilityChecker.equipmentAssignedToMovement(
                organizationId, movementId, equipmentId
        )).thenReturn(true);

        when(ownershipChecker.belongsToEquipment(
                organizationId, cargoSpaceId, equipmentId
        )).thenReturn(true);
    }

    @Test
    void createsEligibleLoadingPlan() {

        LoadingPlan plan = service.create(
                organizationId, movementId, equipmentId, cargoSpaceId
        );

        assertNotNull(plan.id());
        assertEquals(movementId, plan.movementId());
        assertEquals(equipmentId, plan.equipmentId());
        assertEquals(cargoSpaceId, plan.cargoSpaceId());

        verify(repository).insert(organizationId, plan);
    }

    @Test
    void rejectsUnknownMovement() {

        when(movementLock.acquire(organizationId, movementId))
                .thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        organizationId,
                        movementId,
                        equipmentId,
                        cargoSpaceId
                )
        );

        verify(repository, never()).insert(any(), any());
        verifyNoInteractions(ownershipChecker);
        verifyNoInteractions(eligibilityChecker);
    }

    @Test
    void rejectsUnassignedEquipment() {

        when(eligibilityChecker.equipmentAssignedToMovement(
                organizationId, movementId, equipmentId
        )).thenReturn(false);

        assertThrows(
                IllegalStateException.class,
                () -> service.create(
                        organizationId,
                        movementId,
                        equipmentId,
                        cargoSpaceId
                )
        );

        verify(repository, never()).insert(any(), any());
    }

    @Test
    void rejectsCargoSpaceOwnedByOtherEquipment() {

        when(ownershipChecker.belongsToEquipment(
                organizationId, cargoSpaceId, equipmentId
        )).thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        organizationId,
                        movementId,
                        equipmentId,
                        cargoSpaceId
                )
        );

        verify(repository, never()).insert(any(), any());
    }

    @Test
    void rejectsDuplicateMovementCargoSpace() {

        when(repository.existsByMovementAndCargoSpace(
                organizationId, movementId, cargoSpaceId
        )).thenReturn(true);

        assertThrows(
                IllegalStateException.class,
                () -> service.create(
                        organizationId,
                        movementId,
                        equipmentId,
                        cargoSpaceId
                )
        );

        verify(repository, never()).insert(any(), any());
    }

    @Test
    void retrievesExistingPlan() {

        LoadingPlan plan = LoadingPlan.create(
                movementId, equipmentId, cargoSpaceId
        );

        when(repository.findById(organizationId, plan.id()))
                .thenReturn(Optional.of(plan));

        assertEquals(
                plan,
                service.getById(organizationId, plan.id())
        );
    }

    @Test
    void rejectsUnknownPlan() {

        UUID unknownId = UUID.randomUUID();

        when(repository.findById(organizationId, unknownId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getById(organizationId, unknownId)
        );
    }

    @Test
    void listsPlansForMovement() {

        LoadingPlan plan = LoadingPlan.create(
                movementId, equipmentId, cargoSpaceId
        );

        when(repository.findByMovementId(
                organizationId, movementId
        )).thenReturn(List.of(plan));

        assertEquals(
                List.of(plan),
                service.getByMovementId(organizationId, movementId)
        );
    }

    @Test
    void rejectsListingForUnknownMovement() {

        when(eligibilityChecker.movementExists(
                organizationId, movementId
        )).thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getByMovementId(
                        organizationId, movementId
                )
        );

        verify(repository, never())
                .findByMovementId(any(), any());
    }

    @Test
    void acquiresMovementLockBeforeValidationAndInsertion() {

        LoadingPlan plan = service.create(
                organizationId,
                movementId,
                equipmentId,
                cargoSpaceId
        );

        InOrder order = inOrder(
                movementLock,
                eligibilityChecker,
                ownershipChecker,
                repository
        );

        order.verify(movementLock)
                .acquire(organizationId, movementId);

        order.verify(eligibilityChecker)
                .equipmentAssignedToMovement(
                        organizationId,
                        movementId,
                        equipmentId
                );

        order.verify(ownershipChecker)
                .belongsToEquipment(
                        organizationId,
                        cargoSpaceId,
                        equipmentId
                );

        order.verify(repository)
                .existsByMovementAndCargoSpace(
                        organizationId,
                        movementId,
                        cargoSpaceId
                );

        order.verify(repository)
                .insert(organizationId, plan);
    }

    @Test
    void retrievesPlanWithoutAcquiringMovementLock() {

        LoadingPlan plan = LoadingPlan.create(
                movementId, equipmentId, cargoSpaceId
        );

        when(repository.findById(organizationId, plan.id()))
                .thenReturn(Optional.of(plan));

        assertEquals(
                plan,
                service.getById(organizationId, plan.id())
        );

        verifyNoInteractions(movementLock);
    }

    @Test
    void listsPlansWithoutAcquiringMovementLock() {

        when(repository.findByMovementId(
                organizationId, movementId
        )).thenReturn(List.of());

        assertTrue(
                service.getByMovementId(
                        organizationId, movementId
                ).isEmpty()
        );

        verifyNoInteractions(movementLock);
    }

    @Test
    void rejectsInvalidIdentifiersBeforeAcquiringLock() {

        assertThrows(
                InvalidLoadingPlanException.class,
                () -> service.create(
                        organizationId,
                        null,
                        equipmentId,
                        cargoSpaceId
                )
        );

        assertThrows(
                InvalidLoadingPlanException.class,
                () -> service.create(
                        organizationId,
                        movementId,
                        null,
                        cargoSpaceId
                )
        );

        assertThrows(
                InvalidLoadingPlanException.class,
                () -> service.create(
                        organizationId,
                        movementId,
                        equipmentId,
                        null
                )
        );

        verifyNoInteractions(movementLock);
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMovementFromAnotherOrganization() {

        UUID otherOrganizationId = UUID.randomUUID();

        when(movementLock.acquire(
                otherOrganizationId, movementId
        )).thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        otherOrganizationId,
                        movementId,
                        equipmentId,
                        cargoSpaceId
                )
        );

        verify(movementLock).acquire(
                otherOrganizationId, movementId
        );

        verify(repository, never()).insert(any(), any());
        verifyNoInteractions(ownershipChecker);
        verifyNoInteractions(eligibilityChecker);
    }
}