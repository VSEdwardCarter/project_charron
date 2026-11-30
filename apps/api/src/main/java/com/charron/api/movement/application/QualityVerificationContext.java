package com.charron.api.movement.application;

import java.util.Objects;
import java.util.UUID;

public record QualityVerificationContext(
        UUID movementId,
        UUID manifestId,
        long operationalRevision,
        MovementQualityVerificationService.VerificationStatus status
) {

    public QualityVerificationContext {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                manifestId,
                "Manifest ID is required"
        );

        Objects.requireNonNull(
                status,
                "Verification status is required"
        );

        if (operationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Operational revision cannot be negative"
            );
        }
    }

    public boolean eligibleForVerification() {

        return status != MovementQualityVerificationService
                .VerificationStatus.NOT_ELIGIBLE;
    }
}