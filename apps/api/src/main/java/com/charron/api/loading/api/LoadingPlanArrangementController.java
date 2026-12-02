package com.charron.api.loading.api;

import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;
import com.charron.api.loading.application.LoadingPlanArrangementService;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping(
        "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement"
)
public class LoadingPlanArrangementController {

    private final LoadingPlanArrangementGenerationService generationService;
    private final LoadingPlanArrangementService arrangementService;
    private final OrganizationAuthorizationService authorizationService;

    public LoadingPlanArrangementController(
            LoadingPlanArrangementGenerationService generationService,
            LoadingPlanArrangementService arrangementService,
            OrganizationAuthorizationService authorizationService
    ) {

        this.generationService =
                Objects.requireNonNull(generationService);

        this.arrangementService =
                Objects.requireNonNull(arrangementService);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping("/generate")
    public LoadingPlanArrangement generateAndSave(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID planId
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                MANAGE_LOADING_PLANS
        );

        return generationService.generateAndSave(
                organizationId,
                planId
        );
    }

    @GetMapping
    public ResponseEntity<LoadingPlanArrangement> getSavedArrangement(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID planId
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                READ_OPERATIONAL_DATA
        );

        return arrangementService.findByLoadingPlanId(
                        organizationId,
                        planId
                )
                .map(ResponseEntity::ok)
                .orElseGet(
                        () -> ResponseEntity.notFound().build()
                );
    }
}