package com.charron.api.loading.application;

import com.charron.api.loading.domain.LoadingPlan;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoadingPlanRepository {

    void insert(
            UUID organizationId,
            LoadingPlan plan
    );

    Optional<LoadingPlan> findById(
            UUID organizationId,
            UUID id
    );

    List<LoadingPlan> findByMovementId(
            UUID organizationId,
            UUID movementId
    );

    boolean existsByMovementAndCargoSpace(
            UUID organizationId,
            UUID movementId,
            UUID cargoSpaceId
    );
}