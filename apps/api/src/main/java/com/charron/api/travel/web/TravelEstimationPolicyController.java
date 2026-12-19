package com.charron.api.travel.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import com.charron.api.travel.application.TravelEstimationPolicyService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;

import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({

        "/api/organizations/{organizationId}/travel-estimation-policy",

        "/api/sandbox/workspaces/{sessionId}/operations/travel-estimation-policy"
})
public class TravelEstimationPolicyController {

    private final TravelEstimationPolicyService service;

    private final OperationalAuthorizationService authorizationService;

    public TravelEstimationPolicyController(

            TravelEstimationPolicyService service,

            OperationalAuthorizationService authorizationService

    ) {

        this.service =
                Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Retrieve configured and effective policy
    // ========================================================

    @GetMapping
    public TravelEstimationPolicyResponse get(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSandboxSessionId,

            @AuthenticationPrincipal
            CharronPrincipal principal

    ) {

        UUID organizationId =
                authorizationService.requirePermission(

                        principal,

                        requestedOrganizationId,

                        requestedSandboxSessionId,

                        OrganizationPermission.READ_OPERATIONAL_DATA
                );

        return TravelEstimationPolicyResponse.from(

                service.get(organizationId)
        );
    }

    // ========================================================
    // Configure or clear organization policy
    // ========================================================

    @PutMapping
    public TravelEstimationPolicyResponse save(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSandboxSessionId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            JsonNode body

    ) {

        UUID organizationId =
                authorizationService.requirePermission(

                        principal,

                        requestedOrganizationId,

                        requestedSandboxSessionId,

                        OrganizationPermission
                                .MANAGE_TRAVEL_ESTIMATION_POLICY
                );

        var request =
                TravelEstimationPolicyRequest.from(body);

        var saved = service.save(

                organizationId,

                request.toPolicy(organizationId),

                request.expectedPolicyRevision()
        );

        return TravelEstimationPolicyResponse.from(saved);
    }
}