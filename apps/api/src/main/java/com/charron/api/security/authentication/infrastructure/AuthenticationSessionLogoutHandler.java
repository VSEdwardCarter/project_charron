package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutHandler;

import java.util.Objects;

public final class AuthenticationSessionLogoutHandler
        implements LogoutHandler {

    private final AuthenticationSessionTermination termination;

    public AuthenticationSessionLogoutHandler(
            AuthenticationSessionTermination termination
    ) {

        this.termination = Objects.requireNonNull(
                termination
        );
    }

    @Override
    public void logout(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication
    ) {

        termination.terminate(
                request.getSession(false),
                AuthenticationInvalidationReason.LOGOUT
        );
    }
}