package com.charron.api.movement.web;

import com.charron.api.movement.application.MovementService;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementStatus;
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
@RequestMapping("/api/organizations/{organizationId}/movements")
public class MovementController {

    private final MovementService service;
    private final OrganizationAuthorizationService authorizationService;

    public MovementController(
            MovementService service,
            OrganizationAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping
    public ResponseEntity<MovementResponse> create(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @RequestBody MovementCreationRequest request
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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

        URI location = URI.create(
                "/api/organizations/" + organizationId
                        + "/movements/" + movement.id()
        );

        return ResponseEntity.created(location)
                .body(MovementResponse.from(movement));
    }

    @GetMapping
    public List<MovementResponse> findAll(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                READ_OPERATIONAL_DATA
        );

        return service.findAll(organizationId)
                .stream()
                .map(MovementResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<MovementResponse> findById(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID id
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID id,
            @RequestBody DispatchExecutionRequest request
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID id
    ) {

        return transition(
                organizationId,
                principal,
                id,
                MovementStatus.IN_TRANSIT
        );
    }

    @PostMapping("/{id}/complete")
    public MovementResponse complete(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID id
    ) {

        return transition(
                organizationId,
                principal,
                id,
                MovementStatus.COMPLETED
        );
    }

    @PostMapping("/{id}/cancel")
    public MovementResponse cancel(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID id
    ) {

        return transition(
                organizationId,
                principal,
                id,
                MovementStatus.CANCELLED
        );
    }

    private MovementResponse transition(
            UUID organizationId,
            CharronPrincipal principal,
            UUID id,
            MovementStatus targetStatus
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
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