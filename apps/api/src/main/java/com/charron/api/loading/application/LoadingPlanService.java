package com.charron.api.loading.application;

import com.charron.api.loading.domain.LoadingPlan;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class LoadingPlanService {

    private final LoadingPlanRepository repository;
    private final CargoSpaceOwnershipChecker cargoSpaceOwnershipChecker;
    private final LoadingPlanEligibilityChecker eligibilityChecker;
    private final LoadingMovementLock movementLock;

    public LoadingPlanService(
            LoadingPlanRepository repository,
            CargoSpaceOwnershipChecker cargoSpaceOwnershipChecker,
            LoadingPlanEligibilityChecker eligibilityChecker,
            LoadingMovementLock movementLock
    ) {
        this.repository =
                Objects.requireNonNull(repository);

        this.cargoSpaceOwnershipChecker =
                Objects.requireNonNull(cargoSpaceOwnershipChecker);

        this.eligibilityChecker =
                Objects.requireNonNull(eligibilityChecker);

        this.movementLock =
                Objects.requireNonNull(movementLock);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LoadingPlan create(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId,
            UUID cargoSpaceId
    ) {

        Objects.requireNonNull(organizationId);

        if (movementId == null
                || equipmentId == null
                || cargoSpaceId == null) {

            throw new InvalidLoadingPlanException(
                    "Movement, equipment, and cargo space are required"
            );
        }

        if (!movementLock.acquire(
                organizationId,
                movementId
        )) {

            throw new LoadingPlanNotFoundException(
                    "Movement does not exist: " + movementId
            );
        }

        if (!eligibilityChecker.equipmentAssignedToMovement(
                organizationId,
                movementId,
                equipmentId
        )) {

            throw new LoadingPlanConflictException(
                    "Equipment is not assigned to the movement"
            );
        }

        if (!cargoSpaceOwnershipChecker.belongsToEquipment(
                organizationId,
                cargoSpaceId,
                equipmentId
        )) {

            throw new InvalidLoadingPlanException(
                    "Cargo space does not belong to the selected equipment"
            );
        }

        if (repository.existsByMovementAndCargoSpace(
                organizationId,
                movementId,
                cargoSpaceId
        )) {

            throw new LoadingPlanConflictException(
                    "A loading plan already exists for this "
                            + "movement and cargo space"
            );
        }

        LoadingPlan plan = LoadingPlan.create(
                movementId,
                equipmentId,
                cargoSpaceId
        );

        repository.insert(
                organizationId,
                plan
        );

        return plan;
    }

    @Transactional(readOnly = true)
    public LoadingPlan getById(
            UUID organizationId,
            UUID planId
    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(
                planId,
                "Loading plan ID is required"
        );

        return repository.findById(
                        organizationId,
                        planId
                )
                .orElseThrow(
                        () -> new LoadingPlanNotFoundException(
                                "Loading plan does not exist: "
                                        + planId
                        )
                );
    }

    @Transactional(readOnly = true)
    public List<LoadingPlan> getByMovementId(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        if (!eligibilityChecker.movementExists(
                organizationId,
                movementId
        )) {

            throw new LoadingPlanNotFoundException(
                    "Movement does not exist: " + movementId
            );
        }

        return repository.findByMovementId(
                organizationId,
                movementId
        );
    }
}