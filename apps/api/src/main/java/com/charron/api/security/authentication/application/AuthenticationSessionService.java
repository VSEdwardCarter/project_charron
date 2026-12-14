package com.charron.api.security.authentication.application;

import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;
import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;

import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

@Service
public class AuthenticationSessionService {

    private final AuthenticationSessionRepository repository;

    public AuthenticationSessionService(
            AuthenticationSessionRepository repository
    ) {

        this.repository = Objects.requireNonNull(repository);
    }

    // ========================================================
    // Register successful authentication
    // ========================================================

    public AuthenticationSessionIdentity register(
            UUID userId
    ) {

        Objects.requireNonNull(userId);

        UUID authenticationSessionBinding =
                repository.create(userId);

        return new AuthenticationSessionIdentity(
                userId,
                authenticationSessionBinding
        );
    }

    // ========================================================
    // Validate without extending authentication lifetime
    // ========================================================

    public boolean validate(
            AuthenticationSessionIdentity identity
    ) {

        Objects.requireNonNull(identity);

        return repository.validate(
                identity.userId(),
                identity.authenticationSessionBinding()
        );
    }

    // ========================================================
    // Validate and renew authenticated activity
    // ========================================================

    public boolean recordActivity(
            AuthenticationSessionIdentity identity
    ) {

        Objects.requireNonNull(identity);

        return repository.touch(
                identity.userId(),
                identity.authenticationSessionBinding()
        );
    }

    // ========================================================
    // Permanently invalidate authentication
    // ========================================================

    public boolean invalidate(
            AuthenticationSessionIdentity identity,
            AuthenticationInvalidationReason reason
    ) {

        Objects.requireNonNull(identity);
        Objects.requireNonNull(reason);

        return repository.invalidate(
                identity.userId(),
                identity.authenticationSessionBinding(),
                reason
        );
    }
}