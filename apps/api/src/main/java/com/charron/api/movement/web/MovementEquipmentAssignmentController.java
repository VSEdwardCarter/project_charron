package com.charron.api.movement.web;

import com.charron.api.movement.application.MovementEquipmentAssignmentService;
import com.charron.api.movement.domain.MovementEquipmentAssignment;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping(
        "/api/organizations/{organizationId}/movements/{movementId}/equipment"
)
public class MovementEquipmentAssignmentController {

    private final MovementEquipmentAssignmentService service;
    private final OrganizationAuthorizationService authorizationService;

    public MovementEquipmentAssignmentController(
            MovementEquipmentAssignmentService service,
            OrganizationAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping
    public ResponseEntity<MovementEquipmentAssignmentResponse> assign(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @RequestBody MovementEquipmentAssignmentRequest request
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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

        URI location = URI.create(
                "/api/organizations/" + organizationId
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
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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