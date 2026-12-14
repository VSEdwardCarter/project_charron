package com.charron.api.movement.web;

import com.charron.api.movement.application.*;
import com.charron.api.movement.domain.*;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/movements/{movementId}/manifests",
        "/api/sandbox/workspaces/{sessionId}/operations/movements/{movementId}/manifests"
})
public class MovementManifestController {

    private final MovementManifestService manifestService;
    private final MovementManifestRepository manifestRepository;
    private final MovementRepository movementRepository;
    private final ManifestLifecycleService lifecycleService;
    private final OperationalAuthorizationService authorizationService;

    public MovementManifestController(
            MovementManifestService manifestService,
            MovementManifestRepository manifestRepository,
            MovementRepository movementRepository,
            ManifestLifecycleService lifecycleService,
            OperationalAuthorizationService authorizationService
    ) {

        this.manifestService =
                Objects.requireNonNull(manifestService);

        this.manifestRepository =
                Objects.requireNonNull(manifestRepository);

        this.movementRepository =
                Objects.requireNonNull(movementRepository);

        this.lifecycleService =
                Objects.requireNonNull(lifecycleService);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MovementManifest generate(
            @PathVariable(name = "organizationId", required = false)
            UUID requestedOrganizationId,
            @PathVariable(name = "sessionId", required = false)
            UUID requestedSandboxSessionId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        ISSUE_MANIFESTS
                );

        return manifestService.generateAndPersist(
                organizationId,
                movementId
        );
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<MovementManifest> list(
            @PathVariable(name = "organizationId", required = false)
            UUID requestedOrganizationId,
            @PathVariable(name = "sessionId", required = false)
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

        requireMovement(organizationId, movementId);

        return manifestRepository.findByMovementId(
                organizationId,
                movementId
        );
    }

    @GetMapping("/{manifestId}")
    @Transactional(readOnly = true)
    public MovementManifest get(
            @PathVariable(name = "organizationId", required = false)
            UUID requestedOrganizationId,
            @PathVariable(name = "sessionId", required = false)
            UUID requestedSandboxSessionId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @PathVariable UUID manifestId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        return requireManifest(
                organizationId,
                movementId,
                manifestId
        );
    }

    @GetMapping("/{manifestId}/lifecycle")
    @Transactional(readOnly = true)
    public LifecycleResponse getLifecycle(
            @PathVariable(name = "organizationId", required = false)
            UUID requestedOrganizationId,
            @PathVariable(name = "sessionId", required = false)
            UUID requestedSandboxSessionId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @PathVariable UUID manifestId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        requireManifest(organizationId, movementId, manifestId);

        return LifecycleResponse.from(
                lifecycleService.getLifecycle(
                        organizationId,
                        manifestId
                )
        );
    }

    @GetMapping("/{manifestId}/freshness")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManifestFreshnessAssessment getFreshness(
            @PathVariable(name = "organizationId", required = false)
            UUID requestedOrganizationId,
            @PathVariable(name = "sessionId", required = false)
            UUID requestedSandboxSessionId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @PathVariable UUID manifestId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        requireManifest(organizationId, movementId, manifestId);

        return manifestService.assessFreshness(
                organizationId,
                manifestId
        );
    }

    @PostMapping("/{manifestId}/review")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LifecycleResponse review(
            @PathVariable(name = "organizationId", required = false)
            UUID requestedOrganizationId,
            @PathVariable(name = "sessionId", required = false)
            UUID requestedSandboxSessionId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @PathVariable UUID manifestId,
            @RequestBody TransitionRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        ISSUE_MANIFESTS
                );

        requireManifest(organizationId, movementId, manifestId);

        return LifecycleResponse.from(
                lifecycleService.review(
                        organizationId,
                        manifestId,
                        TenantContextHolder.requireContext().userId(),
                        request.remarks()
                )
        );
    }

    @PostMapping("/{manifestId}/issue")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LifecycleResponse issue(
            @PathVariable(name = "organizationId", required = false)
            UUID requestedOrganizationId,
            @PathVariable(name = "sessionId", required = false)
            UUID requestedSandboxSessionId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID movementId,
            @PathVariable UUID manifestId,
            @RequestBody TransitionRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        ISSUE_MANIFESTS
                );

        requireManifest(organizationId, movementId, manifestId);

        return LifecycleResponse.from(
                lifecycleService.issue(
                        organizationId,
                        manifestId,
                        TenantContextHolder.requireContext().userId(),
                        request.remarks()
                )
        );
    }
    @ExceptionHandler(MovementNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ConflictResponse handleMovementNotFound(
            MovementNotFoundException exception
    ) {

        return new ConflictResponse(
                "MOVEMENT_NOT_FOUND",
                exception.getMessage(),
                null
        );
    }

    @ExceptionHandler(ManifestFreshnessConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ConflictResponse handleFreshnessConflict(
            ManifestFreshnessConflictException exception
    ) {

        return new ConflictResponse(
                "MANIFEST_FRESHNESS_CONFLICT",
                exception.getMessage(),
                exception.getAssessment()
        );
    }

    @ExceptionHandler(ManifestLifecycleConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ConflictResponse handleLifecycleConflict(
            ManifestLifecycleConflictException exception
    ) {

        return new ConflictResponse(
                "MANIFEST_LIFECYCLE_CONFLICT",
                exception.getMessage(),
                null
        );
    }

    private MovementManifest requireManifest(
            UUID organizationId,
            UUID movementId,
            UUID manifestId
    ) {

        requireMovement(organizationId, movementId);

        return manifestRepository
                .findById(organizationId, manifestId)
                .filter(manifest ->
                        manifest.movementId().equals(movementId)
                )
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Manifest not found for this movement"
                        )
                );
    }

    private void requireMovement(
            UUID organizationId,
            UUID movementId
    ) {

        if (movementRepository.findById(
                organizationId,
                movementId
        ).isEmpty()) {

            throw new MovementNotFoundException(movementId);
        }
    }

    public record TransitionRequest(
            UUID actorId,
            String remarks
    ) {}

    public record LifecycleResponse(
            UUID manifestId,
            ManifestStatus status,
            Instant generatedAt,
            Instant lastTransitionAt,
            List<ManifestLifecycleEvent> events
    ) {

        public static LifecycleResponse from(
                ManifestLifecycle lifecycle
        ) {

            return new LifecycleResponse(
                    lifecycle.manifestId(),
                    lifecycle.status(),
                    lifecycle.generatedAt(),
                    lifecycle.lastTransitionAt(),
                    lifecycle.events()
            );
        }
    }

    public record ConflictResponse(
            String code,
            String message,
            ManifestFreshnessAssessment assessment
    ) {}
}