package com.charron.api.loading.application;

import java.util.UUID;

public interface LoadingPlanEligibilityChecker {

    boolean movementExists(
            UUID organizationId,
            UUID movementId
    );

    boolean equipmentAssignedToMovement(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId
    );
}