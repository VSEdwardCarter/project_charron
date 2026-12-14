package com.charron.api.movement.web;

import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import static com.charron.api.security.organization.domain.OrganizationPermission.READ_OPERATIONAL_DATA;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import com.charron.api.movement.application.DispatchAssessment;
import com.charron.api.movement.application.DispatchAssessmentService;
import com.charron.api.movement.application.MovementNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DispatchAssessmentControllerTest {

    private final UUID organizationId = UUID.randomUUID();
    private final OperationalAuthorizationService authorizationService =
            mock(OperationalAuthorizationService.class);
    private final CharronNativePrincipal principal = new CharronNativePrincipal(UUID.randomUUID());


    private DispatchAssessmentService service;
    private DispatchAssessmentController controller;
    private MovementExceptionHandler exceptionHandler;

    private UUID movementId;

    @BeforeEach
    void setUp() {
        service = mock(DispatchAssessmentService.class);
        controller = new DispatchAssessmentController(service, authorizationService);
        exceptionHandler = new MovementExceptionHandler();
        movementId = UUID.randomUUID();

        when(authorizationService.requirePermission(
                principal,
                organizationId,
                null,
                READ_OPERATIONAL_DATA
        )).thenReturn(organizationId);
    }


    @Test
    void returnsAssessmentWithoutFindings() {
        DispatchAssessment assessment = new DispatchAssessment(
                movementId,
                List.of()
        );

        when(service.assess(organizationId, movementId))
                .thenReturn(assessment);

        DispatchAssessment response = controller.assess(organizationId, null, principal, movementId);

        assertEquals(movementId, response.movementId());
        assertTrue(response.findings().isEmpty());
        assertFalse(response.hasBlockingFindings());

        verify(service).assess(organizationId, movementId);
    }

    @Test
    void returnsAssessmentWithBlockingFindings() {
        DispatchAssessment assessment = new DispatchAssessment(
                movementId,
                List.of(
                        new DispatchAssessment.Finding(
                                "LOADING_ARRANGEMENT_MISSING",
                                DispatchAssessment.Severity.BLOCKER,
                                "Loading arrangement has not been generated"
                        )
                )
        );

        when(service.assess(organizationId, movementId))
                .thenReturn(assessment);

        DispatchAssessment response =
                controller.assess(organizationId, null, principal, movementId);

        assertEquals(movementId, response.movementId());
        assertTrue(response.hasBlockingFindings());
        assertEquals(1, response.findings().size());
        assertEquals(
                "LOADING_ARRANGEMENT_MISSING",
                response.findings().getFirst().code()
        );

        verify(service).assess(organizationId, movementId);
    }

    @Test
    void propagatesMissingMovement() {
        when(service.assess(organizationId, movementId))
                .thenThrow(
                        new MovementNotFoundException(movementId)
                );

        assertThrows(
                MovementNotFoundException.class,
                () -> controller.assess(organizationId, null, principal, movementId)
        );
    }

    @Test
    void usesAuthoritativeSandboxOrganization() {

        UUID sessionId = UUID.randomUUID();
        UUID syntheticOrganizationId = UUID.randomUUID();

        when(authorizationService.requirePermission(
                principal,
                null,
                sessionId,
                READ_OPERATIONAL_DATA
        )).thenReturn(syntheticOrganizationId);

        DispatchAssessment assessment =
                new DispatchAssessment(
                        movementId,
                        List.of()
                );

        when(service.assess(
                syntheticOrganizationId,
                movementId
        )).thenReturn(assessment);

        assertEquals(
                assessment,
                controller.assess(
                        null,
                        sessionId,
                        principal,
                        movementId
                )
        );

        verify(service).assess(
                syntheticOrganizationId,
                movementId
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void rejectsUnauthorizedSandboxAssessment() {

        UUID sessionId = UUID.randomUUID();

        when(authorizationService.requirePermission(
                principal,
                null,
                sessionId,
                READ_OPERATIONAL_DATA
        )).thenThrow(
                new org.springframework.security.access.AccessDeniedException(
                        "Sandbox access denied"
                )
        );

        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> controller.assess(
                        null,
                        sessionId,
                        principal,
                        movementId
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void mapsMissingMovementTo404() {
        ProblemDetail problem = exceptionHandler.handleNotFound(
                new MovementNotFoundException(movementId)
        );

        assertEquals(404, problem.getStatus());
        assertEquals("Movement Not Found", problem.getTitle());
    }
}
