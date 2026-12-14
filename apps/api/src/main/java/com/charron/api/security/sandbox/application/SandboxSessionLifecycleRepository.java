package com.charron.api.security.sandbox.application;

import com.charron.api.security.sandbox.domain.SandboxSession;

import java.util.List;
import java.util.UUID;

public interface SandboxSessionLifecycleRepository {

    boolean activate(UUID sessionId);

    boolean forceTermination(UUID sessionId);

    boolean confirmTermination(UUID sessionId);

    int expireSessions();

    int terminateForAuthenticationSession(
            UUID authenticationSessionBinding
    );

    List<SandboxSession> findPending(int limit);
}