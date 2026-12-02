package com.charron.api.loading.application;

import com.charron.api.loading.domain.LoadingPlanCargo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoadingPlanCargoRepository {

    void insert(
            UUID organizationId,
            LoadingPlanCargo cargoLine
    );

    Optional<LoadingPlanCargo> findById(
            UUID organizationId,
            UUID id
    );

    List<LoadingPlanCargo> findByLoadingPlanId(
            UUID organizationId,
            UUID loadingPlanId
    );

    boolean existsByLoadingPlanAndCargo(
            UUID organizationId,
            UUID loadingPlanId,
            UUID cargoId
    );

    void updateQuantity(
            UUID organizationId,
            LoadingPlanCargo cargoLine
    );

    void deleteById(
            UUID organizationId,
            UUID id
    );
}