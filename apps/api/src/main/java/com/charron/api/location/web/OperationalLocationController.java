package com.charron.api.location.web;

import com.charron.api.location.application.OperationalLocationService;
import com.charron.api.location.domain.OperationalLocation;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/locations",
        "/api/sandbox/workspaces/{sessionId}/operations/locations"
})
public class OperationalLocationController {

    private final OperationalLocationService service;

    private final OperationalAuthorizationService
            authorizationService;

    public OperationalLocationController(
            OperationalLocationService service,
            OperationalAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Operational location registration
    // ========================================================

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OperationalLocationResponse register(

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
            OperationalLocationRegistrationRequest request

    ) {

        UUID organizationId = authorize(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.MANAGE_LOCATIONS
        );

        if (request == null) {

            throw new IllegalArgumentException(
                    "Operational location registration is required"
            );
        }

        OperationalLocation location = service.register(
                organizationId,
                request.name(),
                request.locationType(),
                request.streetAddress(),
                request.streetAddressLine2(),
                request.city(),
                request.stateProvince(),
                request.postalCode(),
                request.countryCode(),
                request.toCoordinates()
        );

        return OperationalLocationResponse.from(location);
    }

    // ========================================================
    // Individual retrieval
    // ========================================================

    @GetMapping("/{locationId}")
    public OperationalLocationResponse findById(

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

            @PathVariable("locationId")
            UUID locationId,

            @AuthenticationPrincipal
            CharronPrincipal principal

    ) {

        UUID organizationId = authorize(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        return OperationalLocationResponse.from(
                service.findById(
                        organizationId,
                        locationId
                )
        );
    }

    // ========================================================
    // Paginated retrieval
    // ========================================================

    @GetMapping
    public List<OperationalLocationResponse> findPage(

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

            @RequestParam(
                    name = "limit",
                    defaultValue = "50"
            )
            int limit,

            @RequestParam(
                    name = "offset",
                    defaultValue = "0"
            )
            long offset

    ) {

        UUID organizationId = authorize(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        return service.findPage(
                        organizationId,
                        limit,
                        offset
                )
                .stream()
                .map(OperationalLocationResponse::from)
                .toList();
    }

    // ========================================================
    // Authoritative organization resolution
    // ========================================================

    private UUID authorize(
            CharronPrincipal principal,
            UUID requestedOrganizationId,
            UUID requestedSandboxSessionId,
            OrganizationPermission permission
    ) {

        return authorizationService.requirePermission(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                permission
        );
    }
}