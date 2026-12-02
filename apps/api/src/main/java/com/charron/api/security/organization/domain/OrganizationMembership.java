package com.charron.api.security.organization.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record OrganizationMembership(

        UUID id,

        UUID organizationId,

        UUID userId,

        OrganizationRole role,

        MembershipStatus status,

        Instant joinedAt,

        Instant updatedAt

) {

    public OrganizationMembership {

        Objects.requireNonNull(id, "Membership ID is required");

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        Objects.requireNonNull(
                role,
                "Organization role is required"
        );

        Objects.requireNonNull(
                status,
                "Membership status is required"
        );

        Objects.requireNonNull(
                joinedAt,
                "Membership joined timestamp is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Update timestamp is required"
        );

        if (updatedAt.isBefore(joinedAt)) {
            throw new IllegalArgumentException(
                    "Update timestamp cannot precede membership joined timestamp"
            );
        }

    }

    public boolean isActive() {
        return status == MembershipStatus.ACTIVE;
    }

}