package com.charron.api.movement.web;

import java.util.UUID;

public record DispatchExecutionRequest(

        UUID expectedAuthorizationId,

        Long expectedOperationalRevision

) {

    public DispatchExecutionRequest {

        if (expectedAuthorizationId == null) {

            throw new IllegalArgumentException(
                    "Expected dispatch authorization ID is required"
            );
        }

        if (expectedOperationalRevision == null) {

            throw new IllegalArgumentException(
                    "Expected operational revision is required"
            );
        }

        if (expectedOperationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected operational revision cannot be negative"
            );
        }
    }
}