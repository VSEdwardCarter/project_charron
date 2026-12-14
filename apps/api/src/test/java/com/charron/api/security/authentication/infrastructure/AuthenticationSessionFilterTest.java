package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationSessionService;
import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthenticationSessionFilterTest {

    private AuthenticationSessionService service;

    private AuthenticationSessionFilter filter;

    private MockHttpServletRequest request;

    private MockHttpServletResponse response;

    private MockHttpSession session;

    private FilterChain chain;

    private UUID userId;

    private AuthenticationSessionIdentity identity;

    @BeforeEach
    void setUp() {

        SecurityContextHolder.clearContext();

        service = mock(AuthenticationSessionService.class);

        filter = new AuthenticationSessionFilter(service);

        request = new MockHttpServletRequest(
                "GET",
                "/api/auth/session"
        );

        response = new MockHttpServletResponse();

        session = new MockHttpSession();

        request.setSession(session);

        chain = mock(FilterChain.class);

        userId = UUID.randomUUID();

        identity = new AuthenticationSessionIdentity(
                userId,
                UUID.randomUUID()
        );

        AuthenticationSessionBinding.bind(
                session,
                identity
        );

        var authentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        new CharronNativePrincipal(userId),
                        null,
                        List.of()
                );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }

    @AfterEach
    void tearDown() {

        SecurityContextHolder.clearContext();
    }

    @Test
    void validAuthenticationRenewsActivityAndContinues()
            throws Exception {

        when(service.recordActivity(identity))
                .thenReturn(true);

        filter.doFilter(request, response, chain);

        verify(service).recordActivity(identity);

        verify(chain).doFilter(request, response);

        assertFalse(session.isInvalid());
    }

    @Test
    void expiredOrInvalidatedAuthenticationIsRejected()
            throws Exception {

        when(service.recordActivity(identity))
                .thenReturn(false);

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());

        assertEquals(
                "no-store",
                response.getHeader("Cache-Control")
        );

        assertTrue(session.isInvalid());

        assertNull(
                SecurityContextHolder.getContext()
                        .getAuthentication()
        );

        verify(service).recordActivity(identity);

        verifyNoInteractions(chain);
    }

    @Test
    void mismatchedPrincipalAndBindingAreRejected()
            throws Exception {

        var mismatchedIdentity =
                new AuthenticationSessionIdentity(
                        UUID.randomUUID(),
                        identity.authenticationSessionBinding()
                );

        AuthenticationSessionBinding.bind(
                session,
                mismatchedIdentity
        );

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());

        assertEquals(
                "no-store",
                response.getHeader("Cache-Control")
        );

        assertTrue(session.isInvalid());

        assertNull(
                SecurityContextHolder.getContext()
                        .getAuthentication()
        );

        verifyNoInteractions(service, chain);
    }

    @Test
    void databaseFailureReturnsServiceUnavailable()
            throws Exception {

        when(service.recordActivity(identity))
                .thenThrow(
                        new DataAccessResourceFailureException(
                                "Test database unavailable"
                        )
                );

        filter.doFilter(request, response, chain);

        assertEquals(503, response.getStatus());

        assertEquals(
                "no-store",
                response.getHeader("Cache-Control")
        );

        assertFalse(session.isInvalid());

        verify(service).recordActivity(identity);

        verifyNoInteractions(chain);
    }

    @Test
    void missingBindingRetainsTransitionalCompatibility()
            throws Exception {

        AuthenticationSessionBinding.clear(session);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);

        verifyNoInteractions(service);

        assertFalse(session.isInvalid());
    }

    @Test
    void unauthenticatedRequestContinuesWithoutRenewal()
            throws Exception {

        SecurityContextHolder.clearContext();

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);

        verifyNoInteractions(service);
    }

    @Test
    void nonCharronPrincipalContinuesWithoutRenewal()
            throws Exception {

        var authentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        "external-test-principal",
                        null,
                        List.of()
                );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);

        verifyNoInteractions(service);
    }
}