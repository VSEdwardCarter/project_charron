package com.charron.api.loading.application;

import com.charron.api.loading.domain.LoadingPlanArrangement;

import java.util.Optional;
import java.util.UUID;

public interface LoadingPlanArrangementRepository {

    void save(
            UUID organizationId,
            LoadingPlanArrangement arrangement
    );

    Optional<LoadingPlanArrangement> findByLoadingPlanId(
            UUID organizationId,
            UUID loadingPlanId
    );

    void deleteByLoadingPlanId(
            UUID organizationId,
            UUID loadingPlanId
    );
}