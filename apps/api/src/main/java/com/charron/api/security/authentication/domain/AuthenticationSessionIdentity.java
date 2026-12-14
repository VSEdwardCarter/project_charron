package com.charron.api.security.authentication.domain;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public record AuthenticationSessionIdentity(

        UUID userId,

        UUID authenticationSessionBinding

) implements Serializable {

    public AuthenticationSessionIdentity {

        Objects.requireNonNull(
                userId,
                "Authenticated user identity is required"
        );

        Objects.requireNonNull(
                authenticationSessionBinding,
                "Authentication session binding is required"
        );
    }
}