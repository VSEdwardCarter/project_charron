package com.charron.api.security.authentication.application;

import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;

import java.util.UUID;

public interface AuthenticationSessionRepository {

    UUID create(UUID userId);

    boolean validate(
            UUID userId,
            UUID authenticationSessionBinding
    );

    boolean touch(
            UUID userId,
            UUID authenticationSessionBinding
    );

    boolean invalidate(
            UUID userId,
            UUID authenticationSessionBinding,
            AuthenticationInvalidationReason reason
    );
}