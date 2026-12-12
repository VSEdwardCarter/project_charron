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

        Set<OrganizationPermission> permissions,

        ExecutionMode executionMode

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

        Objects.requireNonNull(
                executionMode,
                "Execution mode is required"
        );
    }

    public TenantContext(
            UUID userId,
            UUID organizationId,
            UUID membershipId,
            OrganizationRole role,
            Set<OrganizationPermission> permissions
    ) {

        this(
                userId,
                organizationId,
                membershipId,
                role,
                permissions,
                ExecutionMode.ORGANIZATION
        );
    }

    public boolean hasPermission(
            OrganizationPermission permission
    ) {

        return permission != null
                && permissions.contains(permission);
    }

    public boolean isSandbox() {

        return executionMode == ExecutionMode.SANDBOX;
    }
}