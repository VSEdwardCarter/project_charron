package com.charron.api.security.authentication.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ExternalIdentity(

        UUID id,

        UUID userId,

        String issuer,

        String subject,

        Instant createdAt,

        Instant lastAuthenticatedAt

) {

    public ExternalIdentity {

        Objects.requireNonNull(
                id,
                "External identity ID is required"
        );

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        if (issuer == null || issuer.isBlank()) {
            throw new IllegalArgumentException(
                    "Identity issuer is required"
            );
        }

        if (!issuer.equals(issuer.strip())) {
            throw new IllegalArgumentException(
                    "Identity issuer must not contain surrounding whitespace"
            );
        }

        if (issuer.length() > 512) {
            throw new IllegalArgumentException(
                    "Identity issuer must not exceed 512 characters"
            );
        }

        if (subject == null || subject.isBlank()) {
            throw new IllegalArgumentException(
                    "Identity subject is required"
            );
        }

        if (!subject.equals(subject.strip())) {
            throw new IllegalArgumentException(
                    "Identity subject must not contain surrounding whitespace"
            );
        }

        if (subject.length() > 255) {
            throw new IllegalArgumentException(
                    "Identity subject must not exceed 255 characters"
            );
        }

        if (lastAuthenticatedAt != null
                && lastAuthenticatedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Last authentication timestamp cannot precede creation"
            );
        }
    }

    public boolean hasAuthenticated() {
        return lastAuthenticatedAt != null;
    }

}