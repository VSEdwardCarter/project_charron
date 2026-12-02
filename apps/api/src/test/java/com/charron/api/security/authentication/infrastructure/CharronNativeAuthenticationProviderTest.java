package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationDeniedException;
import com.charron.api.security.authentication.application.NativeAuthenticationService;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CharronNativeAuthenticationProviderTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final String EMAIL =
            "developer@example.com";

    private static final String PASSWORD =
            "Test passphrase 123!";

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private NativeAuthenticationService
            nativeAuthenticationService;

    private CharronNativeAuthenticationProvider provider;

    @BeforeEach
    void setUp() {

        nativeAuthenticationService =
                mock(NativeAuthenticationService.class);

        provider =
                new CharronNativeAuthenticationProvider(
                        nativeAuthenticationService
                );
    }

    @Test
    void supportsUsernamePasswordAuthenticationToken() {

        assertTrue(
                provider.supports(
                        UsernamePasswordAuthenticationToken.class
                )
        );
    }

    @Test
    void doesNotSupportOAuthAuthenticationToken() {

        assertFalse(
                provider.supports(
                        OAuth2AuthenticationToken.class
                )
        );
    }

    @Test
    void doesNotSupportUnrelatedAuthenticationToken() {

        assertFalse(
                provider.supports(
                        TestingAuthenticationToken.class
                )
        );
    }

    @Test
    void returnsNullForUnsupportedAuthenticationType() {

        Authentication authentication =
                new TestingAuthenticationToken(
                        EMAIL,
                        PASSWORD
                );

        assertNull(
                provider.authenticate(authentication)
        );

        verifyNoInteractions(
                nativeAuthenticationService
        );
    }

    @Test
    void returnsAuthenticatedTokenForValidCredentials() {

        registerSuccessfulAuthentication();

        Authentication result =
                provider.authenticate(
                        createAuthenticationRequest()
                );

        assertInstanceOf(
                UsernamePasswordAuthenticationToken.class,
                result
        );

        assertTrue(result.isAuthenticated());
    }

    @Test
    void delegatesPasswordVerificationToApplicationService() {

        registerSuccessfulAuthentication();

        provider.authenticate(
                createAuthenticationRequest()
        );

        verify(nativeAuthenticationService)
                .authenticate(
                        EMAIL,
                        PASSWORD
                );

        verifyNoMoreInteractions(
                nativeAuthenticationService
        );
    }

    @Test
    void returnsCharronNativePrincipal() {

        registerSuccessfulAuthentication();

        Authentication result =
                provider.authenticate(
                        createAuthenticationRequest()
                );

        CharronNativePrincipal principal =
                assertInstanceOf(
                        CharronNativePrincipal.class,
                        result.getPrincipal()
                );

        assertEquals(
                USER_ID,
                principal.getUserId()
        );
    }

    @Test
    void exposesProviderIndependentPrincipal() {

        registerSuccessfulAuthentication();

        Authentication result =
                provider.authenticate(
                        createAuthenticationRequest()
                );

        CharronPrincipal principal =
                assertInstanceOf(
                        CharronPrincipal.class,
                        result.getPrincipal()
                );

        assertEquals(
                USER_ID,
                principal.getUserId()
        );
    }

    @Test
    void usesInternalUserIdAsAuthenticationName() {

        registerSuccessfulAuthentication();

        Authentication result =
                provider.authenticate(
                        createAuthenticationRequest()
                );

        assertEquals(
                USER_ID.toString(),
                result.getName()
        );
    }

    @Test
    void doesNotRetainSubmittedPassword() {

        registerSuccessfulAuthentication();

        Authentication result =
                provider.authenticate(
                        createAuthenticationRequest()
                );

        assertNull(result.getCredentials());
    }

    @Test
    void doesNotRetainEmailAsPrincipal() {

        registerSuccessfulAuthentication();

        Authentication result =
                provider.authenticate(
                        createAuthenticationRequest()
                );

        assertNotEquals(
                EMAIL,
                result.getPrincipal()
        );

        assertNotEquals(
                EMAIL,
                result.getName()
        );
    }

    @Test
    void assignsOnlyFoundationalAuthenticationAuthority() {

        registerSuccessfulAuthentication();

        Authentication result =
                provider.authenticate(
                        createAuthenticationRequest()
                );

        List<String> authorities =
                result.getAuthorities()
                        .stream()
                        .map(GrantedAuthority::getAuthority)
                        .toList();

        assertEquals(
                List.of("ROLE_AUTHENTICATED_USER"),
                authorities
        );
    }

    @Test
    void doesNotAssignOrganizationalAuthorities() {

        registerSuccessfulAuthentication();

        Authentication result =
                provider.authenticate(
                        createAuthenticationRequest()
                );

        List<String> authorities =
                result.getAuthorities()
                        .stream()
                        .map(GrantedAuthority::getAuthority)
                        .toList();

        assertFalse(authorities.contains("ROLE_OWNER"));
        assertFalse(authorities.contains("ROLE_ADMIN"));
        assertFalse(authorities.contains("ROLE_OPERATOR"));
        assertFalse(authorities.contains("ROLE_VIEWER"));
    }

    @ParameterizedTest
    @EnumSource(AuthenticationDeniedException.Reason.class)
    void convertsAuthenticationDenialsToGenericFailure(
            AuthenticationDeniedException.Reason reason
    ) {

        when(nativeAuthenticationService.authenticate(
                EMAIL,
                PASSWORD
        )).thenThrow(
                new AuthenticationDeniedException(reason)
        );

        BadCredentialsException exception =
                assertThrows(
                        BadCredentialsException.class,
                        () -> provider.authenticate(
                                createAuthenticationRequest()
                        )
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
    void convertsUnexpectedServiceFailureToInternalAuthenticationFailure() {

        when(nativeAuthenticationService.authenticate(
                EMAIL,
                PASSWORD
        )).thenThrow(
                new IllegalStateException(
                        "Internal repository failure"
                )
        );

        InternalAuthenticationServiceException exception =
                assertThrows(
                        InternalAuthenticationServiceException.class,
                        () -> provider.authenticate(
                                createAuthenticationRequest()
                        )
                );

        assertEquals(
                "CHARRON authentication unavailable",
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage()
                        .contains("Internal repository failure")
        );
    }

    @Test
    void rejectsAlreadyAuthenticatedInputToken() {

        Authentication authentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        EMAIL,
                        PASSWORD,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_ADMIN"
                                )
                        )
                );

        assertThrows(
                BadCredentialsException.class,
                () -> provider.authenticate(authentication)
        );

        verifyNoInteractions(
                nativeAuthenticationService
        );
    }

    @Test
    void rejectsMissingPrincipal() {

        Authentication authentication =
                UsernamePasswordAuthenticationToken.unauthenticated(
                        null,
                        PASSWORD
                );

        assertThrows(
                BadCredentialsException.class,
                () -> provider.authenticate(authentication)
        );

        verifyNoInteractions(
                nativeAuthenticationService
        );
    }

    @Test
    void rejectsNonStringPrincipal() {

        Authentication authentication =
                UsernamePasswordAuthenticationToken.unauthenticated(
                        USER_ID,
                        PASSWORD
                );

        assertThrows(
                BadCredentialsException.class,
                () -> provider.authenticate(authentication)
        );

        verifyNoInteractions(
                nativeAuthenticationService
        );
    }

    @Test
    void rejectsMissingCredentials() {

        Authentication authentication =
                UsernamePasswordAuthenticationToken.unauthenticated(
                        EMAIL,
                        null
                );

        assertThrows(
                BadCredentialsException.class,
                () -> provider.authenticate(authentication)
        );

        verifyNoInteractions(
                nativeAuthenticationService
        );
    }

    @Test
    void rejectsNonStringCredentials() {

        Authentication authentication =
                UsernamePasswordAuthenticationToken.unauthenticated(
                        EMAIL,
                        PASSWORD.toCharArray()
                );

        assertThrows(
                BadCredentialsException.class,
                () -> provider.authenticate(authentication)
        );

        verifyNoInteractions(
                nativeAuthenticationService
        );
    }

    @Test
    void preservesPasswordExactlyWhenDelegating() {

        String password =
                "  CaseSensitive Password  ";

        when(nativeAuthenticationService.authenticate(
                EMAIL,
                password
        )).thenReturn(createUser());

        provider.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        EMAIL,
                        password
                )
        );

        verify(nativeAuthenticationService)
                .authenticate(
                        EMAIL,
                        password
                );
    }

    @Test
    void rejectsMissingNativeAuthenticationService() {

        assertThrows(
                NullPointerException.class,
                () -> new CharronNativeAuthenticationProvider(
                        null
                )
        );
    }

    private void registerSuccessfulAuthentication() {

        when(nativeAuthenticationService.authenticate(
                EMAIL,
                PASSWORD
        )).thenReturn(createUser());
    }

    private UsernamePasswordAuthenticationToken
    createAuthenticationRequest() {

        return UsernamePasswordAuthenticationToken.unauthenticated(
                EMAIL,
                PASSWORD
        );
    }

    private User createUser() {

        return new User(
                USER_ID,
                EMAIL,
                "Native Authentication Test User",
                UserStatus.ACTIVE,
                CREATED_AT,
                CREATED_AT
        );
    }

}