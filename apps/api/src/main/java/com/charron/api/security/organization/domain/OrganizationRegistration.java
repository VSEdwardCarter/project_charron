package com.charron.api.security.organization.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

public record OrganizationRegistration(

        UUID id,

        UUID organizationId,

        String registrationType,

        String registrationValue,

        String source,

        Instant createdAt,

        Instant updatedAt

) {

    public OrganizationRegistration {

        Objects.requireNonNull(
                id,
                "Registration ID is required"
        );

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Update timestamp is required"
        );

        registrationType = requiredText(
                registrationType,
                50,
                "Registration type",
                true
        );

        registrationValue = requiredText(
                registrationValue,
                255,
                "Registration value",
                false
        );

        source = requiredText(
                source,
                50,
                "Registration source",
                true
        );

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Update timestamp cannot precede creation timestamp"
            );
        }

    }

    private static String requiredText(
            String value,
            int maxLength,
            String field,
            boolean uppercase
    ) {

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    field + " is required"
            );
        }

        String normalized = value.strip();

        if (uppercase) {
            normalized = normalized.toUpperCase(Locale.ROOT);
        }

        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(
                    field + " must not exceed "
                            + maxLength + " characters"
            );
        }

        return normalized;
    }

}