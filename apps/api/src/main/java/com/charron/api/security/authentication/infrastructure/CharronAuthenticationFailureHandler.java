package com.charron.api.security.authentication.infrastructure;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class CharronAuthenticationFailureHandler
        implements AuthenticationFailureHandler {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    CharronAuthenticationFailureHandler.class
            );

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException, ServletException {

        boolean externalDenialAlreadyLogged =
                exception instanceof
                        OAuth2AuthenticationException oauthException
                        && "charron_authentication_denied".equals(
                        oauthException.getError()
                                .getErrorCode()
                );

        boolean nativeFailureAlreadyLogged =
                "POST".equals(request.getMethod())
                        && (request.getContextPath() + "/login")
                        .equals(request.getRequestURI())
                        && (
                        "CHARRON authentication denied".equals(
                                exception.getMessage()
                        )
                                || "CHARRON authentication unavailable".equals(
                                exception.getMessage()
                        )
                );

        if (!externalDenialAlreadyLogged
                && !nativeFailureAlreadyLogged) {

            LOGGER.warn(
                    "category=SECURITY event=LOGIN_FAILURE "
                            + "reason=AUTHENTICATION_FAILED"
            );
        }

        response.sendRedirect(
                request.getContextPath()
                        + "/login?error"
        );
    }

}