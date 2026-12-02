package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationDeniedException;
import com.charron.api.security.authentication.application.ExternalIdentityResolutionService;
import com.charron.api.security.identity.domain.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public class CharronOidcUserService
        implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    CharronOidcUserService.class
            );

    private final ExternalIdentityResolutionService
            identityResolutionService;

    private final OAuth2UserService<OidcUserRequest, OidcUser>
            delegate;

    @Autowired
    public CharronOidcUserService(
            ExternalIdentityResolutionService
                    identityResolutionService
    ) {

        this(
                identityResolutionService,
                new OidcUserService()
        );
    }

    CharronOidcUserService(
            ExternalIdentityResolutionService
                    identityResolutionService,
            OAuth2UserService<OidcUserRequest, OidcUser>
                    delegate
    ) {

        this.identityResolutionService =
                Objects.requireNonNull(
                        identityResolutionService,
                        "Identity resolution service is required"
                );

        this.delegate = Objects.requireNonNull(
                delegate,
                "OIDC user service is required"
        );
    }

    @Override
    public OidcUser loadUser(
            OidcUserRequest userRequest
    ) throws OAuth2AuthenticationException {

        OidcUser providerUser =
                delegate.loadUser(userRequest);

        String issuer =
                providerUser.getIdToken()
                        .getIssuer()
                        .toString();

        String subject =
                providerUser.getIdToken()
                        .getSubject();

        String provider =
                userRequest.getClientRegistration()
                        .getRegistrationId();

        try {

            User user = identityResolutionService.resolve(
                    issuer,
                    subject
            );

            return new CharronOidcUser(
                    user.id(),
                    providerUser
            );

        } catch (AuthenticationDeniedException exception) {

            LOGGER.warn(
                    "category=SECURITY event=LOGIN_DENIED "
                            + "provider={} reason={}",
                    provider,
                    exception.getReason().name()
            );

            throw new OAuth2AuthenticationException(
                    new OAuth2Error(
                            "charron_authentication_denied"
                    ),
                    "CHARRON authentication denied"
            );
        }
    }

}