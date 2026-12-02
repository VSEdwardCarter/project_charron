package com.charron.api.loading.application;

import java.util.UUID;

public interface LoadingMovementLock {

    /**
     * Acquires an exclusive lock on an organization-owned
     * movement within the current transaction.
     *
     * Returns false if the movement does not exist
     * within the specified organization.
     */
    boolean acquire(
            UUID organizationId,
            UUID movementId
    );
}