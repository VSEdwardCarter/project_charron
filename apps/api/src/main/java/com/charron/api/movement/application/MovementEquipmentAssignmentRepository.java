package com.charron.api.movement.application;

import com.charron.api.movement.domain.MovementEquipmentAssignment;
import com.charron.api.movement.domain.MovementEquipmentRole;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MovementEquipmentAssignmentRepository {

    void insert(
            UUID organizationId,
            MovementEquipmentAssignment assignment
    );

    Optional<MovementEquipmentAssignment> findById(
            UUID organizationId,
            UUID id
    );

    List<MovementEquipmentAssignment> findByMovementId(
            UUID organizationId,
            UUID movementId
    );

    boolean existsByMovementAndEquipmentAndRole(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId,
            MovementEquipmentRole role
    );
}