package com.charron.api.security.sandbox.application;

import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.sandbox.domain.SandboxSessionStatus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

@Service
@ConditionalOnProperty(
        name = "charron.sandbox.lifecycle.enabled",
        havingValue = "true"
)
public class SandboxRecoveryService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    SandboxRecoveryService.class
            );

    private final SandboxSessionLifecycleRepository
            sessionLifecycleRepository;

    private final SandboxWorkspaceLifecycleRepository
            workspaceLifecycleRepository;

    public SandboxRecoveryService(
            SandboxSessionLifecycleRepository sessionLifecycleRepository,
            SandboxWorkspaceLifecycleRepository workspaceLifecycleRepository
    ) {

        this.sessionLifecycleRepository =
                Objects.requireNonNull(
                        sessionLifecycleRepository
                );

        this.workspaceLifecycleRepository =
                Objects.requireNonNull(
                        workspaceLifecycleRepository
                );
    }

    // ========================================================
    // Recovery processing
    // ========================================================

    public RecoveryResult recoverPendingSessions(
            int batchSize
    ) {

        if (batchSize < 1 || batchSize > 100) {

            throw new IllegalArgumentException(
                    "Recovery batch size must be between 1 and 100"
            );
        }

        int expired =
                sessionLifecycleRepository.expireSessions();

        List<SandboxSession> pending =
                sessionLifecycleRepository.findPending(
                        batchSize
                );

        int terminated = 0;
        int deferred = 0;
        int failed = 0;

        for (SandboxSession session : pending) {

            try {

                switch (session.status()) {

                    case TERMINATING -> {

                        terminateWorkspace(session);

                        terminated++;
                    }

                    case PROVISIONING -> {

                        // Do not interfere with potentially active
                        // provisioning requests.
                        //
                        // Interrupted provisioning recovery requires
                        // authentication and concurrency coordination.

                        deferred++;
                    }

                    default -> throw new IllegalStateException(
                            "Unexpected sandbox recovery state"
                    );
                }

            } catch (RuntimeException exception) {

                failed++;

                LOGGER.warn(
                        "category=SANDBOX event=RECOVERY_FAILURE "
                                + "sessionId={} status={} "
                                + "exceptionType={}",
                        session.id(),
                        session.status(),
                        exception.getClass().getSimpleName()
                );
            }
        }

        RecoveryResult result = new RecoveryResult(
                expired,
                pending.size(),
                terminated,
                deferred,
                failed
        );

        if (expired > 0 || !pending.isEmpty()) {

            LOGGER.info(
                    "category=SANDBOX event=RECOVERY_COMPLETE "
                            + "expired={} discovered={} "
                            + "terminated={} deferred={} failed={}",
                    result.expired(),
                    result.discovered(),
                    result.terminated(),
                    result.deferred(),
                    result.failed()
            );
        }

        return result;
    }

    // ========================================================
    // Physical workspace cleanup
    // ========================================================

    private void terminateWorkspace(
            SandboxSession session
    ) {

        if (session.status() != SandboxSessionStatus.TERMINATING) {

            throw new IllegalStateException(
                    "Sandbox session must be terminating "
                            + "before physical cleanup"
            );
        }

        boolean cleaned =
                workspaceLifecycleRepository.terminate(
                        session.id(),
                        session.syntheticOrganizationId()
                );

        if (!cleaned) {

            throw new IllegalStateException(
                    "Sandbox workspace cleanup was not confirmed"
            );
        }

        boolean confirmed =
                sessionLifecycleRepository.confirmTermination(
                        session.id()
                );

        if (!confirmed) {

            throw new IllegalStateException(
                    "Persistent sandbox termination "
                            + "could not be confirmed"
            );
        }
    }

    // ========================================================
    // Recovery execution summary
    // ========================================================

    public record RecoveryResult(

            int expired,

            int discovered,

            int terminated,

            int deferred,

            int failed

    ) {
    }
}