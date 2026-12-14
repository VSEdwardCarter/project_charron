package com.charron.api.movement.web;

import com.charron.api.movement.application.MovementEquipmentAssignmentService;
import com.charron.api.movement.domain.MovementEquipmentAssignment;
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
        "/api/organizations/{organizationId}/movements/{movementId}/equipment",
        "/api/sandbox/workspaces/{sessionId}/operations/movements/{movementId}/equipment"
})
public class MovementEquipmentAssignmentController {

    private final MovementEquipmentAssignmentService service;
    private final OperationalAuthorizationService authorizationService;

    public MovementEquipmentAssignmentController(
            MovementEquipmentAssignmentService service,
            OperationalAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping
    public ResponseEntity<MovementEquipmentAssignmentResponse> assign(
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
            @PathVariable UUID movementId,
            @RequestBody MovementEquipmentAssignmentRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_MOVEMENTS
                );

        if (request.equipmentId() == null || request.role() == null) {

            throw new IllegalArgumentException(
                    "Equipment ID and assignment role are required"
            );
        }

        MovementEquipmentAssignment assignment = service.assign(
                organizationId,
                movementId,
                request.equipmentId(),
                request.role()
        );

        String operationalBase =
                requestedSandboxSessionId == null
                        ? "/api/organizations/" + organizationId
                        : "/api/sandbox/workspaces/"
                                + requestedSandboxSessionId
                                + "/operations";

        URI location = URI.create(
                operationalBase
                        + "/movements/" + movementId
                        + "/equipment/" + assignment.id()
        );

        return ResponseEntity.created(location)
                .body(
                        MovementEquipmentAssignmentResponse.from(
                                assignment
                        )
                );
    }

    @GetMapping
    public ResponseEntity<List<MovementEquipmentAssignmentResponse>> findAll(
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
            @PathVariable UUID movementId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        List<MovementEquipmentAssignmentResponse> assignments =
                service.findByMovementId(
                                organizationId,
                                movementId
                        )
                        .stream()
                        .map(MovementEquipmentAssignmentResponse::from)
                        .toList();

        return ResponseEntity.ok(assignments);
    }
}