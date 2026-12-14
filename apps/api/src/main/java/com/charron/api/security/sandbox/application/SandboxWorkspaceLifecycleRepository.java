package com.charron.api.security.sandbox.application;

import java.time.Instant;
import java.util.UUID;

public interface SandboxWorkspaceLifecycleRepository {

    UUID provision(
            UUID sessionId,
            UUID syntheticUserId,
            UUID syntheticOrganizationId,
            UUID syntheticMembershipId,
            Instant expiresAt
    );

    boolean terminate(
            UUID sessionId,
            UUID syntheticOrganizationId
    );
}