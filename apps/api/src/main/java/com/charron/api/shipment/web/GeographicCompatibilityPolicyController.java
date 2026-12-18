package com.charron.api.shipment.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import com.charron.api.shipment.application.GeographicCompatibilityPolicyService;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/geographic-compatibility-policy",
        "/api/sandbox/workspaces/{sessionId}/operations/geographic-compatibility-policy"
})
public class GeographicCompatibilityPolicyController {

    private final GeographicCompatibilityPolicyService service;

    private final OperationalAuthorizationService authorizationService;

    public GeographicCompatibilityPolicyController(
            GeographicCompatibilityPolicyService service,
            OperationalAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Policy retrieval
    // ========================================================

    @GetMapping
    public GeographicCompatibilityPolicyResponse get(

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

        return GeographicCompatibilityPolicyResponse.from(
                service.get(organizationId)
        );
    }

    // ========================================================
    // Policy replacement
    // ========================================================

    @PutMapping
    public GeographicCompatibilityPolicyResponse save(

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
            GeographicCompatibilityPolicyRequest request

    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        OrganizationPermission
                                .MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY
                );

        if (request == null) {

            throw new IllegalArgumentException(
                    "Geographic compatibility policy is required"
            );
        }

        GeographicCompatibilityPolicySnapshot saved =
                service.save(
                        organizationId,
                        request.toPolicy(organizationId),
                        request.requireExpectedRevision()
                );

        return GeographicCompatibilityPolicyResponse.from(
                saved
        );
    }
}