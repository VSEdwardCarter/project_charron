package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationSessionService;
import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;
import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;

import jakarta.servlet.http.HttpSessionEvent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthenticationSessionTerminationTest {

    private AuthenticationSessionService service;

    private AuthenticationSessionTermination termination;

    private AuthenticationSessionIdentity identity;

    private MockHttpSession session;

    @BeforeEach
    void setUp() {

        service = mock(AuthenticationSessionService.class);

        termination =
                new AuthenticationSessionTermination(service);

        identity = new AuthenticationSessionIdentity(
                UUID.randomUUID(),
                UUID.randomUUID()
        );

        session = new MockHttpSession();

        AuthenticationSessionBinding.bind(
                session,
                identity
        );
    }

    @Test
    void terminationInvalidatesPersistentAuthentication() {

        when(service.invalidate(
                identity,
                AuthenticationInvalidationReason.LOGOUT
        )).thenReturn(true);

        assertTrue(
                termination.terminate(
                        session,
                        AuthenticationInvalidationReason.LOGOUT
                )
        );

        verify(service).invalidate(
                identity,
                AuthenticationInvalidationReason.LOGOUT
        );
    }

    @Test
    void missingSessionRequiresNoInvalidation() {

        assertTrue(
                termination.terminate(
                        null,
                        AuthenticationInvalidationReason.LOGOUT
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void missingBindingRequiresNoInvalidation() {

        AuthenticationSessionBinding.clear(session);

        assertTrue(
                termination.terminate(
                        session,
                        AuthenticationInvalidationReason.LOGOUT
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void unsuccessfulInvalidationReportsFailure() {

        when(service.invalidate(
                identity,
                AuthenticationInvalidationReason.LOGOUT
        )).thenReturn(false);

        assertFalse(
                termination.terminate(
                        session,
                        AuthenticationInvalidationReason.LOGOUT
                )
        );

        assertEquals(
                identity,
                AuthenticationSessionBinding.resolve(session)
                        .orElseThrow()
        );
    }

    @Test
    void databaseFailureReportsFailureWithoutThrowing() {

        when(service.invalidate(
                identity,
                AuthenticationInvalidationReason.LOGOUT
        )).thenThrow(
                new DataAccessResourceFailureException(
                        "Test database unavailable"
                )
        );

        assertFalse(
                termination.terminate(
                        session,
                        AuthenticationInvalidationReason.LOGOUT
                )
        );

        assertEquals(
                identity,
                AuthenticationSessionBinding.resolve(session)
                        .orElseThrow()
        );
    }

    @Test
    void servletSessionDestructionInvalidatesAuthentication() {

        when(service.invalidate(
                identity,
                AuthenticationInvalidationReason.ADMINISTRATIVE
        )).thenReturn(true);

        var listener =
                new AuthenticationSessionListener(termination);

        listener.sessionDestroyed(
                new HttpSessionEvent(session)
        );

        verify(service).invalidate(
                identity,
                AuthenticationInvalidationReason.ADMINISTRATIVE
        );
    }

    @Test
    void logoutHandlerInvalidatesAuthentication() {

        when(service.invalidate(
                identity,
                AuthenticationInvalidationReason.LOGOUT
        )).thenReturn(true);

        var handler =
                new AuthenticationSessionLogoutHandler(
                        termination
                );

        var request = new MockHttpServletRequest();

        request.setSession(session);

        handler.logout(
                request,
                new MockHttpServletResponse(),
                null
        );

        verify(service).invalidate(
                identity,
                AuthenticationInvalidationReason.LOGOUT
        );
    }

    @Test
    void logoutWithoutSessionDoesNotCreateSession() {

        var handler =
                new AuthenticationSessionLogoutHandler(
                        termination
                );

        var request = new MockHttpServletRequest();

        handler.logout(
                request,
                new MockHttpServletResponse(),
                null
        );

        assertNull(request.getSession(false));

        verifyNoInteractions(service);
    }
}