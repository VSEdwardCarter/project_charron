package com.charron.api.security.authentication.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record PasswordCredential(
        UUID userId,
        String passwordHash,
        Instant createdAt,
        Instant updatedAt
) {

    public PasswordCredential {

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        Objects.requireNonNull(
                passwordHash,
                "Password hash is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Update timestamp is required"
        );

        if (passwordHash.isBlank()) {
            throw new IllegalArgumentException(
                    "Password hash must not be blank"
            );
        }

        if (passwordHash.length() > 255) {
            throw new IllegalArgumentException(
                    "Password hash must not exceed 255 characters"
            );
        }

        if (!passwordHash.equals(passwordHash.strip())) {
            throw new IllegalArgumentException(
                    "Password hash must not contain surrounding whitespace"
            );
        }

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Update timestamp must not precede creation timestamp"
            );
        }
    }

    @Override
    public String toString() {

        return "PasswordCredential[" +
                "userId=" + userId +
                ", passwordHash=[REDACTED]" +
                ", createdAt=" + createdAt +
                ", updatedAt=" + updatedAt +
                "]";
    }

}