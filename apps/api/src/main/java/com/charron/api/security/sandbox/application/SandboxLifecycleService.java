package com.charron.api.security.sandbox.application;

import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.sandbox.domain.SandboxSessionStatus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    SandboxLifecycleService.class
            );

    public enum TerminationOutcome {

        COMPLETED,

        PENDING
    }

    private final SandboxRecoveryService recoveryService;

    private final SandboxSessionRepository sessionRepository;

    private final SandboxSessionLifecycleRepository
            sessionLifecycleRepository;

    private final SandboxWorkspaceLifecycleRepository
            workspaceLifecycleRepository;

    public SandboxLifecycleService(
            SandboxSessionRepository sessionRepository,
            SandboxSessionLifecycleRepository sessionLifecycleRepository,
            SandboxWorkspaceLifecycleRepository workspaceLifecycleRepository,
            SandboxRecoveryService recoveryService
    ) {

        this.recoveryService =
                Objects.requireNonNull(recoveryService);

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

    public TerminationOutcome requestTermination(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(authenticationSessionBinding);
        Objects.requireNonNull(sessionId);

        // Revoke operational access and retrieve the
        // authoritative workspace identity.

        SandboxSession session =
                sessionRepository.requestTerminationDetails(
                        userId,
                        authenticationSessionBinding,
                        sessionId
                ).orElseThrow(() ->
                        new AccessDeniedException(
                                "Sandbox termination request was rejected"
                        )
                );

        if (!sessionId.equals(session.id())
                || !userId.equals(session.userId())
                || !authenticationSessionBinding.equals(
                        session.authenticationSessionBinding()
                )) {

            throw new IllegalStateException(
                    "Sandbox termination identity mismatch"
            );
        }

        // An already completed termination is idempotent.

        if (session.status() == SandboxSessionStatus.TERMINATED) {

            return TerminationOutcome.COMPLETED;
        }

        if (session.status() != SandboxSessionStatus.TERMINATING) {

            throw new IllegalStateException(
                    "Unexpected sandbox termination state"
            );
        }

        // Execute physical cleanup immediately using the
        // same lifecycle operations as scheduled recovery.

        try {

            recoveryService.terminateWorkspace(session);

            return TerminationOutcome.COMPLETED;

        } catch (RuntimeException exception) {

            // The persistent termination request remains
            // authoritative. Scheduled recovery can retry
            // physical cleanup and confirmation safely.

            LOGGER.warn(
                    "category=SANDBOX "
                            + "event=IMMEDIATE_TERMINATION_DEFERRED "
                            + "sessionId={} exceptionType={}",
                    session.id(),
                    exception.getClass().getSimpleName()
            );

            return TerminationOutcome.PENDING;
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