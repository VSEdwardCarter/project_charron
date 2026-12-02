package com.charron.api.movement.application;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MovementRepository {

    void save(
            UUID organizationId,
            Movement movement
    );

    Optional<Movement> findById(
            UUID organizationId,
            UUID id
    );

    /**
     * Retrieves an organization-owned movement and acquires
     * an exclusive database row lock.
     *
     * Must be called within an active write transaction.
     * The lock is retained until the transaction completes.
     */
    Optional<Movement> findByIdForUpdate(
            UUID organizationId,
            UUID id
    );

    /**
     * Retrieves the current operational revision of an
     * organization-owned movement.
     *
     * For authorization and verification operations, the caller
     * must first acquire the movement row lock within the same
     * transaction.
     */
    Optional<Long> findOperationalRevision(
            UUID organizationId,
            UUID movementId
    );

    List<Movement> findAll(
            UUID organizationId
    );

    boolean existsByReference(
            UUID organizationId,
            String reference
    );

    boolean updateStatus(
            UUID organizationId,
            UUID movementId,
            MovementStatus expectedStatus,
            MovementStatus targetStatus,
            Instant updatedAt
    );
}