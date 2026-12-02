package com.charron.api.loading.api;

import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.loading.domain.LoadingPlan;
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
@RequestMapping("/api/organizations/{organizationId}")
public class LoadingPlanController {

    private final LoadingPlanService service;
    private final OrganizationAuthorizationService authorizationService;

    public LoadingPlanController(
            LoadingPlanService service,
            OrganizationAuthorizationService authorizationService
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
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @RequestBody CreateLoadingPlanRequest request
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                READ_OPERATIONAL_DATA
        );

        return service.getByMovementId(
                organizationId,
                movementId
        );
    }

    @GetMapping("/loading-plans/{planId}")
    public LoadingPlan getById(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID planId
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                READ_OPERATIONAL_DATA
        );

        return service.getById(
                organizationId,
                planId
        );
    }
}