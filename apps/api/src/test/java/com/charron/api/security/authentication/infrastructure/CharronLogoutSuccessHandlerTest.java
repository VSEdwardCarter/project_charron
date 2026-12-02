package com.charron.api.security.authentication.infrastructure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CharronLogoutSuccessHandlerTest {

    private CharronLogoutSuccessHandler handler;

    private MockHttpServletRequest request;

    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {

        handler =
                new CharronLogoutSuccessHandler();

        request =
                new MockHttpServletRequest();

        response =
                new MockHttpServletResponse();
    }

    @Test
    void completesCharronUserLogout()
            throws Exception {

        OAuth2AuthenticationToken authentication =
                createAuthentication();

        handler.onLogoutSuccess(
                request,
                response,
                authentication
        );

        assertLogoutRedirect();
    }

    @Test
    void handlesMissingAuthentication()
            throws Exception {

        handler.onLogoutSuccess(
                request,
                response,
                null
        );

        assertLogoutRedirect();
    }

    @Test
    void handlesUnsupportedAuthenticationType()
            throws Exception {

        handler.onLogoutSuccess(
                request,
                response,
                new UsernamePasswordAuthenticationToken(
                        "test-user",
                        "test-credential"
                )
        );

        assertLogoutRedirect();
    }

    @Test
    void respectsApplicationContextPath()
            throws Exception {

        request.setContextPath("/charron");

        handler.onLogoutSuccess(
                request,
                response,
                createAuthentication()
        );

        assertEquals(
                "/charron/login?logout",
                response.getRedirectedUrl()
        );
    }

    private void assertLogoutRedirect() {

        assertEquals(
                302,
                response.getStatus()
        );

        assertEquals(
                "/login?logout",
                response.getRedirectedUrl()
        );
    }

    private OAuth2AuthenticationToken
    createAuthentication() {

        Instant issuedAt =
                Instant.parse("2026-01-01T00:00:00Z");

        OidcIdToken token =
                new OidcIdToken(
                        "test-id-token",
                        issuedAt,
                        issuedAt.plusSeconds(3600),
                        Map.of(
                                "iss",
                                "https://accounts.google.com",
                                "sub",
                                "google-test-subject"
                        )
                );

        DefaultOidcUser providerUser =
                new DefaultOidcUser(
                        List.of(
                                new SimpleGrantedAuthority(
                                        "OIDC_USER"
                                )
                        ),
                        token
                );

        CharronOidcUser principal =
                new CharronOidcUser(
                        UUID.randomUUID(),
                        providerUser
                );

        return new OAuth2AuthenticationToken(
                principal,
                principal.getAuthorities(),
                "google"
        );
    }

    @Test
    void completesNativeUserLogout()
            throws Exception {

        handler.onLogoutSuccess(
                request,
                response,
                createNativeAuthentication()
        );

        assertLogoutRedirect();
    }

    @Test
    void respectsContextPathForNativeLogout()
            throws Exception {

        request.setContextPath("/charron");

        handler.onLogoutSuccess(
                request,
                response,
                createNativeAuthentication()
        );

        assertEquals(
                302,
                response.getStatus()
        );

        assertEquals(
                "/charron/login?logout",
                response.getRedirectedUrl()
        );
    }

    @Test
    void completesLogoutForNativeAndExternalAuthentication()
            throws Exception {

        handler.onLogoutSuccess(
                request,
                response,
                createNativeAuthentication()
        );

        assertLogoutRedirect();

        response = new MockHttpServletResponse();

        handler.onLogoutSuccess(
                request,
                response,
                createAuthentication()
        );

        assertLogoutRedirect();
    }

    private UsernamePasswordAuthenticationToken
    createNativeAuthentication() {

        CharronNativePrincipal principal =
                new CharronNativePrincipal(
                        UUID.randomUUID()
                );

        return UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_AUTHENTICATED_USER"
                        )
                )
        );
    }
}