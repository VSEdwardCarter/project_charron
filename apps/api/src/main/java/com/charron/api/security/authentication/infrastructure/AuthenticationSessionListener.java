package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;

import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;

import java.util.Objects;

public final class AuthenticationSessionListener
        implements HttpSessionListener {

    private final AuthenticationSessionTermination termination;

    public AuthenticationSessionListener(
            AuthenticationSessionTermination termination
    ) {

        this.termination = Objects.requireNonNull(
                termination
        );
    }

    @Override
    public void sessionDestroyed(
            HttpSessionEvent event
    ) {

        termination.terminate(
                event.getSession(),
                AuthenticationInvalidationReason.ADMINISTRATIVE
        );
    }
}