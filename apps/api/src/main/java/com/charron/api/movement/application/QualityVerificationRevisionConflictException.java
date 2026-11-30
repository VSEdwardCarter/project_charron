package com.charron.api.movement.application;

import java.util.UUID;

public class QualityVerificationRevisionConflictException
        extends RuntimeException {

    private final UUID movementId;

    private final long expectedRevision;

    private final long currentRevision;

    public QualityVerificationRevisionConflictException(
            UUID movementId,
            long expectedRevision,
            long currentRevision
    ) {

        super(
                "Operational data changed during quality inspection. "
                        + "Expected revision: " + expectedRevision
                        + ", current revision: " + currentRevision
                        + ". A new inspection is required."
        );

        this.movementId = movementId;
        this.expectedRevision = expectedRevision;
        this.currentRevision = currentRevision;
    }

    public UUID getMovementId() {
        return movementId;
    }

    public long getExpectedRevision() {
        return expectedRevision;
    }

    public long getCurrentRevision() {
        return currentRevision;
    }
}