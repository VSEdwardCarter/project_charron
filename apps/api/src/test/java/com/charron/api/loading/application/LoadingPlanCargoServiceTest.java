package com.charron.api.loading.application;

import com.charron.api.loading.domain.LoadingPlan;
import com.charron.api.loading.domain.LoadingPlanCargo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoadingPlanCargoServiceTest {

    private LoadingPlanCargoRepository cargoRepository;
    private LoadingPlanService loadingPlanService;
    private LoadingMovementLock movementLock;
    private LoadingCargoCatalogLookup catalogLookup;
    private LoadingPlanCargoService service;

    private LoadingPlan plan;

    private UUID organizationId;
    private UUID planId;
    private UUID cargoId;
    private UUID movementId;

    @BeforeEach
    void setUp() {

        cargoRepository = mock(LoadingPlanCargoRepository.class);
        loadingPlanService = mock(LoadingPlanService.class);
        movementLock = mock(LoadingMovementLock.class);
        catalogLookup = mock(LoadingCargoCatalogLookup.class);

        service = new LoadingPlanCargoService(
                cargoRepository,
                loadingPlanService,
                movementLock,
                catalogLookup
        );

        organizationId = UUID.randomUUID();
        movementId = UUID.randomUUID();
        cargoId = UUID.randomUUID();

        plan = LoadingPlan.create(
                movementId,
                UUID.randomUUID(),
                UUID.randomUUID()
        );

        planId = plan.id();

        when(loadingPlanService.getById(
                organizationId, planId
        )).thenReturn(plan);

        when(movementLock.acquire(
                organizationId, movementId
        )).thenReturn(true);

        when(catalogLookup.findById(
                organizationId, cargoId
        )).thenReturn(Optional.of(
                new LoadingCargoCatalogLookup.CargoDetails(
                        cargoId,
                        "Test Cargo",
                        1200L,
                        1000L,
                        1500L,
                        500000L
                )
        ));
    }

    @Test
    void addsCargoToExistingPlan() {

        LoadingPlanCargo result = service.addCargo(
                organizationId, planId, cargoId, 3
        );

        assertEquals(planId, result.loadingPlanId());
        assertEquals(cargoId, result.cargoId());
        assertEquals(3, result.quantity());

        verify(cargoRepository).insert(organizationId, result);
    }

    @Test
    void rejectsDuplicateCargo() {

        when(cargoRepository.existsByLoadingPlanAndCargo(
                organizationId, planId, cargoId
        )).thenReturn(true);

        assertThrows(
                LoadingPlanConflictException.class,
                () -> service.addCargo(
                        organizationId, planId, cargoId, 3
                )
        );

        verify(cargoRepository, never())
                .insert(any(), any());
    }

    @Test
    void rejectsZeroQuantity() {

        assertThrows(
                InvalidLoadingPlanException.class,
                () -> service.addCargo(
                        organizationId, planId, cargoId, 0
                )
        );

        verify(cargoRepository, never())
                .insert(any(), any());

        verifyNoInteractions(movementLock);
    }

    @Test
    void rejectsUnknownLoadingPlan() {

        when(loadingPlanService.getById(
                organizationId, planId
        )).thenThrow(new LoadingPlanNotFoundException(
                "Loading plan does not exist"
        ));

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.addCargo(
                        organizationId, planId, cargoId, 3
                )
        );

        verify(cargoRepository, never())
                .insert(any(), any());

        verifyNoInteractions(movementLock);
    }

    @Test
    void listsCargoForPlan() {

        LoadingPlanCargo line =
                LoadingPlanCargo.create(planId, cargoId, 2);

        when(cargoRepository.findByLoadingPlanId(
                organizationId, planId
        )).thenReturn(List.of(line));

        assertEquals(
                List.of(line),
                service.getCargo(organizationId, planId)
        );
    }

    @Test
    void updatesQuantity() {

        LoadingPlanCargo existing =
                LoadingPlanCargo.create(planId, cargoId, 2);

        when(cargoRepository.findById(
                organizationId, existing.id()
        )).thenReturn(Optional.of(existing));

        LoadingPlanCargo updated = service.updateQuantity(
                organizationId,
                planId,
                existing.id(),
                5
        );

        assertEquals(5, updated.quantity());
        assertEquals(existing.id(), updated.id());

        verify(cargoRepository)
                .updateQuantity(organizationId, updated);
    }

    @Test
    void rejectsUpdatingCargoFromAnotherPlan() {

        LoadingPlanCargo otherPlanCargo =
                LoadingPlanCargo.create(
                        UUID.randomUUID(),
                        cargoId,
                        2
                );

        when(cargoRepository.findById(
                organizationId, otherPlanCargo.id()
        )).thenReturn(Optional.of(otherPlanCargo));

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.updateQuantity(
                        organizationId,
                        planId,
                        otherPlanCargo.id(),
                        5
                )
        );

        verify(cargoRepository, never())
                .updateQuantity(any(), any());
    }

    @Test
    void removesCargoFromPlan() {

        LoadingPlanCargo line =
                LoadingPlanCargo.create(planId, cargoId, 2);

        when(cargoRepository.findById(
                organizationId, line.id()
        )).thenReturn(Optional.of(line));

        service.removeCargo(
                organizationId, planId, line.id()
        );

        verify(cargoRepository)
                .deleteById(organizationId, line.id());
    }

    @Test
    void rejectsRemovingCargoFromAnotherPlan() {

        LoadingPlanCargo otherPlanCargo =
                LoadingPlanCargo.create(
                        UUID.randomUUID(),
                        cargoId,
                        2
                );

        when(cargoRepository.findById(
                organizationId, otherPlanCargo.id()
        )).thenReturn(Optional.of(otherPlanCargo));

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.removeCargo(
                        organizationId,
                        planId,
                        otherPlanCargo.id()
                )
        );

        verify(cargoRepository, never())
                .deleteById(any(), any());
    }

    @Test
    void acquiresMovementLockBeforeAddingCargo() {

        LoadingPlanCargo result = service.addCargo(
                organizationId, planId, cargoId, 3
        );

        InOrder order = inOrder(
                loadingPlanService,
                movementLock,
                cargoRepository
        );

        order.verify(loadingPlanService)
                .getById(organizationId, planId);

        order.verify(movementLock)
                .acquire(organizationId, movementId);

        order.verify(cargoRepository)
                .existsByLoadingPlanAndCargo(
                        organizationId,
                        planId,
                        cargoId
                );

        order.verify(cargoRepository)
                .insert(organizationId, result);

        verify(catalogLookup).findById(
                organizationId, cargoId
        );
    }

    @Test
    void acquiresMovementLockBeforeUpdatingQuantity() {

        LoadingPlanCargo existing =
                LoadingPlanCargo.create(planId, cargoId, 2);

        when(cargoRepository.findById(
                organizationId, existing.id()
        )).thenReturn(Optional.of(existing));

        LoadingPlanCargo updated = service.updateQuantity(
                organizationId,
                planId,
                existing.id(),
                5
        );

        InOrder order = inOrder(
                loadingPlanService,
                movementLock,
                cargoRepository
        );

        order.verify(loadingPlanService)
                .getById(organizationId, planId);

        order.verify(movementLock)
                .acquire(organizationId, movementId);

        order.verify(cargoRepository)
                .findById(organizationId, existing.id());

        order.verify(cargoRepository)
                .updateQuantity(organizationId, updated);
    }

    @Test
    void acquiresMovementLockBeforeRemovingCargo() {

        LoadingPlanCargo line =
                LoadingPlanCargo.create(planId, cargoId, 2);

        when(cargoRepository.findById(
                organizationId, line.id()
        )).thenReturn(Optional.of(line));

        service.removeCargo(
                organizationId, planId, line.id()
        );

        InOrder order = inOrder(
                loadingPlanService,
                movementLock,
                cargoRepository
        );

        order.verify(loadingPlanService)
                .getById(organizationId, planId);

        order.verify(movementLock)
                .acquire(organizationId, movementId);

        order.verify(cargoRepository)
                .findById(organizationId, line.id());

        order.verify(cargoRepository)
                .deleteById(organizationId, line.id());
    }

    @Test
    void retrievesCargoWithoutAcquiringMovementLock() {

        when(cargoRepository.findByLoadingPlanId(
                organizationId, planId
        )).thenReturn(List.of());

        assertTrue(
                service.getCargo(
                        organizationId, planId
                ).isEmpty()
        );

        verifyNoInteractions(movementLock);
    }

    @Test
    void rejectsCargoAdditionWhenMovementCannotBeLocked() {

        when(movementLock.acquire(
                organizationId, movementId
        )).thenReturn(false);

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.addCargo(
                        organizationId,
                        planId,
                        cargoId,
                        3
                )
        );

        verifyNoInteractions(cargoRepository);
    }

    @Test
    void rejectsQuantityUpdateWhenMovementCannotBeLocked() {

        when(movementLock.acquire(
                organizationId, movementId
        )).thenReturn(false);

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.updateQuantity(
                        organizationId,
                        planId,
                        UUID.randomUUID(),
                        5
                )
        );

        verifyNoInteractions(cargoRepository);
    }

    @Test
    void rejectsCargoRemovalWhenMovementCannotBeLocked() {

        when(movementLock.acquire(
                organizationId, movementId
        )).thenReturn(false);

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.removeCargo(
                        organizationId,
                        planId,
                        UUID.randomUUID()
                )
        );

        verifyNoInteractions(cargoRepository);
    }

    @Test
    void rejectsInvalidQuantityBeforeAcquiringMovementLock() {

        assertThrows(
                InvalidLoadingPlanException.class,
                () -> service.updateQuantity(
                        organizationId,
                        planId,
                        UUID.randomUUID(),
                        0
                )
        );

        verifyNoInteractions(movementLock);
        verifyNoInteractions(cargoRepository);
    }

    @Test
    void rejectsCargoNotOwnedByOrganization() {

        when(catalogLookup.findById(
                organizationId, cargoId
        )).thenReturn(Optional.empty());

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.addCargo(
                        organizationId, planId, cargoId, 3
                )
        );

        verify(catalogLookup).findById(
                organizationId, cargoId
        );

        verify(cargoRepository, never())
                .insert(any(), any());
    }
}