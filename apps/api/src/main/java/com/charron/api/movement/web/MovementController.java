package com.charron.api.movement.web;

import com.charron.api.movement.application.MovementService;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementStatus;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/movements",
        "/api/sandbox/workspaces/{sessionId}/operations/movements"
})
public class MovementController {

    private final MovementService service;
    private final OperationalAuthorizationService authorizationService;

    public MovementController(
            MovementService service,
            OperationalAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping
    public ResponseEntity<MovementResponse> create(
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
            @RequestBody MovementCreationRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_MOVEMENTS
                );

        Movement movement = service.create(
                organizationId,
                request.reference(),
                request.origin(),
                request.destination(),
                request.plannedDeparture(),
                request.plannedArrival()
        );

        String operationalBase =
                requestedSandboxSessionId == null
                        ? "/api/organizations/" + organizationId
                        : "/api/sandbox/workspaces/"
                                + requestedSandboxSessionId
                                + "/operations";

        URI location = URI.create(
                operationalBase
                        + "/movements/" + movement.id()
        );

        return ResponseEntity.created(location)
                .body(MovementResponse.from(movement));
    }

    @GetMapping
    public List<MovementResponse> findAll(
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
            @AuthenticationPrincipal CharronPrincipal principal
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        return service.findAll(organizationId)
                .stream()
                .map(MovementResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<MovementResponse> findById(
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
            @PathVariable UUID id
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        return service.findById(organizationId, id)
                .map(MovementResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(
                        () -> ResponseEntity.notFound().build()
                );
    }

    @PostMapping("/{id}/dispatch")
    public MovementResponse dispatch(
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
            @PathVariable UUID id,
            @RequestBody DispatchExecutionRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_MOVEMENTS
                );

        Movement movement = service.dispatch(
                organizationId,
                id,
                request.expectedAuthorizationId(),
                request.expectedOperationalRevision()
        );

        return MovementResponse.from(movement);
    }

    @PostMapping("/{id}/start")
    public MovementResponse start(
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
            @PathVariable UUID id
    ) {

        return transition(
                requestedOrganizationId,
                requestedSandboxSessionId,
                principal,
                id,
                MovementStatus.IN_TRANSIT
        );
    }

    @PostMapping("/{id}/complete")
    public MovementResponse complete(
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
            @PathVariable UUID id
    ) {

        return transition(
                requestedOrganizationId,
                requestedSandboxSessionId,
                principal,
                id,
                MovementStatus.COMPLETED
        );
    }

    @PostMapping("/{id}/cancel")
    public MovementResponse cancel(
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
            @PathVariable UUID id
    ) {

        return transition(
                requestedOrganizationId,
                requestedSandboxSessionId,
                principal,
                id,
                MovementStatus.CANCELLED
        );
    }

    private MovementResponse transition(
            UUID requestedOrganizationId,
            UUID requestedSandboxSessionId,
            CharronPrincipal principal,
            UUID id,
            MovementStatus targetStatus
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_MOVEMENTS
                );

        Movement movement = service.transition(
                organizationId,
                id,
                targetStatus
        );

        return MovementResponse.from(movement);
    }
}