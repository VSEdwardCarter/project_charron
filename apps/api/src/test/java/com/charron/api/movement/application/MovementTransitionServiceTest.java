package com.charron.api.movement.application;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementStatus;
import com.charron.api.movement.domain.MovementDispatchAuthorization;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.InOrder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MovementTransitionServiceTest {

    private final UUID organizationId = UUID.randomUUID();

    private MovementRepository repository;

    private MovementDispatchAuthorizationService
            authorizationService;

    private MovementService service;

    private UUID authorizationId;

    private static final long OPERATIONAL_REVISION = 5L;

    @BeforeEach
    void setUp() {

        repository =
                mock(MovementRepository.class);

        authorizationService =
                mock(MovementDispatchAuthorizationService.class);

        service = new MovementService(
                repository,
                authorizationService
        );

        authorizationId = UUID.randomUUID();
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private Movement plannedMovement() {

        Instant now =
                Instant.parse("2026-11-20T10:00:00Z");

        return new Movement(
                UUID.randomUUID(),
                "MOV-TEST-001",
                "Denver, CO",
                "Colorado Springs, CO",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-01T12:00:00Z"),
                MovementStatus.PLANNED,
                now,
                now
        );
    }

    private void configureMovementLock(
            Movement movement
    ) {

        when(
                repository.findByIdForUpdate(
                        organizationId,
                        movement.id()
                )
        ).thenReturn(
                Optional.of(movement)
        );
    }

    private void configureCurrentAuthorization(
            Movement movement
    ) {

        MovementDispatchAuthorization authorization =
                new MovementDispatchAuthorization(
                        authorizationId,
                        movement.id(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        OPERATIONAL_REVISION,
                        Instant.parse("2026-12-01T07:00:00Z"),
                        "Movement approved for dispatch"
                );

        when(
                authorizationService.requireCurrentAuthorization(
                        organizationId,
                        movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        ).thenReturn(authorization);
    }

    private void configureSuccessfulStatusUpdate(
            Movement movement,
            MovementStatus targetStatus
    ) {

        when(
                repository.updateStatus(
                        eq(organizationId),
                        eq(movement.id()),
                        eq(movement.status()),
                        eq(targetStatus),
                        any(Instant.class)
                )
        ).thenReturn(true);
    }

    private Movement dispatch(
            Movement movement
    ) {

        return service.dispatch(
                organizationId,
                movement.id(),
                authorizationId,
                OPERATIONAL_REVISION
        );
    }

    private void assertNoStatusUpdate() {

        verify(repository, never())
                .updateStatus(
                        eq(organizationId),
                        any(),
                        any(),
                        any(),
                        any()
                );
    }

    private void assertNoUnboundAuthorizationLookup() {

        verify(authorizationService, never())
                .requireCurrentAuthorization(
                        eq(organizationId),
                        any(UUID.class)
                );
    }

    private void configureAuthorizationConflict(
            Movement movement,
            String code,
            String message
    ) {

        when(
                authorizationService.requireCurrentAuthorization(
                        organizationId,
                        movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        ).thenThrow(
                new DispatchAuthorizationConflictException(
                        movement.id(),
                        code,
                        message
                )
        );
    }

    private void assertAuthorizationConflict(
            Movement movement,
            String expectedCode
    ) {

        DispatchAuthorizationConflictException exception =
                assertThrows(
                        DispatchAuthorizationConflictException.class,
                        () -> dispatch(movement)
                );

        assertEquals(
                movement.id(),
                exception.getMovementId()
        );

        assertEquals(
                expectedCode,
                exception.getCode()
        );

        verify(authorizationService)
                .requireCurrentAuthorization(
                        organizationId,
                        movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                );

        assertNoUnboundAuthorizationLookup();

        assertNoStatusUpdate();
    }

    // ========================================================
    // Test 1: Explicitly authorized dispatch
    // ========================================================

    @Test
    void dispatchesAuthorizedPlannedMovement() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureCurrentAuthorization(movement);

        configureSuccessfulStatusUpdate(
                movement,
                MovementStatus.DISPATCHED
        );

        Movement result = dispatch(movement);

        assertEquals(
                MovementStatus.DISPATCHED,
                result.status()
        );

        assertEquals(
                movement.id(),
                result.id()
        );

        verify(repository)
                .findByIdForUpdate(
                        organizationId,
                        movement.id()
                );

        verify(authorizationService)
                .requireCurrentAuthorization(
                        organizationId,
                        movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                );

        verify(repository).updateStatus(
                eq(organizationId),
                eq(movement.id()),
                eq(MovementStatus.PLANNED),
                eq(MovementStatus.DISPATCHED),
                eq(result.updatedAt())
        );

        assertNoUnboundAuthorizationLookup();
    }

    // ========================================================
    // Test 2: Lock and authorization ordering
    // ========================================================

    @Test
    void validatesBoundAuthorizationBeforePersistingDispatch() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureCurrentAuthorization(movement);

        configureSuccessfulStatusUpdate(
                movement,
                MovementStatus.DISPATCHED
        );

        Movement result = dispatch(movement);

        InOrder order = inOrder(
                repository,
                authorizationService
        );

        order.verify(repository)
                .findByIdForUpdate(
                        organizationId,
                        movement.id()
                );

        order.verify(authorizationService)
                .requireCurrentAuthorization(
                        organizationId,
                        movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                );

        order.verify(repository)
                .updateStatus(
                        organizationId,
                        movement.id(),
                        MovementStatus.PLANNED,
                        MovementStatus.DISPATCHED,
                        result.updatedAt()
                );

        assertNoUnboundAuthorizationLookup();
    }

    // ========================================================
    // Test 3: Authorization not found
    // ========================================================

    @Test
    void rejectsDispatchWhenSelectedAuthorizationIsNotFound() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureAuthorizationConflict(
                movement,
                "DISPATCH_AUTHORIZATION_NOT_FOUND",
                "Selected authorization is not available"
        );

        assertAuthorizationConflict(
                movement,
                "DISPATCH_AUTHORIZATION_NOT_FOUND"
        );
    }

    // ========================================================
    // Test 4: Outdated authorization
    // ========================================================

    @Test
    void rejectsDispatchWithStaleAuthorization() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureAuthorizationConflict(
                movement,
                "DISPATCH_AUTHORIZATION_STALE",
                "Authorization does not match current operational revision"
        );

        assertAuthorizationConflict(
                movement,
                "DISPATCH_AUTHORIZATION_STALE"
        );
    }

    // ========================================================
    // Test 5: Readiness blockers
    // ========================================================

    @Test
    void rejectsDispatchWhenReadinessIsBlocked() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureAuthorizationConflict(
                movement,
                "DISPATCH_READINESS_BLOCKED",
                "Movement has outstanding dispatch blockers"
        );

        assertAuthorizationConflict(
                movement,
                "DISPATCH_READINESS_BLOCKED"
        );
    }

    // ========================================================
    // Test 6: Missing issued manifest
    // ========================================================

    @Test
    void rejectsDispatchWithoutIssuedManifest() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureAuthorizationConflict(
                movement,
                "MANIFEST_NOT_ISSUED",
                "No currently issued manifest exists"
        );

        assertAuthorizationConflict(
                movement,
                "MANIFEST_NOT_ISSUED"
        );
    }

    // ========================================================
    // Test 7: Start dispatched movement
    // ========================================================

    @Test
    void startsDispatchedMovement() {

        Movement dispatched = plannedMovement()
                .transitionTo(
                        MovementStatus.DISPATCHED
                );

        configureMovementLock(dispatched);

        configureSuccessfulStatusUpdate(
                dispatched,
                MovementStatus.IN_TRANSIT
        );

        Movement result = service.transition(
                organizationId,
                dispatched.id(),
                MovementStatus.IN_TRANSIT
        );

        assertEquals(
                MovementStatus.IN_TRANSIT,
                result.status()
        );

        verifyNoInteractions(authorizationService);
    }

    // ========================================================
    // Test 8: Complete movement
    // ========================================================

    @Test
    void completesMovementInTransit() {

        Movement movement = plannedMovement()
                .transitionTo(
                        MovementStatus.DISPATCHED
                )
                .transitionTo(
                        MovementStatus.IN_TRANSIT
                );

        configureMovementLock(movement);

        configureSuccessfulStatusUpdate(
                movement,
                MovementStatus.COMPLETED
        );

        Movement result = service.transition(
                organizationId,
                movement.id(),
                MovementStatus.COMPLETED
        );

        assertEquals(
                MovementStatus.COMPLETED,
                result.status()
        );

        verifyNoInteractions(authorizationService);
    }

    // ========================================================
    // Test 9: Cancel planned movement
    // ========================================================

    @Test
    void cancelsPlannedMovement() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureSuccessfulStatusUpdate(
                movement,
                MovementStatus.CANCELLED
        );

        Movement result = service.transition(
                organizationId,
                movement.id(),
                MovementStatus.CANCELLED
        );

        assertEquals(
                MovementStatus.CANCELLED,
                result.status()
        );

        verifyNoInteractions(authorizationService);
    }

    // ========================================================
    // Test 10: Invalid lifecycle transition
    // ========================================================

    @Test
    void rejectsInvalidTransitionWithoutUpdatingDatabase() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        assertThrows(
                IllegalStateException.class,
                () -> service.transition(
                        organizationId,
                        movement.id(),
                        MovementStatus.COMPLETED
                )
        );

        assertNoStatusUpdate();

        verifyNoInteractions(authorizationService);
    }

    // ========================================================
    // Test 11: Invalid dispatch lifecycle transition
    // ========================================================

    @Test
    void rejectsDispatchOfCancelledMovementBeforeAuthorization() {

        Movement movement = plannedMovement()
                .transitionTo(
                        MovementStatus.CANCELLED
                );

        configureMovementLock(movement);

        assertThrows(
                IllegalStateException.class,
                () -> dispatch(movement)
        );

        assertNoStatusUpdate();

        verifyNoInteractions(authorizationService);
    }

    // ========================================================
    // Test 12: Unknown movement
    // ========================================================

    @Test
    void rejectsMissingMovement() {

        UUID missingId = UUID.randomUUID();

        when(
                repository.findByIdForUpdate(organizationId, missingId)
        ).thenReturn(
                Optional.empty()
        );

        assertThrows(
                MovementNotFoundException.class,
                () -> service.dispatch(
                        organizationId,
                        missingId,
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        );

        assertNoStatusUpdate();

        verifyNoInteractions(authorizationService);
    }

    // ========================================================
    // Test 13: Conditional status update fails
    // ========================================================

    @Test
    void detectsConditionalStatusUpdateConflict() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureCurrentAuthorization(movement);

        when(
                repository.updateStatus(
                        eq(organizationId),
                        eq(movement.id()),
                        eq(MovementStatus.PLANNED),
                        eq(MovementStatus.DISPATCHED),
                        any(Instant.class)
                )
        ).thenReturn(false);

        assertThrows(
                MovementTransitionConflictException.class,
                () -> dispatch(movement)
        );

        verify(authorizationService)
                .requireCurrentAuthorization(
                        organizationId,
                        movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                );

        verify(repository)
                .updateStatus(
                        eq(organizationId),
                        eq(movement.id()),
                        eq(MovementStatus.PLANNED),
                        eq(MovementStatus.DISPATCHED),
                        any(Instant.class)
                );

        assertNoUnboundAuthorizationLookup();
    }

    // ========================================================
    // Test 14: Null target status
    // ========================================================

    @Test
    void rejectsNullTargetStatus() {

        Movement movement = plannedMovement();

        assertThrows(
                NullPointerException.class,
                () -> service.transition(
                        organizationId,
                        movement.id(),
                        null
                )
        );

        verifyNoInteractions(
                repository,
                authorizationService
        );
    }

    // ========================================================
    // Test 15: Null movement identifier in generic transition
    // ========================================================

    @Test
    void rejectsNullMovementId() {

        assertThrows(
                NullPointerException.class,
                () -> service.transition(
                        organizationId,
                        null,
                        MovementStatus.DISPATCHED
                )
        );

        verifyNoInteractions(
                repository,
                authorizationService
        );
    }

    // ========================================================
    // Test 16: Generic transition cannot bypass authorization
    // ========================================================

    @Test
    void rejectsUnboundDispatchThroughGenericTransition() {

        Movement movement = plannedMovement();

        DispatchAuthorizationConflictException exception =
                assertThrows(
                        DispatchAuthorizationConflictException.class,
                        () -> service.transition(
                                organizationId,
                                movement.id(),
                                MovementStatus.DISPATCHED
                        )
                );

        assertEquals(
                "DISPATCH_EXECUTION_CONTEXT_REQUIRED",
                exception.getCode()
        );

        assertEquals(
                movement.id(),
                exception.getMovementId()
        );

        verifyNoInteractions(
                repository,
                authorizationService
        );
    }

    // ========================================================
    // Test 17: Operational revision changed since review
    // ========================================================

    @Test
    void rejectsDispatchWhenOperationalRevisionHasChanged() {

        Movement movement = plannedMovement();

        configureMovementLock(movement);

        configureAuthorizationConflict(
                movement,
                "OPERATIONAL_REVISION_CHANGED",
                "Operational data changed during dispatch review"
        );

        assertAuthorizationConflict(
                movement,
                "OPERATIONAL_REVISION_CHANGED"
        );
    }

    // ========================================================
    // Test 18: Null authorization identifier
    // ========================================================

    @Test
    void rejectsDispatchWithNullAuthorizationIdentifier() {

        Movement movement = plannedMovement();

        assertThrows(
                NullPointerException.class,
                () -> service.dispatch(
                        organizationId,
                        movement.id(),
                        null,
                        OPERATIONAL_REVISION
                )
        );

        verifyNoInteractions(
                repository,
                authorizationService
        );
    }

    // ========================================================
    // Test 19: Negative operational revision
    // ========================================================

    @Test
    void rejectsDispatchWithNegativeOperationalRevision() {

        Movement movement = plannedMovement();

        assertThrows(
                IllegalArgumentException.class,
                () -> service.dispatch(
                        organizationId,
                        movement.id(),
                        authorizationId,
                        -1L
                )
        );

        verifyNoInteractions(
                repository,
                authorizationService
        );
    }

    // ========================================================
    // Test 20: Null movement identifier in dedicated dispatch
    // ========================================================

    @Test
    void rejectsDispatchWithNullMovementIdentifier() {

        assertThrows(
                NullPointerException.class,
                () -> service.dispatch(
                        organizationId,
                        null,
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        );

        verifyNoInteractions(
                repository,
                authorizationService
        );
    }

    // ========================================================
    // Test 21: Repeated dispatch
    // ========================================================

    @Test
    void rejectsRepeatedDispatchBeforeAuthorizationValidation() {

        Movement movement = plannedMovement()
                .transitionTo(
                        MovementStatus.DISPATCHED
                );

        configureMovementLock(movement);

        assertThrows(
                IllegalStateException.class,
                () -> dispatch(movement)
        );

        assertNoStatusUpdate();

        verifyNoInteractions(authorizationService);
    }
}
