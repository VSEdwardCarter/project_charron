package com.charron.api.movement.web;

import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import com.charron.api.movement.application.DuplicateMovementReferenceException;
import com.charron.api.movement.application.MovementService;
import com.charron.api.movement.domain.Movement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ProblemDetail;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MovementControllerTest {

    private final UUID organizationId = UUID.randomUUID();
    private final OperationalAuthorizationService authorizationService =
            new OperationalAuthorizationService();
    private final CharronNativePrincipal principal = new CharronNativePrincipal(UUID.randomUUID());


    private MovementService service;
    private MovementController controller;
    private MovementExceptionHandler exceptionHandler;

    private static final Instant DEPARTURE =
            Instant.parse("2026-12-01T08:00:00Z");

    private static final Instant ARRIVAL =
            Instant.parse("2026-12-02T08:00:00Z");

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
    }

    private Movement createMovement() {
        return Movement.plan(
                "MOV-001",
                "Denver, CO",
                "Dallas, TX",
                DEPARTURE,
                ARRIVAL
        );
    }

    @Test
    void createsMovement() {
        Movement movement = createMovement();

        when(service.create(
                eq(organizationId), eq("MOV-001"),
                eq("Denver, CO"),
                eq("Dallas, TX"),
                eq(DEPARTURE),
                eq(ARRIVAL)
        )).thenReturn(movement);

        MovementCreationRequest request =
                new MovementCreationRequest(
                        "MOV-001",
                        "Denver, CO",
                        "Dallas, TX",
                        DEPARTURE,
                        ARRIVAL
                );

        ResponseEntity<MovementResponse> response =
                controller.create(organizationId, null, principal, request);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals(
                "/api/organizations/" + organizationId + "/movements/" + movement.id(),
                response.getHeaders().getLocation().toString()
        );
        assertNotNull(response.getBody());
        assertEquals(movement.id(), response.getBody().id());
        assertEquals("MOV-001", response.getBody().reference());
    }

    @Test
    void listsMovements() {
        Movement movement = createMovement();

        when(service.findAll(organizationId)).thenReturn(List.of(movement));

        List<MovementResponse> response = controller.findAll(organizationId, null, principal);

        assertEquals(1, response.size());
        assertEquals(movement.id(), response.getFirst().id());
    }

    @Test
    void retrievesMovementById() {
        Movement movement = createMovement();

        when(service.findById(organizationId, movement.id()))
                .thenReturn(Optional.of(movement));

        ResponseEntity<MovementResponse> response =
                controller.findById(organizationId, null, principal, movement.id());

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(movement.id(), response.getBody().id());
    }

    @Test
    void returnsNotFoundForUnknownMovement() {
        UUID id = UUID.randomUUID();

        when(service.findById(organizationId, id)).thenReturn(Optional.empty());

        ResponseEntity<MovementResponse> response =
                controller.findById(organizationId, null, principal, id);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void mapsDuplicateReferenceToConflict() {
        ProblemDetail problem = exceptionHandler.handleDuplicate(
                new DuplicateMovementReferenceException("MOV-001")
        );

        assertEquals(409, problem.getStatus());
        assertEquals("Duplicate Movement Reference", problem.getTitle());
    }

    @Test
    void mapsInvalidMovementToBadRequest() {
        ProblemDetail problem = exceptionHandler.handleInvalid(
                new IllegalArgumentException("Invalid movement schedule")
        );

        assertEquals(400, problem.getStatus());
        assertEquals("Invalid Movement", problem.getTitle());
    }
}
