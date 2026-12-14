package com.charron.api.security.sandbox.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SandboxSession(

        UUID id,

        UUID userId,

        UUID authenticationSessionBinding,

        UUID syntheticUserId,

        UUID syntheticOrganizationId,

        UUID syntheticMembershipId,

        SandboxSessionStatus status,

        Instant createdAt,

        Instant activatedAt,

        Instant expiresAt,

        Instant terminationRequestedAt,

        Instant terminatedAt,

        Instant updatedAt

) {

    public SandboxSession {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(authenticationSessionBinding);
        Objects.requireNonNull(syntheticUserId);
        Objects.requireNonNull(syntheticOrganizationId);
        Objects.requireNonNull(syntheticMembershipId);
        Objects.requireNonNull(status);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(expiresAt);
        Objects.requireNonNull(updatedAt);
    }
}