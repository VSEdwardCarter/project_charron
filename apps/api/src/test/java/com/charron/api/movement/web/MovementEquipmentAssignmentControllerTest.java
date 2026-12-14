package com.charron.api.movement.web;

import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import com.charron.api.movement.application.DuplicateMovementEquipmentAssignmentException;
import com.charron.api.movement.application.EquipmentNotFoundException;
import com.charron.api.movement.application.MovementEquipmentAssignmentService;
import com.charron.api.movement.application.MovementNotFoundException;
import com.charron.api.movement.domain.MovementEquipmentAssignment;
import com.charron.api.movement.domain.MovementEquipmentRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MovementEquipmentAssignmentControllerTest {

    private final UUID organizationId = UUID.randomUUID();
    private final OperationalAuthorizationService authorizationService =
            new OperationalAuthorizationService();
    private final CharronNativePrincipal principal = new CharronNativePrincipal(UUID.randomUUID());


    private MovementEquipmentAssignmentService service;
    private MovementEquipmentAssignmentController controller;
    private MovementEquipmentAssignmentExceptionHandler handler;

    private UUID movementId;
    private UUID equipmentId;
    private MovementEquipmentAssignment assignment;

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

        service = mock(MovementEquipmentAssignmentService.class);
        controller = new MovementEquipmentAssignmentController(service, authorizationService);
        handler = new MovementEquipmentAssignmentExceptionHandler();

        movementId = UUID.randomUUID();
        equipmentId = UUID.randomUUID();

        assignment = new MovementEquipmentAssignment(
                UUID.randomUUID(),
                movementId,
                equipmentId,
                MovementEquipmentRole.POWER_UNIT,
                Instant.parse("2026-12-01T15:00:00Z")
        );
    }

    @Test
    void createsEquipmentAssignment() {
        when(service.assign(
                organizationId, movementId,
                equipmentId,
                MovementEquipmentRole.POWER_UNIT
        )).thenReturn(assignment);

        MovementEquipmentAssignmentRequest request =
                new MovementEquipmentAssignmentRequest(
                        equipmentId,
                        MovementEquipmentRole.POWER_UNIT
                );

        ResponseEntity<MovementEquipmentAssignmentResponse> response =
                controller.assign(organizationId, null, principal, movementId, request);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertNotNull(response.getHeaders().getLocation());
        assertEquals(
                "/api/organizations/" + organizationId + "/movements/" + movementId
                        + "/equipment/" + assignment.id(),
                response.getHeaders().getLocation().toString()
        );

        assertNotNull(response.getBody());
        assertEquals(assignment.id(), response.getBody().id());
        assertEquals(equipmentId, response.getBody().equipmentId());
        assertEquals(
                MovementEquipmentRole.POWER_UNIT,
                response.getBody().role()
        );
    }

    @Test
    void retrievesEquipmentAssignments() {
        when(service.findByMovementId(organizationId, movementId))
                .thenReturn(List.of(assignment));

        ResponseEntity<List<MovementEquipmentAssignmentResponse>> response =
                controller.findAll(organizationId, null, principal, movementId);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(1, response.getBody().size());
        assertEquals(
                assignment.id(),
                response.getBody().getFirst().id()
        );
    }

    @Test
    void rejectsMissingEquipmentId() {
        MovementEquipmentAssignmentRequest request =
                new MovementEquipmentAssignmentRequest(
                        null,
                        MovementEquipmentRole.POWER_UNIT
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.assign(organizationId, null, principal, movementId, request)
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsMissingRole() {
        MovementEquipmentAssignmentRequest request =
                new MovementEquipmentAssignmentRequest(
                        equipmentId,
                        null
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.assign(organizationId, null, principal, movementId, request)
        );

        verifyNoInteractions(service);
    }

    @Test
    void handlesUnknownMovement() {
        ProblemDetail problem = handler.handleMovementNotFound(
                new MovementNotFoundException(movementId)
        );

        assertEquals(404, problem.getStatus());
        assertEquals("Movement Not Found", problem.getTitle());
    }

    @Test
    void handlesDuplicateAssignment() {
        ProblemDetail problem = handler.handleDuplicateAssignment(
                new DuplicateMovementEquipmentAssignmentException(
                        movementId,
                        equipmentId,
                        MovementEquipmentRole.POWER_UNIT
                )
        );

        assertEquals(409, problem.getStatus());
        assertEquals(
                "Duplicate Equipment Assignment",
                problem.getTitle()
        );
    }

    @Test
    void handlesInvalidAssignment() {
        ProblemDetail problem = handler.handleInvalidAssignment(
                new IllegalArgumentException(
                        "Equipment ID and assignment role are required"
                )
        );

        assertEquals(400, problem.getStatus());
        assertEquals(
                "Invalid Equipment Assignment",
                problem.getTitle()
        );
    }


    @Test
    void handlesUnknownEquipment() {
        ProblemDetail problem = handler.handleEquipmentNotFound(
                new EquipmentNotFoundException(equipmentId)
        );

        assertEquals(404, problem.getStatus());
        assertEquals("Equipment Not Found", problem.getTitle());
        assertTrue(problem.getDetail().contains(equipmentId.toString()));
    }

}
