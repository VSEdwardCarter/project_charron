package com.charron.api.handling.web;

import com.charron.api.handling.application.HandlingProfileService;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping({

        "/api/organizations/{organizationId}"
                + "/handling-duration-profile",

        "/api/organizations/{organizationId}"
                + "/locations/{locationId}"
                + "/handling-duration-profile",

        "/api/sandbox/workspaces/{sessionId}"
                + "/operations/handling-duration-profile",

        "/api/sandbox/workspaces/{sessionId}"
                + "/operations/locations/{locationId}"
                + "/handling-duration-profile"
})
public class HandlingProfileController {

    private final HandlingProfileService service;

    private final OperationalAuthorizationService
            authorizationService;

    public HandlingProfileController(

            HandlingProfileService service,

            OperationalAuthorizationService authorizationService

    ) {

        this.service = Objects.requireNonNull(
                service
        );

        this.authorizationService =
                Objects.requireNonNull(
                        authorizationService
                );
    }

    // ========================================================
    // Handling profile retrieval
    // ========================================================

    @GetMapping
    public HandlingProfileResponse get(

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

            @PathVariable(
                    name = "locationId",
                    required = false
            )
            UUID requestedLocationId,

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

        return HandlingProfileResponse.from(

                service.get(

                        organizationId,

                        Optional.ofNullable(
                                requestedLocationId
                        )
                )
        );
    }

    // ========================================================
    // Effective handling profile retrieval
    // ========================================================

    @GetMapping(params = "view=effective")
    public EffectiveHandlingProfileResponse getEffective(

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

            @PathVariable(
                    name = "locationId",
                    required = false
            )
            UUID requestedLocationId,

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

        return EffectiveHandlingProfileResponse.from(

                requestedLocationId,

                service.getEffective(

                        organizationId,

                        Optional.ofNullable(requestedLocationId)
                )
        );
    }

    // ========================================================
    // Handling profile replacement
    // ========================================================

    @PutMapping
    public HandlingProfileResponse save(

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

            @PathVariable(
                    name = "locationId",
                    required = false
            )
            UUID requestedLocationId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            HandlingProfileRequest request

    ) {

        UUID organizationId =
                authorizationService.requirePermission(

                        principal,

                        requestedOrganizationId,

                        requestedSandboxSessionId,

                        OrganizationPermission
                                .MANAGE_HANDLING_DURATION_PROFILES
                );

        if (request == null) {

            throw new IllegalArgumentException(
                    "Handling profile configuration is required"
            );
        }

        long expectedRevision =
                request.requireExpectedRevision();

        var configuration = request.toConfiguration(

                organizationId,

                Optional.ofNullable(
                        requestedLocationId
                )
        );

        var saved = service.save(

                organizationId,

                configuration,

                expectedRevision
        );

        return HandlingProfileResponse.from(saved);
    }
}