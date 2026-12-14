package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationSessionService;
import com.charron.api.security.authentication.application.ExternalIdentityRepository;
import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;
import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.authentication.domain.ExternalIdentity;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Component
public class CharronAuthenticationSuccessHandler
        implements AuthenticationSuccessHandler {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    CharronAuthenticationSuccessHandler.class
            );

    @Value("${charron.auth.oauth-success-url:}")
    private String oauthSuccessUrl = "";

    private final ExternalIdentityRepository
            externalIdentityRepository;

    private final AuthenticationSessionService
            authenticationSessionService;

    private final SecurityContextLogoutHandler
            logoutHandler = new SecurityContextLogoutHandler();

    public CharronAuthenticationSuccessHandler(
            ExternalIdentityRepository externalIdentityRepository,
            AuthenticationSessionService authenticationSessionService
    ) {

        this.authenticationSessionService =
                Objects.requireNonNull(
                        authenticationSessionService,
                        "Authentication session service is required"
                );

        this.externalIdentityRepository =
                Objects.requireNonNull(
                        externalIdentityRepository,
                        "External identity repository is required"
                );
    }

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication
    ) throws IOException, ServletException {

        if (authentication == null
                || !authentication.isAuthenticated()) {

            rejectAuthentication(
                    request,
                    response,
                    authentication,
                    "unknown",
                    "INVALID_AUTHENTICATION_PRINCIPAL"
            );

            return;
        }

        if (authentication instanceof
                OAuth2AuthenticationToken oauthAuthentication
                && authentication.getPrincipal()
                instanceof CharronOidcUser principal) {

            handleExternalAuthentication(
                    request,
                    response,
                    oauthAuthentication,
                    principal
            );

            return;
        }

        if (authentication instanceof
                UsernamePasswordAuthenticationToken
                && authentication.getPrincipal()
                instanceof CharronNativePrincipal principal) {

            handleNativeAuthentication(
                    request,
                    response,
                    authentication,
                    principal
            );

            return;
        }

        rejectAuthentication(
                request,
                response,
                authentication,
                "unknown",
                "INVALID_AUTHENTICATION_PRINCIPAL"
        );
    }

    private void handleExternalAuthentication(
            HttpServletRequest request,
            HttpServletResponse response,
            OAuth2AuthenticationToken authentication,
            CharronOidcUser principal
    ) throws IOException {

        String provider =
                authentication
                        .getAuthorizedClientRegistrationId();

        String issuer =
                principal.getIdToken()
                        .getIssuer()
                        .toString();

        String subject =
                principal.getIdToken()
                        .getSubject();

        Instant authenticatedAt = Instant.now();

        ExternalIdentity identity;

        boolean recorded;

        try {

            identity = externalIdentityRepository
                    .findByIssuerAndSubject(
                            issuer,
                            subject
                    )
                    .orElse(null);

            recorded = identity != null
                    && identity.userId().equals(
                    principal.getUserId()
            )
                    && externalIdentityRepository
                    .recordSuccessfulAuthentication(
                            identity.id(),
                            authenticatedAt
                    );

        } catch (RuntimeException exception) {

            rejectAuthentication(
                    request,
                    response,
                    authentication,
                    provider,
                    "AUTHENTICATION_PERSISTENCE_FAILURE"
            );

            return;
        }

        if (!recorded) {

            rejectAuthentication(
                    request,
                    response,
                    authentication,
                    provider,
                    "AUTHENTICATION_RECORD_REJECTED"
            );

            return;
        }

        if (!establishAuthenticationSession(
                request,
                response,
                authentication,
                principal.getUserId(),
                provider
        )) {
            return;
        }

        LOGGER.info(
                "category=SECURITY event=LOGIN_SUCCESS "
                        + "provider={} userId={} "
                        + "externalIdentityId={} authenticatedAt={}",
                provider,
                principal.getUserId(),
                identity.id(),
                authenticatedAt
        );

        if (!oauthSuccessUrl.isBlank()) {
            response.sendRedirect(oauthSuccessUrl);
        } else {
            writeSuccessResponse(response);
        }
    }

    private void handleNativeAuthentication(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication,
            CharronNativePrincipal principal
    ) throws IOException {

        if (!establishAuthenticationSession(
                request,
                response,
                authentication,
                principal.getUserId(),
                "native"
        )) {
            return;
        }

        LOGGER.info(
                "category=SECURITY event=LOGIN_SUCCESS "
                        + "provider=native userId={} authenticatedAt={}",
                principal.getUserId(),
                Instant.now()
        );

        writeSuccessResponse(response);
    }

    // ========================================================
    // Establish persistent authentication session
    // ========================================================

    private boolean establishAuthenticationSession(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication,
            UUID userId,
            String provider
    ) throws IOException {

        AuthenticationSessionIdentity registeredIdentity = null;

        try {

            HttpSession session = request.getSession(true);

            var previousIdentity =
                    AuthenticationSessionBinding.resolve(session);

            if (previousIdentity.isPresent()) {

                boolean invalidated =
                        authenticationSessionService.invalidate(
                                previousIdentity.get(),
                                AuthenticationInvalidationReason
                                        .AUTHENTICATION_REPLACED
                        );

                if (!invalidated) {
                    throw new IllegalStateException(
                            "Previous authentication invalidation failed"
                    );
                }

                AuthenticationSessionBinding.clear(session);
            }

            registeredIdentity =
                    authenticationSessionService.register(userId);

            AuthenticationSessionBinding.bind(
                    session,
                    registeredIdentity
            );

            return true;

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "category=SECURITY "
                            + "event=AUTHENTICATION_SESSION_ESTABLISHMENT_EXCEPTION "
                            + "provider={} exceptionType={} sqlState={}",
                    provider,
                    exception.getClass().getSimpleName(),
                    resolveSqlState(exception)
            );

            if (registeredIdentity != null) {

                invalidateFailedAuthentication(
                        registeredIdentity
                );
            }

            rejectAuthentication(
                    request,
                    response,
                    authentication,
                    provider,
                    "AUTHENTICATION_SESSION_ESTABLISHMENT_FAILURE"
            );

            return false;
        }
    }

    private static String resolveSqlState(
            Throwable exception
    ) {

        Throwable cause = exception;

        while (cause != null) {

            if (cause instanceof SQLException sqlException) {

                return sqlException.getSQLState();
            }

            cause = cause.getCause();
        }

        return "NOT_APPLICABLE";
    }

    private void invalidateFailedAuthentication(
            AuthenticationSessionIdentity identity
    ) {

        try {

            boolean invalidated =
                    authenticationSessionService.invalidate(
                            identity,
                            AuthenticationInvalidationReason.ADMINISTRATIVE
                    );

            if (!invalidated) {

                LOGGER.error(
                        "category=SECURITY "
                                + "event=AUTHENTICATION_CLEANUP_FAILURE"
                );
            }

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "category=SECURITY "
                            + "event=AUTHENTICATION_CLEANUP_FAILURE "
                            + "exceptionType={}",
                    exception.getClass().getSimpleName()
            );
        }
    }

    private void writeSuccessResponse(
            HttpServletResponse response
    ) throws IOException {

        response.setStatus(
                HttpServletResponse.SC_OK
        );

        response.setContentType(
                "text/plain;charset=UTF-8"
        );

        response.getWriter().write(
                "CHARRON authentication successful."
        );
    }

    private void rejectAuthentication(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication,
            String provider,
            String reason
    ) throws IOException {

        try {

            AuthenticationSessionBinding.resolve(
                    request.getSession(false)
            ).ifPresent(this::invalidateFailedAuthentication);

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "category=SECURITY "
                            + "event=AUTHENTICATION_CLEANUP_FAILURE "
                            + "exceptionType={}",
                    exception.getClass().getSimpleName()
            );
        }

        logoutHandler.logout(
                request,
                response,
                authentication
        );

        LOGGER.warn(
                "category=SECURITY event=LOGIN_FAILURE "
                        + "provider={} reason={}",
                provider,
                reason
        );

        response.sendRedirect(
                request.getContextPath()
                        + "/login?error"
        );
    }

}
