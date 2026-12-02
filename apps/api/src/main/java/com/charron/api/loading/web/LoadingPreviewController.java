package com.charron.api.loading.web;

import com.charron.api.loading.application.LoadingPreviewService;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.MANAGE_LOADING_PLANS;

@RestController
@RequestMapping("/api/organizations/{organizationId}/loading")
public class LoadingPreviewController {

    private final LoadingPreviewService previewService;
    private final OrganizationAuthorizationService authorizationService;

    public LoadingPreviewController(
            LoadingPreviewService previewService,
            OrganizationAuthorizationService authorizationService
    ) {

        this.previewService =
                Objects.requireNonNull(previewService);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping("/preview")
    public LoadingPreviewResponse preview(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @RequestBody LoadingPreviewRequest request
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                MANAGE_LOADING_PLANS
        );

        return previewService.preview(
                organizationId,
                request
        );
    }
}