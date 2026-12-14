package com.charron.api.movement.web;

import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import com.charron.api.movement.application.DispatchAuthorizationConflictException;
import com.charron.api.movement.application.MovementNotFoundException;
import com.charron.api.movement.application.MovementService;
import com.charron.api.movement.application.MovementTransitionConflictException;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.ProblemDetail;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MovementLifecycleControllerTest {

    private final UUID organizationId = UUID.randomUUID();
    private final OperationalAuthorizationService authorizationService =
            new OperationalAuthorizationService();
    private final CharronNativePrincipal principal = new CharronNativePrincipal(UUID.randomUUID());


    private MovementService service;

    private MovementController controller;

    private MovementExceptionHandler exceptionHandler;

    private UUID authorizationId;

    private static final long OPERATIONAL_REVISION = 5L;

    @AfterEach
    void clearTenantContext() {

        TenantContextHolder.clear();
    }

    @BeforeEach
    void setUp() {

        TenantContextHolder.establish(
                new TenantContext(
                        principal.getUserId(),
                        organizationId,
                        UUID.randomUUID(),
                        OrganizationRole.OPERATOR,
                        Set.of(
                                OrganizationPermission.READ_OPERATIONAL_DATA,
                                OrganizationPermission.MANAGE_MOVEMENTS
                        )
                )
        );


        service = mock(MovementService.class);

        controller = new MovementController(service, authorizationService);

        exceptionHandler = new MovementExceptionHandler();

        authorizationId = UUID.randomUUID();
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private Movement plannedMovement() {

        return new Movement(
                UUID.randomUUID(),
                "MOV-LIFECYCLE-001",
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z"),
                MovementStatus.PLANNED,
                Instant.parse("2026-11-20T10:00:00Z"),
                Instant.parse("2026-11-20T10:00:00Z")
        );
    }

    private DispatchExecutionRequest dispatchRequest() {

        return new DispatchExecutionRequest(
                authorizationId,
                OPERATIONAL_REVISION
        );
    }

    // ========================================================
    // Test 1: Explicitly authorized dispatch
    // ========================================================

    @Test
    void dispatchesPlannedMovementWithBoundAuthorization() {

        Movement movement = plannedMovement();

        Movement dispatched =
                movement.transitionTo(
                        MovementStatus.DISPATCHED
                );

        when(
                service.dispatch(
                        organizationId, movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        ).thenReturn(dispatched);

        MovementResponse response =
                controller.dispatch(
                        organizationId, null, principal, movement.id(),
                        dispatchRequest()
                );

        assertEquals(
                MovementStatus.DISPATCHED,
                response.status()
        );

        assertEquals(
                movement.id(),
                response.id()
        );

        assertEquals(
                movement.reference(),
                response.reference()
        );

        verify(service).dispatch(
                organizationId, movement.id(),
                authorizationId,
                OPERATIONAL_REVISION
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Test 2: Start dispatched movement
    // ========================================================

    @Test
    void startsDispatchedMovement() {

        Movement movement = plannedMovement()
                .transitionTo(
                        MovementStatus.DISPATCHED
                );

        Movement started =
                movement.transitionTo(
                        MovementStatus.IN_TRANSIT
                );

        when(
                service.transition(
                        organizationId, movement.id(),
                        MovementStatus.IN_TRANSIT
                )
        ).thenReturn(started);

        MovementResponse response =
                controller.start(organizationId, null, principal, movement.id());

        assertEquals(
                MovementStatus.IN_TRANSIT,
                response.status()
        );

        verify(service).transition(
                organizationId, movement.id(),
                MovementStatus.IN_TRANSIT
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Test 3: Complete movement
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

        Movement completed =
                movement.transitionTo(
                        MovementStatus.COMPLETED
                );

        when(
                service.transition(
                        organizationId, movement.id(),
                        MovementStatus.COMPLETED
                )
        ).thenReturn(completed);

        MovementResponse response =
                controller.complete(organizationId, null, principal, movement.id());

        assertEquals(
                MovementStatus.COMPLETED,
                response.status()
        );

        verify(service).transition(
                organizationId, movement.id(),
                MovementStatus.COMPLETED
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Test 4: Cancel planned movement
    // ========================================================

    @Test
    void cancelsPlannedMovement() {

        Movement movement = plannedMovement();

        Movement cancelled =
                movement.transitionTo(
                        MovementStatus.CANCELLED
                );

        when(
                service.transition(
                        organizationId, movement.id(),
                        MovementStatus.CANCELLED
                )
        ).thenReturn(cancelled);

        MovementResponse response =
                controller.cancel(organizationId, null, principal, movement.id());

        assertEquals(
                MovementStatus.CANCELLED,
                response.status()
        );

        verify(service).transition(
                organizationId, movement.id(),
                MovementStatus.CANCELLED
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Test 5: Missing movement exception mapping
    // ========================================================

    @Test
    void mapsMissingMovementTo404() {

        UUID missingId = UUID.randomUUID();

        MovementNotFoundException exception =
                new MovementNotFoundException(missingId);

        ProblemDetail problem =
                exceptionHandler.handleNotFound(exception);

        assertEquals(
                404,
                problem.getStatus()
        );

        assertEquals(
                "Movement Not Found",
                problem.getTitle()
        );
    }

    // ========================================================
    // Test 6: Invalid transition exception mapping
    // ========================================================

    @Test
    void mapsInvalidTransitionTo409() {

        IllegalStateException exception =
                new IllegalStateException(
                        "Invalid movement transition: PLANNED -> COMPLETED"
                );

        ProblemDetail problem =
                exceptionHandler.handleInvalidTransition(
                        exception
                );

        assertEquals(
                409,
                problem.getStatus()
        );

        assertEquals(
                "Invalid Movement Transition",
                problem.getTitle()
        );

        assertTrue(
                problem.getDetail().contains(
                        "PLANNED -> COMPLETED"
                )
        );
    }

    // ========================================================
    // Test 7: Concurrent status update exception mapping
    // ========================================================

    @Test
    void mapsConcurrentUpdateTo409() {

        UUID movementId = UUID.randomUUID();

        MovementTransitionConflictException exception =
                new MovementTransitionConflictException(
                        movementId,
                        MovementStatus.PLANNED,
                        MovementStatus.DISPATCHED
                );

        ProblemDetail problem =
                exceptionHandler.handleTransitionConflict(
                        exception
                );

        assertEquals(
                409,
                problem.getStatus()
        );

        assertEquals(
                "Movement Transition Conflict",
                problem.getTitle()
        );
    }

    // ========================================================
    // Test 8: Dispatch persistence conflict propagation
    // ========================================================

    @Test
    void controllerPropagatesServiceConflict() {

        Movement movement = plannedMovement();

        MovementTransitionConflictException conflict =
                new MovementTransitionConflictException(
                        movement.id(),
                        MovementStatus.PLANNED,
                        MovementStatus.DISPATCHED
                );

        when(
                service.dispatch(
                        organizationId, movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        ).thenThrow(conflict);

        MovementTransitionConflictException result =
                assertThrows(
                        MovementTransitionConflictException.class,
                        () -> controller.dispatch(
                                organizationId, null, principal, movement.id(),
                                dispatchRequest()
                        )
                );

        assertSame(conflict, result);

        verify(service).dispatch(
                organizationId, movement.id(),
                authorizationId,
                OPERATIONAL_REVISION
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Test 9: Authorization conflict propagation
    // ========================================================

    @Test
    void controllerPropagatesAuthorizationConflict() {

        Movement movement = plannedMovement();

        DispatchAuthorizationConflictException conflict =
                new DispatchAuthorizationConflictException(
                        movement.id(),
                        "DISPATCH_AUTHORIZATION_STALE",
                        "Selected authorization is no longer current"
                );

        when(
                service.dispatch(
                        organizationId, movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        ).thenThrow(conflict);

        DispatchAuthorizationConflictException result =
                assertThrows(
                        DispatchAuthorizationConflictException.class,
                        () -> controller.dispatch(
                                organizationId, null, principal, movement.id(),
                                dispatchRequest()
                        )
                );

        assertSame(conflict, result);

        assertEquals(
                "DISPATCH_AUTHORIZATION_STALE",
                result.getCode()
        );

        assertEquals(
                movement.id(),
                result.getMovementId()
        );

        verify(service).dispatch(
                organizationId, movement.id(),
                authorizationId,
                OPERATIONAL_REVISION
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Test 10: Changed operational revision propagation
    // ========================================================

    @Test
    void controllerPropagatesChangedOperationalRevision() {

        Movement movement = plannedMovement();

        DispatchAuthorizationConflictException conflict =
                new DispatchAuthorizationConflictException(
                        movement.id(),
                        "OPERATIONAL_REVISION_CHANGED",
                        "Operational data changed during dispatch review"
                );

        when(
                service.dispatch(
                        organizationId, movement.id(),
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        ).thenThrow(conflict);

        DispatchAuthorizationConflictException result =
                assertThrows(
                        DispatchAuthorizationConflictException.class,
                        () -> controller.dispatch(
                                organizationId, null, principal, movement.id(),
                                dispatchRequest()
                        )
                );

        assertSame(conflict, result);

        assertEquals(
                "OPERATIONAL_REVISION_CHANGED",
                result.getCode()
        );

        verify(service).dispatch(
                organizationId, movement.id(),
                authorizationId,
                OPERATIONAL_REVISION
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Test 11: Missing authorization identifier
    // ========================================================

    @Test
    void rejectsRequestWithoutAuthorizationIdentifier() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DispatchExecutionRequest(
                        null,
                        OPERATIONAL_REVISION
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Test 12: Missing operational revision
    // ========================================================

    @Test
    void rejectsRequestWithoutOperationalRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DispatchExecutionRequest(
                        authorizationId,
                        null
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Test 13: Negative operational revision
    // ========================================================

    @Test
    void rejectsRequestWithNegativeOperationalRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DispatchExecutionRequest(
                        authorizationId,
                        -1L
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Test 14: Zero is a legitimate operational revision
    // ========================================================

    @Test
    void acceptsRequestWithZeroOperationalRevision() {

        DispatchExecutionRequest request =
                new DispatchExecutionRequest(
                        authorizationId,
                        0L
                );

        assertEquals(
                authorizationId,
                request.expectedAuthorizationId()
        );

        assertEquals(
                Long.valueOf(0L),
                request.expectedOperationalRevision()
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Test 15: Unknown movement propagation
    // ========================================================

    @Test
    void controllerPropagatesMissingMovement() {

        UUID missingId = UUID.randomUUID();

        MovementNotFoundException exception =
                new MovementNotFoundException(missingId);

        when(
                service.dispatch(
                        organizationId, missingId,
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        ).thenThrow(exception);

        MovementNotFoundException result =
                assertThrows(
                        MovementNotFoundException.class,
                        () -> controller.dispatch(
                                organizationId, null, principal, missingId,
                                dispatchRequest()
                        )
                );

        assertSame(exception, result);

        verify(service).dispatch(
                organizationId, missingId,
                authorizationId,
                OPERATIONAL_REVISION
        );

        verifyNoMoreInteractions(service);
    }
}
