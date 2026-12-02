package com.charron.api.movement.application;

import com.charron.api.movement.domain.MovementManifest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MovementManifestRepository {

    void save(
            UUID organizationId,
            MovementManifest manifest
    );

    Optional<MovementManifest> findById(
            UUID organizationId,
            UUID manifestId
    );

    Optional<MovementManifest> findByMovementIdAndVersion(
            UUID organizationId,
            UUID movementId,
            int version
    );

    Optional<MovementManifest> findLatestByMovementId(
            UUID organizationId,
            UUID movementId
    );

    List<MovementManifest> findByMovementId(
            UUID organizationId,
            UUID movementId
    );

    int findLatestVersion(
            UUID organizationId,
            UUID movementId
    );
}