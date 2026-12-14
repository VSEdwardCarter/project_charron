package com.charron.api.loading.web;

import com.charron.api.loading.application.LoadingPreviewService;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.MANAGE_LOADING_PLANS;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/loading",
        "/api/sandbox/workspaces/{sessionId}/operations/loading"
})
public class LoadingPreviewController {

    private final LoadingPreviewService previewService;
    private final OperationalAuthorizationService authorizationService;

    public LoadingPreviewController(
            LoadingPreviewService previewService,
            OperationalAuthorizationService authorizationService
    ) {

        this.previewService =
                Objects.requireNonNull(previewService);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping("/preview")
    public LoadingPreviewResponse preview(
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
            @RequestBody LoadingPreviewRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_LOADING_PLANS
                );

        return previewService.preview(
                organizationId,
                request
        );
    }
}