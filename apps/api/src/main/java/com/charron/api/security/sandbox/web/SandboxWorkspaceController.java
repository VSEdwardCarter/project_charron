package com.charron.api.security.sandbox.web;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.authentication.infrastructure.AuthenticationSessionBinding;
import com.charron.api.security.sandbox.application.SandboxLifecycleService;
import com.charron.api.security.sandbox.application.SandboxReservationConflictException;
import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.sandbox.domain.SandboxSessionStatus;
import com.charron.api.security.tenant.application.TenantContextHolder;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/sandbox/workspaces")
@ConditionalOnProperty(
        name = {
                "charron.sandbox.datasource.enabled",
                "charron.sandbox.lifecycle.enabled"
        },
        havingValue = "true"
)
public class SandboxWorkspaceController {

    private final SandboxLifecycleService lifecycleService;

    public SandboxWorkspaceController(
            SandboxLifecycleService lifecycleService
    ) {

        this.lifecycleService =
                Objects.requireNonNull(lifecycleService);
    }

    // ========================================================
    // Create or resume an active workspace
    // ========================================================

    @PostMapping
    public ResponseEntity<WorkspaceResponse> createWorkspace(
            Authentication authentication,
            HttpServletRequest request
    ) {

        AuthenticationSessionIdentity identity =
                requireIdentity(authentication, request);

        try {

            SandboxSession session =
                    lifecycleService.createWorkspace(
                            identity.userId(),
                            identity.authenticationSessionBinding()
                    );

            return workspaceResponse(session);

        } catch (SandboxReservationConflictException exception) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A previous demonstration workspace remains outstanding.",
                    exception
            );
        }
    }

    // ========================================================
    // Resolve an active workspace
    // ========================================================

    @GetMapping("/{sessionId}")
    public ResponseEntity<WorkspaceResponse> resolveWorkspace(
            @PathVariable("sessionId") String sessionIdentifier,
            Authentication authentication,
            HttpServletRequest request
    ) {

        AuthenticationSessionIdentity identity =
                requireIdentity(authentication, request);

        UUID sessionId =
                parseSessionIdentifier(sessionIdentifier);

        SandboxSession session =
                lifecycleService.resolveWorkspace(
                        identity.userId(),
                        identity.authenticationSessionBinding(),
                        sessionId
                ).orElseThrow(() ->
                        new AccessDeniedException(
                                "Sandbox workspace unavailable"
                        )
                );

        return workspaceResponse(session);
    }

    // ========================================================
    // Immediate workspace termination with recovery fallback
    // ========================================================

    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Void> terminateWorkspace(
            @PathVariable("sessionId") String sessionIdentifier,
            Authentication authentication,
            HttpServletRequest request
    ) {

        AuthenticationSessionIdentity identity =
                requireIdentity(authentication, request);

        UUID sessionId =
                parseSessionIdentifier(sessionIdentifier);

        var outcome =
                lifecycleService.requestTermination(
                        identity.userId(),
                        identity.authenticationSessionBinding(),
                        sessionId
                );

        HttpStatus status = switch (outcome) {

            case COMPLETED -> HttpStatus.NO_CONTENT;

            case PENDING -> HttpStatus.ACCEPTED;
        };

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .build();
    }

    // ========================================================
    // Authentication boundary
    // ========================================================

    private AuthenticationSessionIdentity requireIdentity(
            Authentication authentication,
            HttpServletRequest request
    ) {

        if (TenantContextHolder.current().isPresent()) {

            throw new IllegalStateException(
                    "Sandbox lifecycle requests require "
                            + "a context-free execution boundary"
            );
        }

        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal()
                instanceof CharronPrincipal principal)) {

            throw new AccessDeniedException(
                    "Authenticated CHARRON identity required"
            );
        }

        AuthenticationSessionIdentity identity;

        try {

            identity = AuthenticationSessionBinding
                    .resolve(request.getSession(false))
                    .orElseThrow(() ->
                            new AccessDeniedException(
                                    "Authentication session required"
                            )
                    );

        } catch (IllegalStateException exception) {

            throw new AccessDeniedException(
                    "Authentication session unavailable",
                    exception
            );
        }

        if (!identity.userId().equals(principal.getUserId())) {

            throw new AccessDeniedException(
                    "Authentication session identity mismatch"
            );
        }

        return identity;
    }

    private UUID parseSessionIdentifier(String identifier) {

        try {

            UUID parsed = UUID.fromString(identifier);

            if (!parsed.toString().equalsIgnoreCase(identifier)) {

                throw new IllegalArgumentException(
                        "Noncanonical sandbox session identifier"
                );
            }

            return parsed;

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid sandbox session identifier"
            );
        }
    }

    // ========================================================
    // Public workspace representation
    // ========================================================

    private ResponseEntity<WorkspaceResponse> workspaceResponse(
            SandboxSession session
    ) {

        if (session.status() != SandboxSessionStatus.ACTIVE) {

            throw new AccessDeniedException(
                    "Sandbox workspace unavailable"
            );
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new WorkspaceResponse(
                                session.id(),
                                session.status(),
                                session.createdAt(),
                                session.activatedAt(),
                                session.expiresAt()
                        )
                );
    }

    public record WorkspaceResponse(

            UUID sessionId,

            SandboxSessionStatus status,

            Instant createdAt,

            Instant activatedAt,

            Instant expiresAt

    ) {
    }
}