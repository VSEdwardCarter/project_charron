package com.charron.api.security.sandbox.application;

public interface SandboxAuthorizationMaintenanceRepository {

    int cleanupCompletedAuthorizations(int batchSize);
}