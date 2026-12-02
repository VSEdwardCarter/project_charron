package com.charron.api.security.identity.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record User(

        UUID id,

        String email,

        String displayName,

        UserStatus status,

        Instant createdAt,

        Instant updatedAt

) {

    public User {

        Objects.requireNonNull(id, "User ID is required");
        Objects.requireNonNull(status, "User status is required");
        Objects.requireNonNull(createdAt, "Creation timestamp is required");
        Objects.requireNonNull(updatedAt, "Update timestamp is required");

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "Email is required"
            );
        }

        email = email.strip();

        if (email.length() > 254) {
            throw new IllegalArgumentException(
                    "Email must not exceed 254 characters"
            );
        }

        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException(
                    "Display name is required"
            );
        }

        displayName = displayName.strip();

        if (displayName.length() > 255) {
            throw new IllegalArgumentException(
                    "Display name must not exceed 255 characters"
            );
        }

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Update timestamp cannot precede creation timestamp"
            );
        }

    }

    public boolean isActive() {
        return status == UserStatus.ACTIVE;
    }

}