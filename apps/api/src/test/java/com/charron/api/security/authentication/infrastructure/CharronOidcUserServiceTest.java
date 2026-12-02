package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationDeniedException;
import com.charron.api.security.authentication.application.ExternalIdentityResolutionService;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CharronOidcUserServiceTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final String ISSUER =
            "https://accounts.google.com";

    private static final String SUBJECT =
            "google-subject-123456";

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private ExternalIdentityResolutionService
            identityResolutionService;

    private OAuth2UserService<OidcUserRequest, OidcUser>
            delegate;

    private OidcUserRequest userRequest;

    private OidcUser providerUser;

    private CharronOidcUserService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {

        identityResolutionService =
                mock(ExternalIdentityResolutionService.class);

        delegate = mock(OAuth2UserService.class);

        userRequest = mock(OidcUserRequest.class);

        ClientRegistration registration =
                mock(ClientRegistration.class);

        when(registration.getRegistrationId())
                .thenReturn("google");

        when(userRequest.getClientRegistration())
                .thenReturn(registration);

        OidcIdToken idToken = new OidcIdToken(
                "test-id-token",
                CREATED_AT,
                CREATED_AT.plusSeconds(3600),
                Map.of(
                        "iss", ISSUER,
                        "sub", SUBJECT,
                        "email", "user@example.com",
                        "email_verified", true
                )
        );

        providerUser = new DefaultOidcUser(
                List.of(
                        new SimpleGrantedAuthority(
                                "OIDC_USER"
                        )
                ),
                idToken
        );

        service = new CharronOidcUserService(
                identityResolutionService,
                delegate
        );
    }

    @Test
    void returnsCharronPrincipalForResolvedUser() {

        when(delegate.loadUser(userRequest))
                .thenReturn(providerUser);

        when(identityResolutionService.resolve(
                ISSUER,
                SUBJECT
        )).thenReturn(createUser());

        OidcUser result =
                service.loadUser(userRequest);

        CharronOidcUser principal =
                assertInstanceOf(
                        CharronOidcUser.class,
                        result
                );

        assertEquals(
                USER_ID,
                principal.getUserId()
        );

        assertEquals(
                USER_ID.toString(),
                principal.getName()
        );
    }

    @Test
    void resolvesIdentityUsingIssuerAndSubject() {

        when(delegate.loadUser(userRequest))
                .thenReturn(providerUser);

        when(identityResolutionService.resolve(
                ISSUER,
                SUBJECT
        )).thenReturn(createUser());

        service.loadUser(userRequest);

        verify(identityResolutionService)
                .resolve(
                        ISSUER,
                        SUBJECT
                );

        verifyNoMoreInteractions(
                identityResolutionService
        );
    }

    @Test
    void processesProviderIdentityBeforeInternalResolution() {

        when(delegate.loadUser(userRequest))
                .thenReturn(providerUser);

        when(identityResolutionService.resolve(
                ISSUER,
                SUBJECT
        )).thenReturn(createUser());

        service.loadUser(userRequest);

        var order = inOrder(
                delegate,
                identityResolutionService
        );

        order.verify(delegate)
                .loadUser(userRequest);

        order.verify(identityResolutionService)
                .resolve(
                        ISSUER,
                        SUBJECT
                );
    }

    @ParameterizedTest
    @EnumSource(AuthenticationDeniedException.Reason.class)
    void convertsInternalDenialsIntoAuthenticationFailures(
            AuthenticationDeniedException.Reason reason
    ) {

        when(delegate.loadUser(userRequest))
                .thenReturn(providerUser);

        when(identityResolutionService.resolve(
                ISSUER,
                SUBJECT
        )).thenThrow(
                new AuthenticationDeniedException(reason)
        );

        OAuth2AuthenticationException exception =
                assertThrows(
                        OAuth2AuthenticationException.class,
                        () -> service.loadUser(userRequest)
                );

        assertEquals(
                "charron_authentication_denied",
                exception.getError().getErrorCode()
        );

        assertEquals(
                "CHARRON authentication denied",
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage()
                        .contains(reason.name())
        );
    }

    @Test
    void doesNotResolveIdentityWhenProviderProcessingFails() {

        OAuth2AuthenticationException providerFailure =
                new OAuth2AuthenticationException(
                        new OAuth2Error(
                                "invalid_provider_response"
                        )
                );

        when(delegate.loadUser(userRequest))
                .thenThrow(providerFailure);

        OAuth2AuthenticationException exception =
                assertThrows(
                        OAuth2AuthenticationException.class,
                        () -> service.loadUser(userRequest)
                );

        assertSame(
                providerFailure,
                exception
        );

        verifyNoInteractions(
                identityResolutionService
        );
    }

    @Test
    void rejectsMissingIdentityResolutionService() {

        assertThrows(
                NullPointerException.class,
                () -> new CharronOidcUserService(
                        null,
                        delegate
                )
        );
    }

    @Test
    void rejectsMissingProviderDelegate() {

        assertThrows(
                NullPointerException.class,
                () -> new CharronOidcUserService(
                        identityResolutionService,
                        null
                )
        );
    }

    private User createUser() {

        return new User(
                USER_ID,
                "user@example.com",
                "Test User",
                UserStatus.ACTIVE,
                CREATED_AT,
                CREATED_AT
        );
    }

}