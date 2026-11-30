package com.charron.api.movement.application;

import java.util.Objects;
import java.util.UUID;

public record DispatchAuthorizationContext(
        UUID movementId,
        UUID manifestId,
        long operationalRevision,
        DispatchAssessment assessment
) {

    public DispatchAuthorizationContext {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                assessment,
                "Dispatch assessment is required"
        );

        if (operationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Operational revision cannot be negative"
            );
        }

        if (!movementId.equals(assessment.movementId())) {

            throw new IllegalArgumentException(
                    "Assessment must belong to the movement"
            );
        }
    }

    public boolean eligibleForAuthorization() {

        return manifestId != null
                && !assessment.hasBlockingFindings();
    }
}