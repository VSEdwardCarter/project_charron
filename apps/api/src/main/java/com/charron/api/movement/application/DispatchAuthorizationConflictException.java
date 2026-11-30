package com.charron.api.movement.application;

import java.util.Objects;
import java.util.UUID;

public class DispatchAuthorizationConflictException
        extends RuntimeException {

    private final UUID movementId;

    private final String code;

    public DispatchAuthorizationConflictException(
            UUID movementId,
            String code,
            String message
    ) {

        super(message);

        this.movementId = Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        this.code = Objects.requireNonNull(
                code,
                "Conflict code is required"
        );
    }

    public UUID getMovementId() {
        return movementId;
    }

    public String getCode() {
        return code;
    }
}