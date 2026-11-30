package com.charron.api.movement.application;

import com.charron.api.movement.domain.MovementDispatchAuthorization;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MovementDispatchAuthorizationRepository {

    void save(MovementDispatchAuthorization authorization);

    Optional<MovementDispatchAuthorization> findById(
            UUID authorizationId
    );

    List<MovementDispatchAuthorization> findByMovementId(
            UUID movementId
    );

    Optional<MovementDispatchAuthorization> findForOperationalRevision(
            UUID movementId,
            UUID manifestId,
            long operationalRevision
    );
}