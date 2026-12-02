package com.charron.api.loading.api;

import com.charron.api.loading.application.InvalidLoadingPlanException;
import com.charron.api.loading.application.LoadingPlanCargoService;
import com.charron.api.loading.domain.LoadingPlanCargo;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping(
        "/api/organizations/{organizationId}/loading-plans/{planId}/cargo"
)
public class LoadingPlanCargoController {

    private final LoadingPlanCargoService service;
    private final OrganizationAuthorizationService authorizationService;

    public LoadingPlanCargoController(
            LoadingPlanCargoService service,
            OrganizationAuthorizationService authorizationService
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
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID planId,
            @RequestBody AddCargoRequest request
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID planId
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                READ_OPERATIONAL_DATA
        );

        return service.getCargo(
                organizationId,
                planId
        );
    }

    @PutMapping("/{cargoLineId}")
    public LoadingPlanCargo updateQuantity(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID planId,
            @PathVariable UUID cargoLineId,
            @RequestBody UpdateQuantityRequest request
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID planId,
            @PathVariable UUID cargoLineId
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                MANAGE_LOADING_PLANS
        );

        service.removeCargo(
                organizationId,
                planId,
                cargoLineId
        );
    }
}