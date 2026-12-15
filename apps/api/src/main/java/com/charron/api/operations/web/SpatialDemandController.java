package com.charron.api.operations.web;

import com.charron.api.operations.application.SpatialDemandService;
import com.charron.api.operations.domain.SpatialDemandSnapshot;
import com.charron.api.operations.domain.SpatialDemandQuery;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/operations/spatial-demand",
        "/api/sandbox/workspaces/{sessionId}/operations/spatial-demand"
})
public class SpatialDemandController {

    private final SpatialDemandService spatialDemandService;

    private final OperationalAuthorizationService
            authorizationService;

    public SpatialDemandController(
            SpatialDemandService spatialDemandService,
            OperationalAuthorizationService authorizationService
    ) {

        this.spatialDemandService =
                Objects.requireNonNull(spatialDemandService);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @GetMapping
    @Transactional(readOnly = true)
    public SpatialDemandSnapshot analyze(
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

            @RequestParam("windowStart")
            Instant windowStart,

            @RequestParam("windowEnd")
            Instant windowEnd,

            @RequestParam(
                    name = "resolution",
                    defaultValue = "" + SpatialDemandQuery.DEFAULT_RESOLUTION
            )
            int resolution
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        OrganizationPermission.READ_OPERATIONAL_DATA
                );

        SpatialDemandQuery query;

        try {

            query = new SpatialDemandQuery(
                    windowStart,
                    windowEnd,
                    resolution
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage(),
                    exception
            );
        }

        return spatialDemandService.analyze(
                organizationId,
                query
        );
    }
}
