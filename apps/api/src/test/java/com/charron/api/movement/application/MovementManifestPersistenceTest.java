package com.charron.api.movement.application;

import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.loading.application.LoadingCargoCatalogLookup;
import com.charron.api.loading.application.LoadingPlanArrangementRepository;
import com.charron.api.loading.application.LoadingPlanCargoRepository;
import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.loading.domain.LoadingPlan;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementManifest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MovementManifestPersistenceTest {

    private final UUID organizationId = UUID.randomUUID();

    private MovementRepository movementRepository;
    private MovementManifestRepository manifestRepository;
    private MovementEquipmentAssignmentRepository assignmentRepository;
    private EquipmentRepository equipmentRepository;
    private LoadingPlanService loadingPlanService;
    private LoadingPlanCargoRepository cargoRepository;
    private LoadingCargoCatalogLookup cargoCatalog;
    private LoadingPlanArrangementRepository arrangementRepository;

    private MovementManifestService service;
    private Movement movement;

    @BeforeEach
    void setUp() {

        movementRepository = mock(MovementRepository.class);
        manifestRepository = mock(MovementManifestRepository.class);
        assignmentRepository =
                mock(MovementEquipmentAssignmentRepository.class);
        equipmentRepository = mock(EquipmentRepository.class);
        loadingPlanService = mock(LoadingPlanService.class);
        cargoRepository = mock(LoadingPlanCargoRepository.class);
        cargoCatalog = mock(LoadingCargoCatalogLookup.class);
        arrangementRepository =
                mock(LoadingPlanArrangementRepository.class);

        service = new MovementManifestService(
                movementRepository,
                manifestRepository,
                assignmentRepository,
                equipmentRepository,
                loadingPlanService,
                cargoRepository,
                cargoCatalog,
                arrangementRepository
        );

        movement = Movement.plan(
                "TEST-MANIFEST-PERSISTENCE",
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        when(movementRepository.findById(organizationId, movement.id()))
                .thenReturn(Optional.of(movement));

        when(movementRepository.findByIdForUpdate(organizationId, movement.id()))
                .thenReturn(Optional.of(movement));

        when(assignmentRepository.findByMovementId(organizationId, movement.id()))
                .thenReturn(List.of());

        when(loadingPlanService.getByMovementId(organizationId, movement.id()))
                .thenReturn(List.of());
    }

    @Test
    void allocatesFirstManifestVersion() {

        when(manifestRepository.findLatestVersion(organizationId, movement.id()))
                .thenReturn(0);

        MovementManifest manifest =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(1, manifest.version());
        assertEquals(movement.id(), manifest.movementId());

        verify(manifestRepository).save(organizationId, manifest);
    }

    @Test
    void incrementsExistingManifestVersion() {

        when(manifestRepository.findLatestVersion(organizationId, movement.id()))
                .thenReturn(4);

        MovementManifest manifest =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(5, manifest.version());

        verify(manifestRepository).save(organizationId, manifest);
    }

    @Test
    void generatesDistinctManifestIdentities() {

        when(manifestRepository.findLatestVersion(organizationId, movement.id()))
                .thenReturn(0, 1);

        MovementManifest first =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest second =
                service.generateAndPersist(organizationId, movement.id());

        assertNotEquals(first.id(), second.id());

        assertEquals(1, first.version());
        assertEquals(2, second.version());

        verify(manifestRepository).save(organizationId, first);
        verify(manifestRepository).save(organizationId, second);
    }

    @Test
    void acquiresMovementLockBeforeAllocatingVersion() {

        when(manifestRepository.findLatestVersion(organizationId, movement.id()))
                .thenReturn(0);

        MovementManifest manifest =
                service.generateAndPersist(organizationId, movement.id());

        InOrder order = inOrder(
                movementRepository,
                manifestRepository
        );

        order.verify(movementRepository)
                .findByIdForUpdate(organizationId, movement.id());

        order.verify(manifestRepository)
                .findLatestVersion(organizationId, movement.id());

        order.verify(manifestRepository)
                .save(organizationId, manifest);
    }

    @Test
    void persistsCompleteMovementDetails() {

        MovementManifest manifest =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(movement.id(), manifest.movementId());

        assertEquals(
                movement.reference(),
                manifest.movementReference()
        );

        assertEquals(movement.origin(), manifest.origin());
        assertEquals(movement.destination(), manifest.destination());

        assertEquals(
                movement.plannedDeparture(),
                manifest.plannedDeparture()
        );

        assertEquals(
                movement.plannedArrival(),
                manifest.plannedArrival()
        );

        assertNotNull(manifest.id());
        assertNotNull(manifest.generatedAt());

        verify(manifestRepository).save(organizationId, manifest);
    }

    @Test
    void draftGenerationDoesNotPersistManifest() {

        MovementManifest draft =
                service.generateDraft(organizationId, movement.id());

        assertNotNull(draft);

        verifyNoInteractions(manifestRepository);

        verify(movementRepository, never())
                .findByIdForUpdate(eq(organizationId), any(UUID.class));
    }

    @Test
    void rejectsPersistenceForUnknownMovement() {

        UUID unknownMovementId = UUID.randomUUID();

        when(movementRepository.findByIdForUpdate(organizationId, unknownMovementId))
                .thenReturn(Optional.empty());

        assertThrows(
                MovementNotFoundException.class,
                () -> service.generateAndPersist(organizationId, unknownMovementId)
        );

        verifyNoInteractions(manifestRepository);
    }

    @Test
    void doesNotPersistWhenSnapshotGenerationFails() {

        LoadingPlan plan = LoadingPlan.create(
                movement.id(),
                UUID.randomUUID(),
                UUID.randomUUID()
        );

        when(loadingPlanService.getByMovementId(organizationId, movement.id()))
                .thenReturn(List.of(plan));

        when(cargoRepository.findByLoadingPlanId(organizationId, plan.id()))
                .thenReturn(List.of());

        when(arrangementRepository.findByLoadingPlanId(organizationId, plan.id()))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                () -> service.generateAndPersist(organizationId, movement.id())
        );

        verify(manifestRepository, never())
                .save(eq(organizationId), any(MovementManifest.class));
    }

    @Test
    void preventsManifestVersionOverflow() {

        when(manifestRepository.findLatestVersion(organizationId, movement.id()))
                .thenReturn(Integer.MAX_VALUE);

        assertThrows(
                ArithmeticException.class,
                () -> service.generateAndPersist(organizationId, movement.id())
        );

        verify(manifestRepository, never())
                .save(eq(organizationId), any(MovementManifest.class));
    }

    @Test
    void rejectsNullMovementIdentity() {

        assertThrows(
                NullPointerException.class,
                () -> service.generateAndPersist(organizationId, null)
        );

        verifyNoInteractions(manifestRepository);
        verifyNoInteractions(movementRepository);
    }
}
