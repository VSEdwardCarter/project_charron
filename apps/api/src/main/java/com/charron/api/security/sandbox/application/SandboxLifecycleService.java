package com.charron.api.security.sandbox.application;

import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.sandbox.domain.SandboxSessionStatus;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@ConditionalOnProperty(
        name = "charron.sandbox.lifecycle.enabled",
        havingValue = "true"
)
public class SandboxLifecycleService {

    private final SandboxSessionRepository sessionRepository;

    private final SandboxSessionLifecycleRepository
            sessionLifecycleRepository;

    private final SandboxWorkspaceLifecycleRepository
            workspaceLifecycleRepository;

    public SandboxLifecycleService(
            SandboxSessionRepository sessionRepository,
            SandboxSessionLifecycleRepository sessionLifecycleRepository,
            SandboxWorkspaceLifecycleRepository workspaceLifecycleRepository
    ) {

        this.sessionRepository =
                Objects.requireNonNull(sessionRepository);

        this.sessionLifecycleRepository =
                Objects.requireNonNull(sessionLifecycleRepository);

        this.workspaceLifecycleRepository =
                Objects.requireNonNull(workspaceLifecycleRepository);
    }

    // ========================================================
    // Workspace creation
    // ========================================================

    public SandboxSession createWorkspace(
            UUID userId,
            UUID authenticationSessionBinding
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(authenticationSessionBinding);

        SandboxSession session = sessionRepository.reserve(
                userId,
                authenticationSessionBinding
        );

        // An existing active workspace may be returned by an
        // idempotent reservation retry.

        if (session.status() == SandboxSessionStatus.ACTIVE) {

            return requireActiveSession(
                    userId,
                    authenticationSessionBinding,
                    session.id()
            );
        }

        if (session.status() != SandboxSessionStatus.PROVISIONING) {

            throw new IllegalStateException(
                    "Sandbox session cannot be provisioned "
                            + "from its current lifecycle state"
            );
        }

        // Provision only synthetic identities in the sandbox.

        UUID provisionedSessionId =
                workspaceLifecycleRepository.provision(
                        session.id(),
                        session.syntheticUserId(),
                        session.syntheticOrganizationId(),
                        session.syntheticMembershipId(),
                        session.expiresAt()
                );

        if (!session.id().equals(provisionedSessionId)) {

            throw new IllegalStateException(
                    "Provisioned sandbox session identifier mismatch"
            );
        }

        boolean activated =
                sessionLifecycleRepository.activate(
                        session.id()
                );

        if (!activated) {

            if (!sessionLifecycleRepository.forceTermination(
                    session.id()
            )) {

                throw new IllegalStateException(
                        "Unable to transition rejected sandbox "
                                + "session to termination"
                );
            }

            throw new AccessDeniedException(
                    "Sandbox activation was rejected"
            );
        }

        // Resolve the current authoritative state rather than
        // returning the original PROVISIONING record.

        return requireActiveSession(
                userId,
                authenticationSessionBinding,
                session.id()
        );
    }

    // ========================================================
    // Workspace resolution
    // ========================================================

    public Optional<SandboxSession> resolveWorkspace(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    ) {

        return sessionRepository.resolve(
                Objects.requireNonNull(userId),
                Objects.requireNonNull(
                        authenticationSessionBinding
                ),
                Objects.requireNonNull(sessionId)
        );
    }

    private SandboxSession requireActiveSession(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    ) {

        return resolveWorkspace(
                userId,
                authenticationSessionBinding,
                sessionId
        ).orElseThrow(() ->
                new AccessDeniedException(
                        "Active sandbox workspace is unavailable"
                )
        );
    }

    // ========================================================
    // User-requested termination
    // ========================================================

    public void requestTermination(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    ) {

        boolean accepted =
                sessionRepository.requestTermination(
                        Objects.requireNonNull(userId),
                        Objects.requireNonNull(
                                authenticationSessionBinding
                        ),
                        Objects.requireNonNull(sessionId)
                );

        if (!accepted) {

            throw new AccessDeniedException(
                    "Sandbox termination request was rejected"
            );
        }
    }

    // ========================================================
    // Authentication invalidation
    // ========================================================

    public int invalidateAuthenticationSession(
            UUID authenticationSessionBinding
    ) {

        return sessionLifecycleRepository
                .terminateForAuthenticationSession(
                        Objects.requireNonNull(
                                authenticationSessionBinding
                        )
                );
    }
}