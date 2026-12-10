package com.charron.api.security.identity.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public record User(

        UUID id,

        String email,

        String displayName,

        UserStatus status,

        Instant createdAt,

        Instant updatedAt,

        String username,

        String firstName,

        String lastName,

        Instant emailVerifiedAt

) {

    private static final Pattern USERNAME_PATTERN =
            Pattern.compile("^[a-z0-9][a-z0-9._-]{2,63}$");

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

        if (username != null) {

            username = username.strip()
                    .toLowerCase(Locale.ROOT);

            if (!USERNAME_PATTERN.matcher(username).matches()) {

                throw new IllegalArgumentException(
                        "Invalid username"
                );
            }
        }

        firstName = normalizeName(firstName, "First name");

        lastName = normalizeName(lastName, "Last name");
    }

    // Preserve compatibility with existing identities and callers.

    public User(
            UUID id,
            String email,
            String displayName,
            UserStatus status,
            Instant createdAt,
            Instant updatedAt
    ) {

        this(
                id,
                email,
                displayName,
                status,
                createdAt,
                updatedAt,
                null,
                null,
                null,
                null
        );
    }

    public boolean isActive() {
        return status == UserStatus.ACTIVE;
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    private static String normalizeName(
            String value,
            String fieldName
    ) {

        if (value == null) {
            return null;
        }

        String normalized = value.strip();

        if (normalized.isBlank()) {

            throw new IllegalArgumentException(
                    fieldName + " must not be blank"
            );
        }

        if (normalized.length() > 100) {

            throw new IllegalArgumentException(
                    fieldName + " must not exceed 100 characters"
            );
        }

        return normalized;
    }
}