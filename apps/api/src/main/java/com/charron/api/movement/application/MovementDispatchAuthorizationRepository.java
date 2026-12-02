package com.charron.api.movement.application;

import com.charron.api.movement.domain.MovementDispatchAuthorization;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MovementDispatchAuthorizationRepository {

    void save(
            UUID organizationId,
            MovementDispatchAuthorization authorization
    );

    Optional<MovementDispatchAuthorization> findById(
            UUID organizationId,
            UUID authorizationId
    );

    List<MovementDispatchAuthorization> findByMovementId(
            UUID organizationId,
            UUID movementId
    );

    Optional<MovementDispatchAuthorization> findForOperationalRevision(
            UUID organizationId,
            UUID movementId,
            UUID manifestId,
            long operationalRevision
    );
}