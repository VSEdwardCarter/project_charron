package com.charron.api.loading.api;

import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.loading.domain.LoadingPlan;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}",
        "/api/sandbox/workspaces/{sessionId}/operations"
})
public class LoadingPlanController {

    private final LoadingPlanService service;
    private final OperationalAuthorizationService authorizationService;

    public LoadingPlanController(
            LoadingPlanService service,
            OperationalAuthorizationService authorizationService
    ) {
        this.service = Objects.requireNonNull(service);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    public record CreateLoadingPlanRequest(
            UUID equipmentId,
            UUID cargoSpaceId
    ) {}

    @PostMapping("/movements/{movementId}/loading-plans")
    @ResponseStatus(HttpStatus.CREATED)
    public LoadingPlan create(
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
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @RequestBody CreateLoadingPlanRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_LOADING_PLANS
                );

        Objects.requireNonNull(request, "Request is required");

        return service.create(
                organizationId,
                movementId,
                request.equipmentId(),
                request.cargoSpaceId()
        );
    }

    @GetMapping("/movements/{movementId}/loading-plans")
    public List<LoadingPlan> listByMovement(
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
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        return service.getByMovementId(
                organizationId,
                movementId
        );
    }

    @GetMapping("/loading-plans/{planId}")
    public LoadingPlan getById(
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
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID planId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        return service.getById(
                organizationId,
                planId
        );
    }
}