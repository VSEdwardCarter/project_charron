package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.CharronPrincipal;

import java.io.Serializable;
import java.security.Principal;
import java.util.Objects;
import java.util.UUID;

public record CharronNativePrincipal(
        UUID userId
) implements CharronPrincipal, Principal, Serializable {

    public CharronNativePrincipal {

        Objects.requireNonNull(
                userId,
                "CHARRON user ID is required"
        );
    }

    @Override
    public UUID getUserId() {

        return userId;
    }

    @Override
    public String getName() {

        return userId.toString();
    }

}