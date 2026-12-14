package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;

import jakarta.servlet.http.HttpSession;

import java.util.Objects;
import java.util.Optional;

public final class AuthenticationSessionBinding {

    private static final String SESSION_ATTRIBUTE =
            AuthenticationSessionBinding.class.getName()
                    + ".IDENTITY";

    private AuthenticationSessionBinding() {
    }

    // ========================================================
    // Bind persistent authentication identity
    // ========================================================

    public static void bind(
            HttpSession session,
            AuthenticationSessionIdentity identity
    ) {

        Objects.requireNonNull(session);
        Objects.requireNonNull(identity);

        session.setAttribute(
                SESSION_ATTRIBUTE,
                identity
        );
    }

    // ========================================================
    // Resolve existing authentication identity
    // ========================================================

    public static Optional<AuthenticationSessionIdentity> resolve(
            HttpSession session
    ) {

        if (session == null) {
            return Optional.empty();
        }

        Object attribute = session.getAttribute(
                SESSION_ATTRIBUTE
        );

        if (attribute instanceof
                AuthenticationSessionIdentity identity) {

            return Optional.of(identity);
        }

        return Optional.empty();
    }

    // ========================================================
    // Remove existing authentication identity
    // ========================================================

    public static void clear(HttpSession session) {

        if (session != null) {

            session.removeAttribute(
                    SESSION_ATTRIBUTE
            );
        }
    }
}