package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationDeniedException;
import com.charron.api.security.authentication.application.NativeAuthenticationService;
import com.charron.api.security.identity.domain.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

@Component
public class CharronNativeAuthenticationProvider
        implements AuthenticationProvider {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    CharronNativeAuthenticationProvider.class
            );

    private final NativeAuthenticationService
            nativeAuthenticationService;

    public CharronNativeAuthenticationProvider(
            NativeAuthenticationService nativeAuthenticationService
    ) {

        this.nativeAuthenticationService =
                Objects.requireNonNull(
                        nativeAuthenticationService,
                        "Native authentication service is required"
                );
    }

    @Override
    public Authentication authenticate(
            Authentication authentication
    ) throws AuthenticationException {

        if (!(authentication instanceof
                UsernamePasswordAuthenticationToken token)) {

            return null;
        }

        if (token.isAuthenticated()
                || !(token.getPrincipal() instanceof String identifier)
                || !(token.getCredentials() instanceof String password)) {

            LOGGER.warn(
                    "category=SECURITY event=LOGIN_DENIED "
                            + "provider=native reason=INVALID_CREDENTIALS"
            );

            throw new BadCredentialsException(
                    "CHARRON authentication denied"
            );
        }

        try {

            User user =
                    nativeAuthenticationService.authenticate(
                            identifier,
                            password
                    );

            CharronNativePrincipal principal =
                    new CharronNativePrincipal(
                            user.id()
                    );

            return UsernamePasswordAuthenticationToken.authenticated(
                    principal,
                    null,
                    List.of(
                            new SimpleGrantedAuthority(
                                    "ROLE_AUTHENTICATED_USER"
                            )
                    )
            );

        } catch (AuthenticationDeniedException exception) {

            LOGGER.warn(
                    "category=SECURITY event=LOGIN_DENIED "
                            + "provider=native reason={}",
                    exception.getReason().name()
            );

            throw new BadCredentialsException(
                    "CHARRON authentication denied"
            );

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "category=SECURITY event=LOGIN_FAILURE "
                            + "provider=native "
                            + "reason=AUTHENTICATION_SERVICE_FAILURE"
            );

            throw new InternalAuthenticationServiceException(
                    "CHARRON authentication unavailable"
            );
        }
    }

    @Override
    public boolean supports(
            Class<?> authentication
    ) {

        return UsernamePasswordAuthenticationToken.class
                .isAssignableFrom(authentication);
    }

}