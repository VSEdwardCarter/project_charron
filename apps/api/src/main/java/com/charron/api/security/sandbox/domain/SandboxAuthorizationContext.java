package com.charron.api.security.sandbox.domain;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.tenant.domain.TenantContext;

import java.util.Objects;
import java.util.UUID;

public record SandboxAuthorizationContext(

        AuthenticationSessionIdentity authenticationIdentity,

        UUID sessionId,

        UUID syntheticUserId,

        UUID syntheticOrganizationId,

        UUID syntheticMembershipId

) {

    public SandboxAuthorizationContext {

        Objects.requireNonNull(authenticationIdentity);
        Objects.requireNonNull(sessionId);
        Objects.requireNonNull(syntheticUserId);
        Objects.requireNonNull(syntheticOrganizationId);
        Objects.requireNonNull(syntheticMembershipId);
    }

    public static SandboxAuthorizationContext from(
            AuthenticationSessionIdentity authenticationIdentity,
            SandboxSession session
    ) {

        Objects.requireNonNull(authenticationIdentity);
        Objects.requireNonNull(session);

        if (session.status() != SandboxSessionStatus.ACTIVE) {

            throw new IllegalArgumentException(
                    "Sandbox session must be active"
            );
        }

        if (!authenticationIdentity.userId()
                .equals(session.userId())
                || !authenticationIdentity.authenticationSessionBinding()
                .equals(session.authenticationSessionBinding())) {

            throw new IllegalArgumentException(
                    "Sandbox authentication identity mismatch"
            );
        }

        return new SandboxAuthorizationContext(
                authenticationIdentity,
                session.id(),
                session.syntheticUserId(),
                session.syntheticOrganizationId(),
                session.syntheticMembershipId()
        );
    }

    public boolean matches(TenantContext context) {

        return context != null
                && context.isSandbox()
                && syntheticUserId.equals(context.userId())
                && syntheticOrganizationId.equals(
                context.organizationId()
        )
                && syntheticMembershipId.equals(
                context.membershipId()
        );
    }
}