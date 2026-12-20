package com.charron.api.security.sandbox.application;

import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.sandbox.domain.SandboxSessionStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.charron.api.security.sandbox.application
        .SandboxLifecycleService.TerminationOutcome.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeSandboxLifecycleServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID BINDING =
            UUID.randomUUID();

    private static final UUID SESSION_ID =
            UUID.randomUUID();

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID SYNTHETIC_USER_ID =
            UUID.randomUUID();

    private static final UUID MEMBERSHIP_ID =
            UUID.randomUUID();

    private SandboxSessionRepository sessionRepository;

    private SandboxSessionLifecycleRepository
            sessionLifecycleRepository;

    private SandboxWorkspaceLifecycleRepository
            workspaceLifecycleRepository;

    private SandboxLifecycleService service;

    @BeforeEach
    void setUp() {

        sessionRepository =
                mock(SandboxSessionRepository.class);

        sessionLifecycleRepository =
                mock(SandboxSessionLifecycleRepository.class);

        workspaceLifecycleRepository =
                mock(SandboxWorkspaceLifecycleRepository.class);

        var recoveryService =
                new SandboxRecoveryService(

                        sessionLifecycleRepository,

                        workspaceLifecycleRepository
                );

        service = new SandboxLifecycleService(

                sessionRepository,

                sessionLifecycleRepository,

                workspaceLifecycleRepository,

                recoveryService
        );
    }

    // ========================================================
    // Successful immediate termination
    // ========================================================

    @Test
    void revokesAccessBeforeDeletingAndConfirmingWorkspace() {

        authorize(SandboxSessionStatus.TERMINATING);

        when(workspaceLifecycleRepository.terminate(
                SESSION_ID,
                ORGANIZATION_ID
        )).thenReturn(true);

        when(sessionLifecycleRepository.confirmTermination(
                SESSION_ID
        )).thenReturn(true);

        assertEquals(COMPLETED, terminate());

        var order = inOrder(

                sessionRepository,

                workspaceLifecycleRepository,

                sessionLifecycleRepository
        );

        order.verify(sessionRepository)
                .requestTerminationDetails(

                        USER_ID,

                        BINDING,

                        SESSION_ID
                );

        order.verify(workspaceLifecycleRepository)
                .terminate(

                        SESSION_ID,

                        ORGANIZATION_ID
                );

        order.verify(sessionLifecycleRepository)
                .confirmTermination(SESSION_ID);

        order.verifyNoMoreInteractions();
    }

    // ========================================================
    // Authorization boundary
    // ========================================================

    @Test
    void unauthorizedTerminationCannotDeleteWorkspace() {

        when(sessionRepository.requestTerminationDetails(

                USER_ID,

                BINDING,

                SESSION_ID

        )).thenReturn(Optional.empty());

        assertThrows(

                AccessDeniedException.class,

                this::terminate
        );

        verifyNoInteractions(

                workspaceLifecycleRepository,

                sessionLifecycleRepository
        );
    }

    @Test
    void mismatchedSessionIdentityCannotDeleteWorkspace() {

        var session = session(

                UUID.randomUUID(),

                SandboxSessionStatus.TERMINATING
        );

        when(sessionRepository.requestTerminationDetails(

                USER_ID,

                BINDING,

                SESSION_ID

        )).thenReturn(Optional.of(session));

        assertThrows(

                IllegalStateException.class,

                this::terminate
        );

        verifyNoInteractions(

                workspaceLifecycleRepository,

                sessionLifecycleRepository
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = SandboxSessionStatus.class,
            names = {"ACTIVE", "PROVISIONING"}
    )
    void unexpectedSessionStateCannotDeleteWorkspace(

            SandboxSessionStatus status

    ) {

        authorize(status);

        assertThrows(

                IllegalStateException.class,

                this::terminate
        );

        verifyNoInteractions(

                workspaceLifecycleRepository,

                sessionLifecycleRepository
        );
    }

    @Test
    void authorizationRepositoryFailureIsNotReportedAsPending() {

        when(sessionRepository.requestTerminationDetails(

                USER_ID,

                BINDING,

                SESSION_ID

        )).thenThrow(
                new IllegalStateException(
                        "Registry unavailable"
                )
        );

        assertThrows(

                IllegalStateException.class,

                this::terminate
        );

        verifyNoInteractions(

                workspaceLifecycleRepository,

                sessionLifecycleRepository
        );
    }

    // ========================================================
    // Physical cleanup failures
    // ========================================================

    @Test
    void unconfirmedDeletionRemainsPending() {

        authorize(SandboxSessionStatus.TERMINATING);

        when(workspaceLifecycleRepository.terminate(
                SESSION_ID,
                ORGANIZATION_ID
        )).thenReturn(false);

        assertEquals(PENDING, terminate());

        verifyNoInteractions(sessionLifecycleRepository);
    }

    @Test
    void deletionFailureRemainsPending() {

        authorize(SandboxSessionStatus.TERMINATING);

        when(workspaceLifecycleRepository.terminate(
                SESSION_ID,
                ORGANIZATION_ID
        )).thenThrow(
                new IllegalStateException(
                        "Sandbox database unavailable"
                )
        );

        assertEquals(PENDING, terminate());

        verifyNoInteractions(sessionLifecycleRepository);
    }

    // ========================================================
    // Persistent confirmation failures
    // ========================================================

    @Test
    void unconfirmedRegistryTerminationRemainsPending() {

        authorize(SandboxSessionStatus.TERMINATING);

        when(workspaceLifecycleRepository.terminate(
                SESSION_ID,
                ORGANIZATION_ID
        )).thenReturn(true);

        when(sessionLifecycleRepository.confirmTermination(
                SESSION_ID
        )).thenReturn(false);

        assertEquals(PENDING, terminate());
    }

    @Test
    void confirmationFailureRemainsPending() {

        authorize(SandboxSessionStatus.TERMINATING);

        when(workspaceLifecycleRepository.terminate(
                SESSION_ID,
                ORGANIZATION_ID
        )).thenReturn(true);

        when(sessionLifecycleRepository.confirmTermination(
                SESSION_ID
        )).thenThrow(
                new IllegalStateException(
                        "Persistent database unavailable"
                )
        );

        assertEquals(PENDING, terminate());
    }

    // ========================================================
    // Idempotency and retry
    // ========================================================

    @Test
    void alreadyTerminatedWorkspaceRequiresNoFurtherDeletion() {

        authorize(SandboxSessionStatus.TERMINATED);

        assertEquals(COMPLETED, terminate());

        verifyNoInteractions(

                workspaceLifecycleRepository,

                sessionLifecycleRepository
        );
    }

    @Test
    void subsequentRequestCanCompletePendingTermination() {

        authorize(SandboxSessionStatus.TERMINATING);

        when(workspaceLifecycleRepository.terminate(
                SESSION_ID,
                ORGANIZATION_ID
        )).thenReturn(false, true);

        when(sessionLifecycleRepository.confirmTermination(
                SESSION_ID
        )).thenReturn(true);

        assertEquals(PENDING, terminate());

        verifyNoInteractions(sessionLifecycleRepository);

        assertEquals(COMPLETED, terminate());

        verify(workspaceLifecycleRepository, times(2))
                .terminate(
                        SESSION_ID,
                        ORGANIZATION_ID
                );

        verify(sessionLifecycleRepository)
                .confirmTermination(SESSION_ID);
    }

    // ========================================================
    // Fixtures
    // ========================================================

    private SandboxLifecycleService.TerminationOutcome
    terminate() {

        return service.requestTermination(

                USER_ID,

                BINDING,

                SESSION_ID
        );
    }

    private void authorize(SandboxSessionStatus status) {

        when(sessionRepository.requestTerminationDetails(

                USER_ID,

                BINDING,

                SESSION_ID

        )).thenReturn(
                Optional.of(session(SESSION_ID, status))
        );
    }

    private static SandboxSession session(

            UUID sessionId,

            SandboxSessionStatus status

    ) {

        boolean terminating =
                status == SandboxSessionStatus.TERMINATING
                        || status == SandboxSessionStatus.TERMINATED;

        return new SandboxSession(

                sessionId,

                USER_ID,

                BINDING,

                SYNTHETIC_USER_ID,

                ORGANIZATION_ID,

                MEMBERSHIP_ID,

                status,

                NOW.minusSeconds(120),

                status == SandboxSessionStatus.PROVISIONING
                        ? null
                        : NOW.minusSeconds(110),

                NOW.plusSeconds(1800),

                terminating ? NOW.minusSeconds(5) : null,

                status == SandboxSessionStatus.TERMINATED
                        ? NOW
                        : null,

                NOW
        );
    }
}