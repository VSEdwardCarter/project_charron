package com.charron.api.loading.api;

import com.charron.api.loading.application.InvalidLoadingPlanException;
import com.charron.api.loading.application.LoadingPlanCargoService;
import com.charron.api.loading.domain.LoadingPlanCargo;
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
        "/api/organizations/{organizationId}/loading-plans/{planId}/cargo",
        "/api/sandbox/workspaces/{sessionId}/operations/loading-plans/{planId}/cargo"
})
public class LoadingPlanCargoController {

    private final LoadingPlanCargoService service;
    private final OperationalAuthorizationService authorizationService;

    public LoadingPlanCargoController(
            LoadingPlanCargoService service,
            OperationalAuthorizationService authorizationService
    ) {
        this.service = Objects.requireNonNull(service);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    public record AddCargoRequest(
            UUID cargoId,
            Integer quantity
    ) {}

    public record UpdateQuantityRequest(
            Integer quantity
    ) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LoadingPlanCargo addCargo(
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
            @PathVariable UUID planId,
            @RequestBody AddCargoRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_LOADING_PLANS
                );

        if (request == null
                || request.cargoId() == null
                || request.quantity() == null) {

            throw new InvalidLoadingPlanException(
                    "Cargo ID and quantity are required"
            );
        }

        return service.addCargo(
                organizationId,
                planId,
                request.cargoId(),
                request.quantity()
        );
    }

    @GetMapping
    public List<LoadingPlanCargo> getCargo(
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

        return service.getCargo(
                organizationId,
                planId
        );
    }

    @PutMapping("/{cargoLineId}")
    public LoadingPlanCargo updateQuantity(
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
            @PathVariable UUID planId,
            @PathVariable UUID cargoLineId,
            @RequestBody UpdateQuantityRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_LOADING_PLANS
                );

        if (request == null || request.quantity() == null) {

            throw new InvalidLoadingPlanException(
                    "Cargo quantity is required"
            );
        }

        return service.updateQuantity(
                organizationId,
                planId,
                cargoLineId,
                request.quantity()
        );
    }

    @DeleteMapping("/{cargoLineId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeCargo(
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
            @PathVariable UUID planId,
            @PathVariable UUID cargoLineId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_LOADING_PLANS
                );

        service.removeCargo(
                organizationId,
                planId,
                cargoLineId
        );
    }
}