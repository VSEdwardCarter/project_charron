package com.charron.api.security.tenant.domain;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationPermission;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record TenantContext(

        UUID userId,

        UUID organizationId,

        UUID membershipId,

        OrganizationRole role,

        Set<OrganizationPermission> permissions

) {

    public TenantContext {

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                membershipId,
                "Membership ID is required"
        );

        Objects.requireNonNull(
                role,
                "Organization role is required"
        );

        permissions = Set.copyOf(
                Objects.requireNonNull(
                        permissions,
                        "Organization permissions are required"
                )
        );
    }

    public boolean hasPermission(
            OrganizationPermission permission
    ) {

        return permission != null
                && permissions.contains(permission);
    }
}