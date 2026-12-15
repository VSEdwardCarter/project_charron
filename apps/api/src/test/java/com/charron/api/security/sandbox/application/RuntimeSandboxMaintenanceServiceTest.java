package com.charron.api.security.sandbox.application;

import com.charron.api.config.SandboxRecoverySchedulingConfig;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeSandboxMaintenanceServiceTest {

    private SandboxRecoveryService recoveryService;

    private SandboxAuthorizationMaintenanceRepository
            authorizationRepository;

    private SandboxMaintenanceService maintenanceService;

    @BeforeEach
    void setUp() {

        recoveryService =
                mock(SandboxRecoveryService.class);

        authorizationRepository =
                mock(SandboxAuthorizationMaintenanceRepository.class);

        maintenanceService =
                new SandboxMaintenanceService(
                        recoveryService,
                        authorizationRepository
                );
    }

    @Test
    void executesBothMaintenanceOperations() {

        var recovery =
                new SandboxRecoveryService.RecoveryResult(
                        3,
                        3,
                        3,
                        0,
                        0
                );

        when(recoveryService.recoverPendingSessions(25))
                .thenReturn(recovery);

        when(authorizationRepository
                .cleanupCompletedAuthorizations(1000))
                .thenReturn(12);

        var result = maintenanceService.execute(25, 1000);

        assertTrue(result.successful());

        assertEquals(recovery, result.recovery());

        assertEquals(12, result.authorizationsRemoved());

        assertFalse(result.recoveryFailed());

        assertFalse(result.authorizationCleanupFailed());
    }

    @Test
    void recoveryFailureDoesNotPreventAuthorizationCleanup() {

        when(recoveryService.recoverPendingSessions(25))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated persistent database failure"
                        )
                );

        when(authorizationRepository
                .cleanupCompletedAuthorizations(1000))
                .thenReturn(7);

        var result = maintenanceService.execute(25, 1000);

        assertFalse(result.successful());

        assertTrue(result.recoveryFailed());

        assertFalse(result.authorizationCleanupFailed());

        assertEquals(7, result.authorizationsRemoved());

        assertNull(result.recovery());
    }

    @Test
    void authorizationCleanupFailurePreservesRecoveryResult() {

        var recovery =
                new SandboxRecoveryService.RecoveryResult(
                        2,
                        2,
                        2,
                        0,
                        0
                );

        when(recoveryService.recoverPendingSessions(25))
                .thenReturn(recovery);

        when(authorizationRepository
                .cleanupCompletedAuthorizations(1000))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated authorization cleanup failure"
                        )
                );

        var result = maintenanceService.execute(25, 1000);

        assertFalse(result.successful());

        assertFalse(result.recoveryFailed());

        assertTrue(result.authorizationCleanupFailed());

        assertEquals(recovery, result.recovery());
    }

    @Test
    void partialWorkspaceRecoveryReportsUnsuccessfulMaintenance() {

        var recovery =
                new SandboxRecoveryService.RecoveryResult(
                        3,
                        3,
                        2,
                        0,
                        1
                );

        when(recoveryService.recoverPendingSessions(25))
                .thenReturn(recovery);

        var result = maintenanceService.execute(25, 1000);

        assertFalse(result.successful());

        assertFalse(result.recoveryFailed());

        assertEquals(1, result.recovery().failed());

        verify(authorizationRepository)
                .cleanupCompletedAuthorizations(1000);
    }

    @Test
    void subsequentExecutionRecoversFromPreviousFailure() {

        var recovery =
                new SandboxRecoveryService.RecoveryResult(
                        1,
                        1,
                        1,
                        0,
                        0
                );

        when(recoveryService.recoverPendingSessions(25))
                .thenThrow(new IllegalStateException())
                .thenReturn(recovery);

        when(authorizationRepository
                .cleanupCompletedAuthorizations(1000))
                .thenThrow(new IllegalStateException())
                .thenReturn(5);

        assertFalse(
                maintenanceService.execute(25, 1000)
                        .successful()
        );

        var subsequent =
                maintenanceService.execute(25, 1000);

        assertTrue(subsequent.successful());

        assertEquals(5, subsequent.authorizationsRemoved());

        verify(recoveryService, times(2))
                .recoverPendingSessions(25);

        verify(authorizationRepository, times(2))
                .cleanupCompletedAuthorizations(1000);
    }

    @Test
    void invalidBatchSizesRejectExecutionBeforeDatabaseAccess() {

        assertThrows(
                IllegalArgumentException.class,
                () -> maintenanceService.execute(0, 1000)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> maintenanceService.execute(101, 1000)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> maintenanceService.execute(25, 0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> maintenanceService.execute(25, 1001)
        );

        verifyNoInteractions(
                recoveryService,
                authorizationRepository
        );
    }

    @Test
    void scheduledTaskUsesConfiguredBatchSizes() {

        SandboxMaintenanceService service =
                mock(SandboxMaintenanceService.class);

        var task =
                new SandboxRecoverySchedulingConfig
                        .SandboxRecoveryTask(
                        service,
                        15,
                        500
                );

        task.recover();

        verify(service).execute(15, 500);
    }

    @Test
    void successfulInitialMaintenancePermitsStartup() {

        var recovery =
                new SandboxRecoveryService.RecoveryResult(
                        1, 1, 1, 0, 0
                );

        when(recoveryService.recoverPendingSessions(25))
                .thenReturn(recovery);

        var task =
                new SandboxRecoverySchedulingConfig
                        .SandboxRecoveryTask(
                        maintenanceService,
                        25,
                        1000
                );

        assertDoesNotThrow(
                task::afterSingletonsInstantiated
        );

        verify(recoveryService)
                .recoverPendingSessions(25);

        verify(authorizationRepository)
                .cleanupCompletedAuthorizations(1000);
    }

    @Test
    void initialWorkspaceRecoveryFailurePreventsStartup() {

        when(recoveryService.recoverPendingSessions(25))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated database failure"
                        )
                );

        var task =
                new SandboxRecoverySchedulingConfig
                        .SandboxRecoveryTask(
                        maintenanceService,
                        25,
                        1000
                );

        var failure = assertThrows(
                IllegalStateException.class,
                task::afterSingletonsInstantiated
        );

        assertEquals(
                "Initial sandbox maintenance failed",
                failure.getMessage()
        );

        verify(authorizationRepository)
                .cleanupCompletedAuthorizations(1000);
    }

    @Test
    void initialAuthorizationCleanupFailurePreventsStartup() {

        var recovery =
                new SandboxRecoveryService.RecoveryResult(
                        0, 0, 0, 0, 0
                );

        when(recoveryService.recoverPendingSessions(25))
                .thenReturn(recovery);

        when(authorizationRepository
                .cleanupCompletedAuthorizations(1000))
                .thenThrow(new IllegalStateException());

        var task =
                new SandboxRecoverySchedulingConfig
                        .SandboxRecoveryTask(
                        maintenanceService,
                        25,
                        1000
                );

        assertThrows(
                IllegalStateException.class,
                task::afterSingletonsInstantiated
        );
    }

    @Test
    void scheduledTaskRejectsInvalidConfiguration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SandboxRecoverySchedulingConfig
                        .SandboxRecoveryTask(
                        maintenanceService,
                        0,
                        1000
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new SandboxRecoverySchedulingConfig
                        .SandboxRecoveryTask(
                        maintenanceService,
                        25,
                        1001
                )
        );
    }
}