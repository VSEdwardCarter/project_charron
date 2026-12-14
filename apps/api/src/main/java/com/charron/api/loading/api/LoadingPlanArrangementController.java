package com.charron.api.loading.api;

import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;
import com.charron.api.loading.application.LoadingPlanArrangementService;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement",
        "/api/sandbox/workspaces/{sessionId}/operations/loading-plans/{planId}/arrangement"
})
public class LoadingPlanArrangementController {

    private final LoadingPlanArrangementGenerationService generationService;
    private final LoadingPlanArrangementService arrangementService;
    private final OperationalAuthorizationService authorizationService;

    public LoadingPlanArrangementController(
            LoadingPlanArrangementGenerationService generationService,
            LoadingPlanArrangementService arrangementService,
            OperationalAuthorizationService authorizationService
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
                        MANAGE_LOADING_PLANS
                );

        return generationService.generateAndSave(
                organizationId,
                planId
        );
    }

    @GetMapping
    public ResponseEntity<LoadingPlanArrangement> getSavedArrangement(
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