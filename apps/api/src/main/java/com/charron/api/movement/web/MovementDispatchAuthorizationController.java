package com.charron.api.movement.web;

import com.charron.api.movement.application.DispatchAssessment;
import com.charron.api.movement.application.DispatchAuthorizationConflictException;
import com.charron.api.movement.application.DispatchAuthorizationContext;
import com.charron.api.movement.application.MovementDispatchAuthorizationService;
import com.charron.api.movement.application.MovementNotFoundException;
import com.charron.api.movement.domain.MovementDispatchAuthorization;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping(
        "/api/organizations/{organizationId}/movements/{movementId}"
                + "/dispatch-authorization"
)
public class MovementDispatchAuthorizationController {

    private final MovementDispatchAuthorizationService authorizationService;
    private final OrganizationAuthorizationService organizationAuthorizationService;

    public MovementDispatchAuthorizationController(
            MovementDispatchAuthorizationService authorizationService,
            OrganizationAuthorizationService organizationAuthorizationService
    ) {

        this.authorizationService =
                Objects.requireNonNull(authorizationService);

        this.organizationAuthorizationService =
                Objects.requireNonNull(organizationAuthorizationService);
    }

    @GetMapping("/context")
    public AuthorizationContextResponse getContext(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId
    ) {

        organizationAuthorizationService.requirePermission(
                principal,
                organizationId,
                READ_OPERATIONAL_DATA
        );

        DispatchAuthorizationContext context =
                authorizationService.getReviewContext(
                        organizationId,
                        movementId
                );

        return AuthorizationContextResponse.from(context);
    }

    @GetMapping("/history")
    public List<MovementDispatchAuthorization> getHistory(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId
    ) {

        organizationAuthorizationService.requirePermission(
                principal,
                organizationId,
                READ_OPERATIONAL_DATA
        );

        return authorizationService.getHistory(
                organizationId,
                movementId
        );
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MovementDispatchAuthorization authorize(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @RequestBody AuthorizationRequest request
    ) {

        organizationAuthorizationService.requirePermission(
                principal,
                organizationId,
                MANAGE_MOVEMENTS
        );

        if (request.expectedManifestId() == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Expected manifest ID is required"
            );
        }

        if (request.expectedOperationalRevision() == null
                || request.expectedOperationalRevision() < 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A valid expected operational revision is required"
            );
        }

        return authorizationService.authorize(
                organizationId,
                movementId,
                request.expectedManifestId(),
                principal.getUserId(),
                request.expectedOperationalRevision(),
                request.remarks()
        );
    }

    @ExceptionHandler(MovementNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleMovementNotFound(
            MovementNotFoundException exception
    ) {

        return new ErrorResponse(
                "MOVEMENT_NOT_FOUND",
                exception.getMessage()
        );
    }

    @ExceptionHandler(DispatchAuthorizationConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleAuthorizationConflict(
            DispatchAuthorizationConflictException exception
    ) {

        return new ErrorResponse(
                exception.getCode(),
                exception.getMessage()
        );
    }

    public record AuthorizationRequest(
            UUID expectedManifestId,
            UUID authorizedBy,
            Long expectedOperationalRevision,
            String remarks
    ) {}

    public record AuthorizationContextResponse(
            UUID movementId,
            UUID manifestId,
            long operationalRevision,
            boolean eligibleForAuthorization,
            DispatchAssessment assessment
    ) {

        public static AuthorizationContextResponse from(
                DispatchAuthorizationContext context
        ) {

            Objects.requireNonNull(
                    context,
                    "Authorization context is required"
            );

            return new AuthorizationContextResponse(
                    context.movementId(),
                    context.manifestId(),
                    context.operationalRevision(),
                    context.eligibleForAuthorization(),
                    context.assessment()
            );
        }
    }

    public record ErrorResponse(
            String code,
            String message
    ) {}
}