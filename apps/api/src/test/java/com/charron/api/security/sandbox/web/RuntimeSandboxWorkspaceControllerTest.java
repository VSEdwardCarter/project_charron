package com.charron.api.security.sandbox.web;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.authentication.infrastructure.AuthenticationSessionBinding;
import com.charron.api.security.sandbox.application.SandboxLifecycleService;
import com.charron.api.security.sandbox.application.SandboxReservationConflictException;
import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.sandbox.domain.SandboxSessionStatus;
import com.charron.api.security.tenant.application.TenantContextHolder;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeSandboxWorkspaceControllerTest {

    private SandboxLifecycleService lifecycleService;

    private SandboxWorkspaceController controller;

    private Authentication authentication;

    private MockHttpServletRequest request;

    private UUID userId;
    private UUID binding;
    private UUID sessionId;

    @BeforeEach
    void setUp() {

        lifecycleService =
                mock(SandboxLifecycleService.class);

        controller =
                new SandboxWorkspaceController(lifecycleService);

        userId = UUID.randomUUID();
        binding = UUID.randomUUID();
        sessionId = UUID.randomUUID();

        CharronPrincipal principal =
                mock(CharronPrincipal.class);

        when(principal.getUserId())
                .thenReturn(userId);

        authentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        principal,
                        null,
                        List.of()
                );

        request = new MockHttpServletRequest();

        AuthenticationSessionBinding.bind(
                request.getSession(),
                new AuthenticationSessionIdentity(
                        userId,
                        binding
                )
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    @Test
    void createsWorkspaceUsingServerSideIdentity() {

        SandboxSession session = activeWorkspace();

        when(lifecycleService.createWorkspace(
                userId,
                binding
        )).thenReturn(session);

        var response =
                controller.createWorkspace(
                        authentication,
                        request
                );

        assertEquals(HttpStatus.OK, response.getStatusCode());

        assertNotNull(response.getBody());

        assertEquals(
                sessionId,
                response.getBody().sessionId()
        );

        assertEquals(
                SandboxSessionStatus.ACTIVE,
                response.getBody().status()
        );

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );

        verify(lifecycleService).createWorkspace(
                userId,
                binding
        );
    }

    @Test
    void outstandingReservationReturnsConflict() {

        when(lifecycleService.createWorkspace(
                userId,
                binding
        )).thenThrow(
                new SandboxReservationConflictException(
                        "An outstanding sandbox session already exists.",
                        new IllegalStateException()
                )
        );

        var failure = assertThrows(
                ResponseStatusException.class,
                () -> controller.createWorkspace(
                        authentication,
                        request
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                failure.getStatusCode()
        );

        assertEquals(
                "A previous demonstration workspace remains outstanding.",
                failure.getReason()
        );

        verify(lifecycleService).createWorkspace(
                userId,
                binding
        );
    }

    @Test
    void unexpectedDatabaseFailureIsNotTranslatedToConflict() {

        var databaseFailure =
                new org.springframework.jdbc
                        .CannotGetJdbcConnectionException(
                        "Simulated database connection failure"
                );

        when(lifecycleService.createWorkspace(
                userId,
                binding
        )).thenThrow(databaseFailure);

        var failure = assertThrows(
                org.springframework.jdbc
                        .CannotGetJdbcConnectionException.class,
                () -> controller.createWorkspace(
                        authentication,
                        request
                )
        );

        assertSame(databaseFailure, failure);
    }

    @Test
    void repeatedAuthorizedCreationReturnsSameWorkspace() {

        SandboxSession session = activeWorkspace();

        when(lifecycleService.createWorkspace(
                userId,
                binding
        )).thenReturn(session);

        var first = controller.createWorkspace(
                authentication,
                request
        );

        var second = controller.createWorkspace(
                authentication,
                request
        );

        assertEquals(HttpStatus.OK, first.getStatusCode());
        assertEquals(HttpStatus.OK, second.getStatusCode());

        assertNotNull(first.getBody());
        assertNotNull(second.getBody());

        assertEquals(
                first.getBody().sessionId(),
                second.getBody().sessionId()
        );

        assertEquals(
                sessionId,
                second.getBody().sessionId()
        );

        verify(lifecycleService, times(2))
                .createWorkspace(userId, binding);
    }

    @Test
    void resolvesOwnedWorkspace() {

        SandboxSession session = activeWorkspace();

        when(lifecycleService.resolveWorkspace(
                userId,
                binding,
                sessionId
        )).thenReturn(Optional.of(session));

        var response =
                controller.resolveWorkspace(
                        sessionId.toString(),
                        authentication,
                        request
                );

        assertEquals(HttpStatus.OK, response.getStatusCode());

        assertNotNull(response.getBody());

        assertEquals(
                sessionId,
                response.getBody().sessionId()
        );

        verify(lifecycleService).resolveWorkspace(
                userId,
                binding,
                sessionId
        );
    }

    @Test
    void rejectsUnavailableWorkspace() {

        when(lifecycleService.resolveWorkspace(
                userId,
                binding,
                sessionId
        )).thenReturn(Optional.empty());

        assertThrows(
                AccessDeniedException.class,
                () -> controller.resolveWorkspace(
                        sessionId.toString(),
                        authentication,
                        request
                )
        );
    }

    @ParameterizedTest
    @EnumSource(SandboxLifecycleService.TerminationOutcome.class)
    void terminationReportsAuthoritativeCleanupOutcome(

            SandboxLifecycleService.TerminationOutcome outcome

    ) {

        when(lifecycleService.requestTermination(
                userId,
                binding,
                sessionId
        )).thenReturn(outcome);

        var response =
                controller.terminateWorkspace(
                        sessionId.toString(),
                        authentication,
                        request
                );

        HttpStatus expectedStatus = switch (outcome) {

            case COMPLETED -> HttpStatus.NO_CONTENT;

            case PENDING -> HttpStatus.ACCEPTED;
        };

        assertEquals(
                expectedStatus,
                response.getStatusCode()
        );

        assertNull(response.getBody());

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );

        verify(lifecycleService).requestTermination(
                userId,
                binding,
                sessionId
        );

        verifyNoMoreInteractions(lifecycleService);
    }

    @Test
    void rejectsMissingAuthenticationBinding() {

        AuthenticationSessionBinding.clear(
                request.getSession()
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.createWorkspace(
                        authentication,
                        request
                )
        );

        verifyNoInteractions(lifecycleService);
    }

    @Test
    void rejectsMismatchedAuthenticationIdentity() {

        AuthenticationSessionBinding.bind(
                request.getSession(),
                new AuthenticationSessionIdentity(
                        UUID.randomUUID(),
                        binding
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.createWorkspace(
                        authentication,
                        request
                )
        );

        verifyNoInteractions(lifecycleService);
    }

    @Test
    void rejectsUnauthenticatedRequest() {

        assertThrows(
                AccessDeniedException.class,
                () -> controller.createWorkspace(
                        null,
                        request
                )
        );

        verifyNoInteractions(lifecycleService);
    }

    @Test
    void rejectsMalformedWorkspaceIdentifier() {

        ResponseStatusException failure =
                assertThrows(
                        ResponseStatusException.class,
                        () -> controller.resolveWorkspace(
                                "invalid",
                                authentication,
                                request
                        )
                );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                failure.getStatusCode()
        );

        verifyNoInteractions(lifecycleService);
    }

    @Test
    void rejectsNonActiveWorkspaceResponse() {

        SandboxSession session =
                mock(SandboxSession.class);

        when(session.status())
                .thenReturn(SandboxSessionStatus.TERMINATING);

        when(lifecycleService.createWorkspace(
                userId,
                binding
        )).thenReturn(session);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.createWorkspace(
                        authentication,
                        request
                )
        );
    }

    // ========================================================
    // Test workspace representation
    // ========================================================

    private SandboxSession activeWorkspace() {

        SandboxSession session =
                mock(SandboxSession.class);

        Instant now = Instant.now();

        when(session.id()).thenReturn(sessionId);

        when(session.status())
                .thenReturn(SandboxSessionStatus.ACTIVE);

        when(session.createdAt()).thenReturn(now);

        when(session.activatedAt()).thenReturn(now);

        when(session.expiresAt())
                .thenReturn(now.plusSeconds(600));

        return session;
    }
}