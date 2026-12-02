package com.charron.api.security.organization.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Organization(

        UUID id,

        String name,

        OrganizationStatus status,

        Instant createdAt,

        Instant updatedAt

) {

    public Organization {

        Objects.requireNonNull(id, "Organization ID is required");
        Objects.requireNonNull(status, "Organization status is required");
        Objects.requireNonNull(createdAt, "Creation timestamp is required");
        Objects.requireNonNull(updatedAt, "Update timestamp is required");

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(
                    "Organization name is required"
            );
        }

        name = name.strip();

        if (name.length() > 255) {
            throw new IllegalArgumentException(
                    "Organization name must not exceed 255 characters"
            );
        }

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Update timestamp cannot precede creation timestamp"
            );
        }

    }

    public boolean isActive() {
        return status == OrganizationStatus.ACTIVE;
    }

}