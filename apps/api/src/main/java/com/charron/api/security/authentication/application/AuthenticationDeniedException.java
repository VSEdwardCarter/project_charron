package com.charron.api.security.authentication.application;

import java.util.Objects;

public class AuthenticationDeniedException
        extends RuntimeException {

    public enum Reason {

        EXTERNAL_IDENTITY_NOT_LINKED,
        USER_NOT_FOUND,
        ACCOUNT_SUSPENDED,
        ACCOUNT_DEACTIVATED,
        INVALID_CREDENTIALS,
        PASSWORD_CREDENTIAL_NOT_CONFIGURED,
        INVALID_STORED_PASSWORD_HASH

    }

    private final Reason reason;

    public AuthenticationDeniedException(Reason reason) {

        super("CHARRON authentication denied");

        this.reason = Objects.requireNonNull(
                reason,
                "Denial reason is required"
        );
    }

    public Reason getReason() {

        return reason;
    }

}