package com.charron.api.movement.web;

import com.charron.api.movement.application.DispatchAssessment;
import com.charron.api.movement.application.DispatchAssessmentService;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.READ_OPERATIONAL_DATA;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/movements",
        "/api/sandbox/workspaces/{sessionId}/operations/movements"
})
public class DispatchAssessmentController {

    private final DispatchAssessmentService service;
    private final OperationalAuthorizationService authorizationService;

    public DispatchAssessmentController(
            DispatchAssessmentService service,
            OperationalAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @GetMapping("/{id}/dispatch-assessment")
    public DispatchAssessment assess(
            @PathVariable(name = "organizationId", required = false)
            UUID requestedOrganizationId,
            @PathVariable(name = "sessionId", required = false)
            UUID requestedSandboxSessionId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID id
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        return service.assess(
                organizationId,
                id
        );
    }
}