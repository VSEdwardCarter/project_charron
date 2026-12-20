package com.charron.api.security.sandbox.application;

import com.charron.api.security.sandbox.domain.SandboxSession;

import java.util.Optional;
import java.util.UUID;

public interface SandboxSessionRepository {

    SandboxSession reserve(
            UUID userId,
            UUID authenticationSessionBinding
    );

    Optional<SandboxSession> resolve(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    );

    boolean requestTermination(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    );

    Optional<SandboxSession> requestTerminationDetails(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    );
}