package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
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

public final class ActiveAccountFilter
        extends OncePerRequestFilter {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(ActiveAccountFilter.class);

    private final UserRepository userRepository;

    private final AuthenticationSessionTermination termination;

    private final SecurityContextLogoutHandler logoutHandler =
            new SecurityContextLogoutHandler();

    public ActiveAccountFilter(
            UserRepository userRepository,
            AuthenticationSessionTermination termination
    ) {

        this.termination = Objects.requireNonNull(
                termination
        );

        this.userRepository = Objects.requireNonNull(
                userRepository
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

        boolean active;

        try {

            active = userRepository
                    .findById(principal.getUserId())
                    .map(User::isActive)
                    .orElse(false);

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "category=SECURITY "
                            + "event=ACCOUNT_STATUS_CHECK_FAILED "
                            + "userId={}",
                    principal.getUserId()
            );

            response.setStatus(
                    HttpServletResponse.SC_SERVICE_UNAVAILABLE
            );

            return;
        }

        if (!active) {

            termination.terminate(
                    request.getSession(false),
                    AuthenticationInvalidationReason.ACCOUNT_REVOKED
            );

            logoutHandler.logout(
                    request,
                    response,
                    authentication
            );

            LOGGER.warn(
                    "category=SECURITY "
                            + "event=SESSION_REVOKED "
                            + "reason=ACCOUNT_NOT_ACTIVE "
                            + "userId={}",
                    principal.getUserId()
            );

            response.setStatus(
                    HttpServletResponse.SC_UNAUTHORIZED
            );

            response.setHeader(
                    "Cache-Control",
                    "no-store"
            );
            return;
        }

        filterChain.doFilter(request, response);
    }
}