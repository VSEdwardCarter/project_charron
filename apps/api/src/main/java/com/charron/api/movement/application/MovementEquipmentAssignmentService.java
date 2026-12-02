package com.charron.api.movement.application;

import com.charron.api.movement.domain.MovementEquipmentAssignment;
import com.charron.api.movement.domain.MovementEquipmentRole;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class MovementEquipmentAssignmentService {

    private final MovementEquipmentAssignmentRepository assignmentRepository;
    private final MovementRepository movementRepository;
    private final EquipmentExistenceChecker equipmentExistenceChecker;

    public MovementEquipmentAssignmentService(
            MovementEquipmentAssignmentRepository assignmentRepository,
            MovementRepository movementRepository,
            EquipmentExistenceChecker equipmentExistenceChecker
    ) {

        this.assignmentRepository =
                Objects.requireNonNull(assignmentRepository);

        this.movementRepository =
                Objects.requireNonNull(movementRepository);

        this.equipmentExistenceChecker =
                Objects.requireNonNull(equipmentExistenceChecker);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MovementEquipmentAssignment assign(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId,
            MovementEquipmentRole role
    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                equipmentId,
                "Equipment ID is required"
        );

        Objects.requireNonNull(
                role,
                "Assignment role is required"
        );

        movementRepository.findByIdForUpdate(
                        organizationId,
                        movementId
                )
                .orElseThrow(
                        () -> new MovementNotFoundException(
                                movementId
                        )
                );

        if (!equipmentExistenceChecker.existsById(
                organizationId,
                equipmentId
        )) {

            throw new EquipmentNotFoundException(equipmentId);
        }

        if (assignmentRepository.existsByMovementAndEquipmentAndRole(
                organizationId,
                movementId,
                equipmentId,
                role
        )) {

            throw new DuplicateMovementEquipmentAssignmentException(
                    movementId,
                    equipmentId,
                    role
            );
        }

        MovementEquipmentAssignment assignment =
                MovementEquipmentAssignment.assign(
                        movementId,
                        equipmentId,
                        role
                );

        try {

            assignmentRepository.insert(
                    organizationId,
                    assignment
            );

        } catch (DuplicateKeyException exception) {

            throw new DuplicateMovementEquipmentAssignmentException(
                    movementId,
                    equipmentId,
                    role
            );
        }

        return assignment;
    }

    @Transactional(readOnly = true)
    public List<MovementEquipmentAssignment> findByMovementId(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        if (movementRepository.findById(
                organizationId,
                movementId
        ).isEmpty()) {

            throw new MovementNotFoundException(movementId);
        }

        return assignmentRepository.findByMovementId(
                organizationId,
                movementId
        );
    }
}