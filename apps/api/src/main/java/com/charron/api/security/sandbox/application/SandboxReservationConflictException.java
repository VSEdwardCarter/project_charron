package com.charron.api.security.sandbox.application;

public final class SandboxReservationConflictException
        extends RuntimeException {

    public SandboxReservationConflictException(
            String message,
            Throwable cause
    ) {

        super(message, cause);
    }
}