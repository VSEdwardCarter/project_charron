package com.charron.api.loading.api;

import com.charron.api.loading.application.LoadingPlanArrangementFreshnessService;
import com.charron.api.loading.application.LoadingPlanArrangementService;
import com.charron.api.loading.application.LoadingPlanConflictException;
import com.charron.api.loading.application.LoadingPlanNotFoundException;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.READ_OPERATIONAL_DATA;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/current",
        "/api/sandbox/workspaces/{sessionId}/operations/loading-plans/{planId}/arrangement/current"
})
public class LoadingPlanCurrentArrangementController {

    private final LoadingPlanArrangementService arrangementService;
    private final LoadingPlanArrangementFreshnessService freshnessService;
    private final OperationalAuthorizationService authorizationService;

    public LoadingPlanCurrentArrangementController(
            LoadingPlanArrangementService arrangementService,
            LoadingPlanArrangementFreshnessService freshnessService,
            OperationalAuthorizationService authorizationService
    ) {

        this.arrangementService =
                Objects.requireNonNull(arrangementService);

        this.freshnessService =
                Objects.requireNonNull(freshnessService);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @GetMapping
    public LoadingPlanArrangement getCurrentArrangement(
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

        LoadingPlanArrangement arrangement =
                arrangementService.findByLoadingPlanId(
                                organizationId,
                                planId
                        )
                        .orElseThrow(() ->
                                new LoadingPlanNotFoundException(
                                        "No saved arrangement exists for loading plan: "
                                                + planId
                                )
                        );

        if (!freshnessService.isCurrent(
                organizationId,
                arrangement
        )) {

            throw new LoadingPlanConflictException(
                    "The saved arrangement is outdated. "
                            + "Regenerate the loading arrangement "
                            + "using the current cargo assignments."
            );
        }

        return arrangement;
    }
}