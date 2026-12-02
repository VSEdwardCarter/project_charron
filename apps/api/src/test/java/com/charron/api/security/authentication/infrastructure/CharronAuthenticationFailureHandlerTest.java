package com.charron.api.security.authentication.infrastructure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

import static org.junit.jupiter.api.Assertions.*;

class CharronAuthenticationFailureHandlerTest {

    private CharronAuthenticationFailureHandler handler;

    private MockHttpServletRequest request;

    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {

        handler =
                new CharronAuthenticationFailureHandler();

        request =
                new MockHttpServletRequest();

        response =
                new MockHttpServletResponse();
    }

    @Test
    void redirectsProviderAuthenticationFailure()
            throws Exception {

        OAuth2AuthenticationException exception =
                new OAuth2AuthenticationException(
                        new OAuth2Error(
                                "invalid_provider_response"
                        )
                );

        handler.onAuthenticationFailure(
                request,
                response,
                exception
        );

        assertGenericFailure();
    }

    @Test
    void redirectsInternalAuthenticationDenial()
            throws Exception {

        OAuth2AuthenticationException exception =
                new OAuth2AuthenticationException(
                        new OAuth2Error(
                                "charron_authentication_denied"
                        )
                );

        handler.onAuthenticationFailure(
                request,
                response,
                exception
        );

        assertGenericFailure();
    }

    @Test
    void redirectsGenericAuthenticationFailure()
            throws Exception {

        handler.onAuthenticationFailure(
                request,
                response,
                new BadCredentialsException(
                        "Invalid credentials"
                )
        );

        assertGenericFailure();
    }

    @Test
    void doesNotExposeSensitiveExceptionMessage()
            throws Exception {

        String sensitiveMessage =
                "sensitive-test-authentication-information";

        handler.onAuthenticationFailure(
                request,
                response,
                new BadCredentialsException(
                        sensitiveMessage
                )
        );

        assertFalse(
                response.getContentAsString()
                        .contains(sensitiveMessage)
        );

        assertFalse(
                response.getRedirectedUrl()
                        .contains(sensitiveMessage)
        );
    }

    @Test
    void respectsApplicationContextPath()
            throws Exception {

        request.setContextPath("/charron");

        handler.onAuthenticationFailure(
                request,
                response,
                new BadCredentialsException(
                        "Authentication failed"
                )
        );

        assertEquals(
                "/charron/login?error",
                response.getRedirectedUrl()
        );
    }

    private void assertGenericFailure() {

        assertEquals(
                302,
                response.getStatus()
        );

        assertEquals(
                "/login?error",
                response.getRedirectedUrl()
        );
    }

    @Test
    void redirectsNativeAuthenticationDenial()
            throws Exception {

        request.setMethod("POST");

        request.setRequestURI("/login");

        handler.onAuthenticationFailure(
                request,
                response,
                new BadCredentialsException(
                        "CHARRON authentication denied"
                )
        );

        assertGenericFailure();
    }

    @Test
    void redirectsNativeAuthenticationServiceFailure()
            throws Exception {

        request.setMethod("POST");

        request.setRequestURI("/login");

        handler.onAuthenticationFailure(
                request,
                response,
                new InternalAuthenticationServiceException(
                        "CHARRON authentication unavailable"
                )
        );

        assertGenericFailure();
    }

    @Test
    void redirectsUnexpectedNativeAuthenticationFailure()
            throws Exception {

        request.setMethod("POST");

        request.setRequestURI("/login");

        handler.onAuthenticationFailure(
                request,
                response,
                new BadCredentialsException(
                        "Unexpected authentication failure"
                )
        );

        assertGenericFailure();
    }

    @Test
    void respectsContextPathForNativeAuthenticationFailure()
            throws Exception {

        request.setContextPath("/charron");

        request.setMethod("POST");

        request.setRequestURI("/charron/login");

        handler.onAuthenticationFailure(
                request,
                response,
                new BadCredentialsException(
                        "CHARRON authentication denied"
                )
        );

        assertEquals(
                302,
                response.getStatus()
        );

        assertEquals(
                "/charron/login?error",
                response.getRedirectedUrl()
        );
    }

}