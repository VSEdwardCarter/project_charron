package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationSessionService;
import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;

import jakarta.servlet.http.HttpSession;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
public class AuthenticationSessionTermination {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    AuthenticationSessionTermination.class
            );

    private final AuthenticationSessionService
            authenticationSessionService;

    public AuthenticationSessionTermination(
            AuthenticationSessionService authenticationSessionService
    ) {

        this.authenticationSessionService =
                Objects.requireNonNull(
                        authenticationSessionService
                );
    }

    public boolean terminate(
            HttpSession session,
            AuthenticationInvalidationReason reason
    ) {

        Objects.requireNonNull(reason);

        try {

            var identity =
                    AuthenticationSessionBinding.resolve(session);

            if (identity.isEmpty()) {
                return true;
            }

            boolean invalidated =
                    authenticationSessionService.invalidate(
                            identity.get(),
                            reason
                    );

            if (!invalidated) {

                LOGGER.error(
                        "category=SECURITY "
                                + "event=AUTHENTICATION_INVALIDATION_FAILED "
                                + "reason={}",
                        reason
                );
            }

            return invalidated;

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "category=SECURITY "
                            + "event=AUTHENTICATION_INVALIDATION_FAILED "
                            + "reason={} exceptionType={}",
                    reason,
                    exception.getClass().getSimpleName()
            );

            return false;
        }
    }
}