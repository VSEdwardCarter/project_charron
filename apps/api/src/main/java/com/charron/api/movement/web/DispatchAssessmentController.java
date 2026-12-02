package com.charron.api.movement.web;

import com.charron.api.movement.application.DispatchAssessment;
import com.charron.api.movement.application.DispatchAssessmentService;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.READ_OPERATIONAL_DATA;

@RestController
@RequestMapping("/api/organizations/{organizationId}/movements")
public class DispatchAssessmentController {

    private final DispatchAssessmentService service;
    private final OrganizationAuthorizationService authorizationService;

    public DispatchAssessmentController(
            DispatchAssessmentService service,
            OrganizationAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @GetMapping("/{id}/dispatch-assessment")
    public DispatchAssessment assess(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID id
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                READ_OPERATIONAL_DATA
        );

        return service.assess(
                organizationId,
                id
        );
    }
}