package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationSessionService;
import com.charron.api.security.authentication.application.ExternalIdentityRepository;
import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;
import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.authentication.domain.ExternalIdentity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CharronAuthenticationSuccessHandlerTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID IDENTITY_ID =
            UUID.randomUUID();

    private static final String ISSUER =
            "https://accounts.google.com";

    private static final String SUBJECT =
            "google-subject-123456";

    private static final Instant CREATED_AT =
            Instant.parse("2026-01-01T00:00:00Z");

    private ExternalIdentityRepository repository;

    private AuthenticationSessionService authenticationSessionService;

    private AuthenticationSessionIdentity authenticationSessionIdentity;

    private CharronAuthenticationSuccessHandler handler;

    private MockHttpServletRequest request;

    private MockHttpServletResponse response;

    private MockHttpSession session;

    private OAuth2AuthenticationToken authentication;

    @BeforeEach
    void setUp() {

        SecurityContextHolder.clearContext();

        repository =
                mock(ExternalIdentityRepository.class);

        authenticationSessionService =
                mock(AuthenticationSessionService.class);

        authenticationSessionIdentity =
                new AuthenticationSessionIdentity(
                        USER_ID,
                        UUID.randomUUID()
                );

        when(authenticationSessionService.register(USER_ID))
                .thenReturn(authenticationSessionIdentity);

        handler =
                new CharronAuthenticationSuccessHandler(
                        repository,
                        authenticationSessionService
                );

        request = new MockHttpServletRequest();

        response = new MockHttpServletResponse();

        session = new MockHttpSession();

        request.setSession(session);

        authentication = createAuthentication();

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }

    @AfterEach
    void tearDown() {

        SecurityContextHolder.clearContext();
    }

    @Test
    void acceptsSuccessfulAuthentication() throws Exception {

        registerIdentity(USER_ID);

        when(repository.recordSuccessfulAuthentication(
                eq(IDENTITY_ID),
                any(Instant.class)
        )).thenReturn(true);

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertEquals(200, response.getStatus());

        assertEquals(
                "CHARRON authentication successful.",
                response.getContentAsString()
        );

        assertFalse(session.isInvalid());

        assertSame(
                authentication,
                SecurityContextHolder.getContext()
                        .getAuthentication()
        );
    }

    @Test
    void recordsSuccessfulAuthenticationTimestamp()
            throws Exception {

        registerIdentity(USER_ID);

        when(repository.recordSuccessfulAuthentication(
                eq(IDENTITY_ID),
                any(Instant.class)
        )).thenReturn(true);

        Instant before = Instant.now();

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        Instant after = Instant.now();

        ArgumentCaptor<Instant> timestampCaptor =
                ArgumentCaptor.forClass(Instant.class);

        verify(repository)
                .recordSuccessfulAuthentication(
                        eq(IDENTITY_ID),
                        timestampCaptor.capture()
                );

        Instant recordedAt =
                timestampCaptor.getValue();

        assertFalse(recordedAt.isBefore(before));

        assertFalse(recordedAt.isAfter(after));
    }

    @Test
    void resolvesIdentityUsingIssuerAndSubject()
            throws Exception {

        registerIdentity(USER_ID);

        when(repository.recordSuccessfulAuthentication(
                eq(IDENTITY_ID),
                any(Instant.class)
        )).thenReturn(true);

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        verify(repository)
                .findByIssuerAndSubject(
                        ISSUER,
                        SUBJECT
                );
    }

    @Test
    void rejectsMissingExternalIdentity()
            throws Exception {

        when(repository.findByIssuerAndSubject(
                ISSUER,
                SUBJECT
        )).thenReturn(Optional.empty());

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertRejected();

        verify(repository, never())
                .recordSuccessfulAuthentication(
                        any(UUID.class),
                        any(Instant.class)
                );
    }

    @Test
    void rejectsExternalIdentityOwnershipMismatch()
            throws Exception {

        registerIdentity(UUID.randomUUID());

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertRejected();

        verify(repository, never())
                .recordSuccessfulAuthentication(
                        any(UUID.class),
                        any(Instant.class)
                );
    }

    @Test
    void rejectsFailedTimestampUpdate()
            throws Exception {

        registerIdentity(USER_ID);

        when(repository.recordSuccessfulAuthentication(
                eq(IDENTITY_ID),
                any(Instant.class)
        )).thenReturn(false);

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertRejected();
    }

    @Test
    void rejectsRepositoryLookupFailure()
            throws Exception {

        when(repository.findByIssuerAndSubject(
                ISSUER,
                SUBJECT
        )).thenThrow(
                new IllegalStateException(
                        "Repository unavailable"
                )
        );

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertRejected();
    }

    @Test
    void rejectsTimestampPersistenceFailure()
            throws Exception {

        registerIdentity(USER_ID);

        when(repository.recordSuccessfulAuthentication(
                eq(IDENTITY_ID),
                any(Instant.class)
        )).thenThrow(
                new IllegalStateException(
                        "Persistence unavailable"
                )
        );

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertRejected();
    }

    @Test
    void rejectsUnsupportedAuthenticationType()
            throws Exception {

        Authentication unsupported =
                new UsernamePasswordAuthenticationToken(
                        "unsupported-user",
                        "test-credential"
                );

        handler.onAuthenticationSuccess(
                request,
                response,
                unsupported
        );

        assertRejected();

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsNonCharronOidcPrincipal()
            throws Exception {

        DefaultOidcUser providerUser =
                createProviderUser();

        OAuth2AuthenticationToken unsupported =
                new OAuth2AuthenticationToken(
                        providerUser,
                        providerUser.getAuthorities(),
                        "google"
                );

        handler.onAuthenticationSuccess(
                request,
                response,
                unsupported
        );

        assertRejected();

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsUnauthenticatedOAuthToken()
            throws Exception {

        authentication.setAuthenticated(false);

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertRejected();

        verifyNoInteractions(repository);
    }

    @Test
    void respectsApplicationContextPathOnFailure()
            throws Exception {

        request.setContextPath("/charron");

        when(repository.findByIssuerAndSubject(
                ISSUER,
                SUBJECT
        )).thenReturn(Optional.empty());

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertEquals(
                "/charron/login?error",
                response.getRedirectedUrl()
        );
    }

    @Test
    void rejectsMissingRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new CharronAuthenticationSuccessHandler(
                        null,
                        authenticationSessionService
                )
        );
    }

    private void assertRejected() {

        assertEquals(
                302,
                response.getStatus()
        );

        assertEquals(
                "/login?error",
                response.getRedirectedUrl()
        );

        assertTrue(session.isInvalid());

        assertNull(
                SecurityContextHolder.getContext()
                        .getAuthentication()
        );
    }

    private void registerIdentity(UUID userId) {

        ExternalIdentity identity =
                new ExternalIdentity(
                        IDENTITY_ID,
                        userId,
                        ISSUER,
                        SUBJECT,
                        CREATED_AT,
                        null
                );

        when(repository.findByIssuerAndSubject(
                ISSUER,
                SUBJECT
        )).thenReturn(Optional.of(identity));
    }

    private OAuth2AuthenticationToken
    createAuthentication() {

        CharronOidcUser principal =
                new CharronOidcUser(
                        USER_ID,
                        createProviderUser()
                );

        return new OAuth2AuthenticationToken(
                principal,
                principal.getAuthorities(),
                "google"
        );
    }

    private DefaultOidcUser createProviderUser() {

        OidcIdToken token =
                new OidcIdToken(
                        "test-id-token",
                        CREATED_AT,
                        CREATED_AT.plusSeconds(3600),
                        Map.of(
                                "iss", ISSUER,
                                "sub", SUBJECT
                        )
                );

        return new DefaultOidcUser(
                List.of(
                        new SimpleGrantedAuthority(
                                "OIDC_USER"
                        )
                ),
                token
        );
    }

    @Test
    void acceptsSuccessfulNativeAuthentication()
            throws Exception {

        Authentication nativeAuthentication =
                createNativeAuthentication();

        SecurityContextHolder.getContext()
                .setAuthentication(nativeAuthentication);

        handler.onAuthenticationSuccess(
                request,
                response,
                nativeAuthentication
        );

        assertEquals(
                200,
                response.getStatus()
        );

        assertEquals(
                "CHARRON authentication successful.",
                response.getContentAsString()
        );

        assertFalse(session.isInvalid());

        assertSame(
                nativeAuthentication,
                SecurityContextHolder.getContext()
                        .getAuthentication()
        );
    }

    @Test
    void nativeAuthenticationDoesNotModifyExternalIdentityRecords()
            throws Exception {

        Authentication nativeAuthentication =
                createNativeAuthentication();

        handler.onAuthenticationSuccess(
                request,
                response,
                nativeAuthentication
        );

        assertEquals(
                200,
                response.getStatus()
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsUnauthenticatedNativeToken()
            throws Exception {

        Authentication nativeAuthentication =
                createNativeAuthentication();

        nativeAuthentication.setAuthenticated(false);

        SecurityContextHolder.getContext()
                .setAuthentication(nativeAuthentication);

        handler.onAuthenticationSuccess(
                request,
                response,
                nativeAuthentication
        );

        assertRejected();

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsAuthenticatedNativeTokenWithInvalidPrincipal()
            throws Exception {

        Authentication invalidAuthentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        "invalid-principal",
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_AUTHENTICATED_USER"
                                )
                        )
                );

        SecurityContextHolder.getContext()
                .setAuthentication(invalidAuthentication);

        handler.onAuthenticationSuccess(
                request,
                response,
                invalidAuthentication
        );

        assertRejected();

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingAuthentication()
            throws Exception {

        handler.onAuthenticationSuccess(
                request,
                response,
                null
        );

        assertRejected();

        verifyNoInteractions(repository);
    }

    // ========================================================
    // Persistent authentication session integration
    // ========================================================

    @Test
    void bindsPersistentSessionAfterNativeAuthentication()
            throws Exception {

        handler.onAuthenticationSuccess(
                request,
                response,
                createNativeAuthentication()
        );

        assertEquals(200, response.getStatus());

        assertEquals(
                authenticationSessionIdentity,
                AuthenticationSessionBinding.resolve(session)
                        .orElseThrow()
        );

        verify(authenticationSessionService)
                .register(USER_ID);
    }

    @Test
    void bindsPersistentSessionAfterOAuthAuthentication()
            throws Exception {

        registerIdentity(USER_ID);

        when(repository.recordSuccessfulAuthentication(
                eq(IDENTITY_ID),
                any(Instant.class)
        )).thenReturn(true);

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertEquals(200, response.getStatus());

        assertEquals(
                authenticationSessionIdentity,
                AuthenticationSessionBinding.resolve(session)
                        .orElseThrow()
        );

        var order = inOrder(
                repository,
                authenticationSessionService
        );

        order.verify(repository)
                .recordSuccessfulAuthentication(
                        eq(IDENTITY_ID),
                        any(Instant.class)
                );

        order.verify(authenticationSessionService)
                .register(USER_ID);
    }

    @Test
    void replacesPreviousAuthenticationBinding()
            throws Exception {

        var previousIdentity =
                new AuthenticationSessionIdentity(
                        USER_ID,
                        UUID.randomUUID()
                );

        AuthenticationSessionBinding.bind(
                session,
                previousIdentity
        );

        when(authenticationSessionService.invalidate(
                previousIdentity,
                AuthenticationInvalidationReason
                        .AUTHENTICATION_REPLACED
        )).thenReturn(true);

        handler.onAuthenticationSuccess(
                request,
                response,
                createNativeAuthentication()
        );

        assertEquals(200, response.getStatus());

        assertEquals(
                authenticationSessionIdentity,
                AuthenticationSessionBinding.resolve(session)
                        .orElseThrow()
        );

        var order = inOrder(authenticationSessionService);

        order.verify(authenticationSessionService)
                .invalidate(
                        previousIdentity,
                        AuthenticationInvalidationReason
                                .AUTHENTICATION_REPLACED
                );

        order.verify(authenticationSessionService)
                .register(USER_ID);
    }

    @Test
    void rejectsFailedPreviousAuthenticationInvalidation()
            throws Exception {

        var previousIdentity =
                new AuthenticationSessionIdentity(
                        USER_ID,
                        UUID.randomUUID()
                );

        AuthenticationSessionBinding.bind(
                session,
                previousIdentity
        );

        when(authenticationSessionService.invalidate(
                previousIdentity,
                AuthenticationInvalidationReason
                        .AUTHENTICATION_REPLACED
        )).thenReturn(false);

        handler.onAuthenticationSuccess(
                request,
                response,
                createNativeAuthentication()
        );

        assertRejected();

        verify(authenticationSessionService, never())
                .register(any(UUID.class));
    }

    @Test
    void rejectsNativeAuthenticationRegistrationFailure()
            throws Exception {

        when(authenticationSessionService.register(USER_ID))
                .thenThrow(
                        new IllegalStateException(
                                "Authentication persistence unavailable"
                        )
                );

        handler.onAuthenticationSuccess(
                request,
                response,
                createNativeAuthentication()
        );

        assertRejected();
    }

    @Test
    void rejectsOAuthAuthenticationRegistrationFailure()
            throws Exception {

        registerIdentity(USER_ID);

        when(repository.recordSuccessfulAuthentication(
                eq(IDENTITY_ID),
                any(Instant.class)
        )).thenReturn(true);

        when(authenticationSessionService.register(USER_ID))
                .thenThrow(
                        new IllegalStateException(
                                "Authentication persistence unavailable"
                        )
                );

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertRejected();
    }

    @Test
    void doesNotRegisterSessionForRejectedExternalIdentity()
            throws Exception {

        when(repository.findByIssuerAndSubject(
                ISSUER,
                SUBJECT
        )).thenReturn(Optional.empty());

        handler.onAuthenticationSuccess(
                request,
                response,
                authentication
        );

        assertRejected();

        verifyNoInteractions(authenticationSessionService);
    }

    @Test
    void invalidatesRegistrationWhenHttpSessionBindingFails()
            throws Exception {

        MockHttpSession failingSession =
                spy(new MockHttpSession());

        doThrow(new IllegalStateException("Session binding failed"))
                .when(failingSession)
                .setAttribute(
                        anyString(),
                        eq(authenticationSessionIdentity)
                );

        request.setSession(failingSession);

        when(authenticationSessionService.invalidate(
                authenticationSessionIdentity,
                AuthenticationInvalidationReason.ADMINISTRATIVE
        )).thenReturn(true);

        handler.onAuthenticationSuccess(
                request,
                response,
                createNativeAuthentication()
        );

        assertEquals(302, response.getStatus());

        assertEquals(
                "/login?error",
                response.getRedirectedUrl()
        );

        assertTrue(failingSession.isInvalid());

        assertNull(
                SecurityContextHolder.getContext()
                        .getAuthentication()
        );

        verify(authenticationSessionService)
                .invalidate(
                        authenticationSessionIdentity,
                        AuthenticationInvalidationReason.ADMINISTRATIVE
                );
    }

    @Test
    void rejectsMissingAuthenticationSessionService() {

        assertThrows(
                NullPointerException.class,
                () -> new CharronAuthenticationSuccessHandler(
                        repository,
                        null
                )
        );
    }

    private Authentication createNativeAuthentication() {

        CharronNativePrincipal principal =
                new CharronNativePrincipal(USER_ID);

        return UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_AUTHENTICATED_USER"
                        )
                )
        );
    }
}