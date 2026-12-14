package com.charron.api.security.sandbox.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
@ConditionalOnProperty(
        name = "charron.sandbox.lifecycle.enabled",
        havingValue = "true"
)
public class SandboxMaintenanceService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    SandboxMaintenanceService.class
            );

    private final SandboxRecoveryService recoveryService;

    private final SandboxAuthorizationMaintenanceRepository
            authorizationRepository;

    public SandboxMaintenanceService(
            SandboxRecoveryService recoveryService,
            SandboxAuthorizationMaintenanceRepository
                    authorizationRepository
    ) {

        this.recoveryService =
                Objects.requireNonNull(recoveryService);

        this.authorizationRepository =
                Objects.requireNonNull(
                        authorizationRepository
                );
    }

    public MaintenanceResult execute(
            int workspaceBatchSize,
            int authorizationBatchSize
    ) {

        if (workspaceBatchSize < 1
                || workspaceBatchSize > 100) {

            throw new IllegalArgumentException(
                    "Workspace batch size must be "
                            + "between 1 and 100"
            );
        }

        if (authorizationBatchSize < 1
                || authorizationBatchSize > 1000) {

            throw new IllegalArgumentException(
                    "Authorization batch size must be "
                            + "between 1 and 1000"
            );
        }

        SandboxRecoveryService.RecoveryResult recovery = null;

        int authorizationsRemoved = 0;

        boolean recoveryFailed = false;
        boolean authorizationCleanupFailed = false;

        // Workspace recovery and authorization cleanup
        // are independent failure boundaries.

        try {

            recovery = recoveryService.recoverPendingSessions(
                    workspaceBatchSize
            );

        } catch (RuntimeException exception) {

            recoveryFailed = true;

            LOGGER.warn(
                    "category=SANDBOX "
                            + "event=WORKSPACE_RECOVERY_FAILED "
                            + "exceptionType={}",
                    exception.getClass().getSimpleName()
            );
        }

        try {

            authorizationsRemoved =
                    authorizationRepository
                            .cleanupCompletedAuthorizations(
                                    authorizationBatchSize
                            );

        } catch (RuntimeException exception) {

            authorizationCleanupFailed = true;

            LOGGER.warn(
                    "category=SANDBOX "
                            + "event=AUTHORIZATION_CLEANUP_FAILED "
                            + "exceptionType={}",
                    exception.getClass().getSimpleName()
            );
        }

        if (authorizationsRemoved > 0) {

            LOGGER.info(
                    "category=SANDBOX "
                            + "event=AUTHORIZATION_CLEANUP_COMPLETE "
                            + "removed={}",
                    authorizationsRemoved
            );
        }

        return new MaintenanceResult(
                recovery,
                authorizationsRemoved,
                recoveryFailed,
                authorizationCleanupFailed
        );
    }

    public record MaintenanceResult(

            SandboxRecoveryService.RecoveryResult recovery,

            int authorizationsRemoved,

            boolean recoveryFailed,

            boolean authorizationCleanupFailed

    ) {

        public boolean successful() {

            return !recoveryFailed
                    && !authorizationCleanupFailed
                    && recovery != null
                    && recovery.failed() == 0;
        }
    }
}