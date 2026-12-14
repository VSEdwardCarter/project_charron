package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationSessionService;
import com.charron.api.security.authentication.domain.CharronPrincipal;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;

public class AuthenticationSessionFilter
        extends OncePerRequestFilter {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    AuthenticationSessionFilter.class
            );

    private final AuthenticationSessionService
            authenticationSessionService;

    private final SecurityContextLogoutHandler
            logoutHandler = new SecurityContextLogoutHandler();

    public AuthenticationSessionFilter(
            AuthenticationSessionService authenticationSessionService
    ) {

        this.authenticationSessionService =
                Objects.requireNonNull(
                        authenticationSessionService
                );
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        Authentication authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal()
                instanceof CharronPrincipal principal)) {

            filterChain.doFilter(request, response);

            return;
        }

        boolean valid;

        try {

            var identity =
                    AuthenticationSessionBinding.resolve(
                            request.getSession(false)
                    );

            // Transitional compatibility for existing
            // organization sessions established before
            // persistent authentication was introduced.
            //
            // Sandbox admission must independently require
            // a valid persistent authentication binding.

            if (identity.isEmpty()) {

                valid = true;

            } else {

                var sessionIdentity = identity.get();

                valid = principal.getUserId()
                        .equals(sessionIdentity.userId())

                        && authenticationSessionService
                        .recordActivity(sessionIdentity);
            }

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "category=SECURITY "
                            + "event=AUTHENTICATION_SESSION_VALIDATION_FAILURE "
                            + "exceptionType={}",
                    exception.getClass().getSimpleName()
            );

            response.setHeader(
                    "Cache-Control",
                    "no-store"
            );

            response.setStatus(
                    HttpServletResponse.SC_SERVICE_UNAVAILABLE
            );

            return;
        }

        if (!valid) {

            LOGGER.warn(
                    "category=SECURITY "
                            + "event=AUTHENTICATION_SESSION_REJECTED "
                            + "userId={}",
                    principal.getUserId()
            );

            logoutHandler.logout(
                    request,
                    response,
                    authentication
            );

            response.setHeader(
                    "Cache-Control",
                    "no-store"
            );

            response.setStatus(
                    HttpServletResponse.SC_UNAUTHORIZED
            );

            return;
        }

        filterChain.doFilter(request, response);
    }
}