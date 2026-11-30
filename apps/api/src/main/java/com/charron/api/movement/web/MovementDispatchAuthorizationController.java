package com.charron.api.movement.web;

import com.charron.api.movement.application.DispatchAssessment;
import com.charron.api.movement.application.DispatchAuthorizationConflictException;
import com.charron.api.movement.application.DispatchAuthorizationContext;
import com.charron.api.movement.application.MovementDispatchAuthorizationService;
import com.charron.api.movement.application.MovementNotFoundException;
import com.charron.api.movement.domain.MovementDispatchAuthorization;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping(
        "/api/movements/{movementId}/dispatch-authorization"
)
public class MovementDispatchAuthorizationController {

    private final MovementDispatchAuthorizationService
            authorizationService;

    public MovementDispatchAuthorizationController(
            MovementDispatchAuthorizationService authorizationService
    ) {

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Authorization review context
    // ========================================================

    @GetMapping("/context")
    public AuthorizationContextResponse getContext(
            @PathVariable UUID movementId
    ) {

        DispatchAuthorizationContext context =
                authorizationService.getReviewContext(
                        movementId
                );

        return AuthorizationContextResponse.from(
                context
        );
    }

    // ========================================================
    // Historical authorizations
    // ========================================================

    @GetMapping("/history")
    public List<MovementDispatchAuthorization> getHistory(
            @PathVariable UUID movementId
    ) {

        return authorizationService.getHistory(
                movementId
        );
    }

    // ========================================================
    // Complete dispatch authorization
    // ========================================================

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MovementDispatchAuthorization authorize(
            @PathVariable UUID movementId,
            @RequestBody AuthorizationRequest request
    ) {

        if (request.expectedManifestId() == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Expected manifest ID is required"
            );
        }

        if (request.authorizedBy() == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Authorizing individual is required"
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
                movementId,
                request.expectedManifestId(),
                request.authorizedBy(),
                request.expectedOperationalRevision(),
                request.remarks()
        );
    }

    // ========================================================
    // Error handling
    // ========================================================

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

    @ExceptionHandler(
            DispatchAuthorizationConflictException.class
    )
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleAuthorizationConflict(
            DispatchAuthorizationConflictException exception
    ) {

        return new ErrorResponse(
                exception.getCode(),
                exception.getMessage()
        );
    }

    // ========================================================
    // Request contract
    // ========================================================

    public record AuthorizationRequest(
            UUID expectedManifestId,
            UUID authorizedBy,
            Long expectedOperationalRevision,
            String remarks
    ) {}

    // ========================================================
    // Response contracts
    // ========================================================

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