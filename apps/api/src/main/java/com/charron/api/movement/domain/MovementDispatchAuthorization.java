package com.charron.api.movement.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record MovementDispatchAuthorization(
        UUID id,
        UUID movementId,
        UUID manifestId,
        UUID authorizedBy,
        long operationalRevision,
        Instant authorizedAt,
        String remarks
) {

    public MovementDispatchAuthorization {

        Objects.requireNonNull(
                id,
                "Authorization ID is required"
        );

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                manifestId,
                "Manifest ID is required"
        );

        Objects.requireNonNull(
                authorizedBy,
                "Authorizing individual is required"
        );

        Objects.requireNonNull(
                authorizedAt,
                "Authorization timestamp is required"
        );

        if (operationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Operational revision cannot be negative"
            );
        }

        if (remarks != null) {

            remarks = remarks.trim();

            if (remarks.isEmpty()) {
                remarks = null;
            }
        }
    }
}