package com.charron.api.security.authentication.application;

import com.charron.api.security.authentication.domain.ExternalIdentity;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExternalIdentityResolutionServiceTest {

    private static final String GOOGLE_ISSUER =
            "https://accounts.google.com";

    private static final String MICROSOFT_ISSUER =
            "https://login.microsoftonline.com/example-tenant/v2.0";

    private static final String SUBJECT =
            "external-subject-123456789";

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID EXTERNAL_IDENTITY_ID =
            UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private ExternalIdentityRepository externalIdentityRepository;

    private UserRepository userRepository;

    private ExternalIdentityResolutionService service;

    @BeforeEach
    void setUp() {

        externalIdentityRepository =
                mock(ExternalIdentityRepository.class);

        userRepository =
                mock(UserRepository.class);

        service = new ExternalIdentityResolutionService(
                externalIdentityRepository,
                userRepository
        );
    }

    @Test
    void resolvesActiveUserFromGoogleIdentity() {

        User user = createUser(UserStatus.ACTIVE);

        registerIdentity(GOOGLE_ISSUER);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));

        User resolved = service.resolve(
                GOOGLE_ISSUER,
                SUBJECT
        );

        assertEquals(user, resolved);

        verify(externalIdentityRepository)
                .findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        SUBJECT
                );

        verify(userRepository)
                .findById(USER_ID);
    }

    @Test
    void resolvesActiveUserFromMicrosoftIdentity() {

        User user = createUser(UserStatus.ACTIVE);

        registerIdentity(MICROSOFT_ISSUER);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));

        User resolved = service.resolve(
                MICROSOFT_ISSUER,
                SUBJECT
        );

        assertEquals(user, resolved);
    }

    @Test
    void deniesUnknownExternalIdentity() {

        when(externalIdentityRepository
                .findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        SUBJECT
                ))
                .thenReturn(Optional.empty());

        AuthenticationDeniedException exception =
                assertThrows(
                        AuthenticationDeniedException.class,
                        () -> service.resolve(
                                GOOGLE_ISSUER,
                                SUBJECT
                        )
                );

        assertEquals(
                AuthenticationDeniedException.Reason
                        .EXTERNAL_IDENTITY_NOT_LINKED,
                exception.getReason()
        );

        verifyNoInteractions(userRepository);
    }

    @Test
    void deniesIdentityWhenInternalUserDoesNotExist() {

        registerIdentity(GOOGLE_ISSUER);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.empty());

        AuthenticationDeniedException exception =
                assertThrows(
                        AuthenticationDeniedException.class,
                        () -> service.resolve(
                                GOOGLE_ISSUER,
                                SUBJECT
                        )
                );

        assertEquals(
                AuthenticationDeniedException.Reason
                        .USER_NOT_FOUND,
                exception.getReason()
        );
    }

    @Test
    void deniesSuspendedUser() {

        registerIdentity(GOOGLE_ISSUER);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(
                        createUser(UserStatus.SUSPENDED)
                ));

        AuthenticationDeniedException exception =
                assertThrows(
                        AuthenticationDeniedException.class,
                        () -> service.resolve(
                                GOOGLE_ISSUER,
                                SUBJECT
                        )
                );

        assertEquals(
                AuthenticationDeniedException.Reason
                        .ACCOUNT_SUSPENDED,
                exception.getReason()
        );
    }

    @Test
    void deniesDeactivatedUser() {

        registerIdentity(GOOGLE_ISSUER);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(
                        createUser(UserStatus.DEACTIVATED)
                ));

        AuthenticationDeniedException exception =
                assertThrows(
                        AuthenticationDeniedException.class,
                        () -> service.resolve(
                                GOOGLE_ISSUER,
                                SUBJECT
                        )
                );

        assertEquals(
                AuthenticationDeniedException.Reason
                        .ACCOUNT_DEACTIVATED,
                exception.getReason()
        );
    }

    @Test
    void doesNotFallBackToEmailLookup() {

        when(externalIdentityRepository
                .findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        SUBJECT
                ))
                .thenReturn(Optional.empty());

        assertThrows(
                AuthenticationDeniedException.class,
                () -> service.resolve(
                        GOOGLE_ISSUER,
                        SUBJECT
                )
        );

        verify(userRepository, never())
                .findByEmail(anyString());

        verify(userRepository, never())
                .insert(any(User.class));
    }

    @Test
    void doesNotAutomaticallyCreateExternalIdentity() {

        when(externalIdentityRepository
                .findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        SUBJECT
                ))
                .thenReturn(Optional.empty());

        assertThrows(
                AuthenticationDeniedException.class,
                () -> service.resolve(
                        GOOGLE_ISSUER,
                        SUBJECT
                )
        );

        verify(externalIdentityRepository, never())
                .insert(any(ExternalIdentity.class));
    }

    @Test
    void resolutionDoesNotRecordAuthenticationPrematurely() {

        registerIdentity(GOOGLE_ISSUER);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(
                        createUser(UserStatus.ACTIVE)
                ));

        service.resolve(
                GOOGLE_ISSUER,
                SUBJECT
        );

        verify(externalIdentityRepository, never())
                .recordSuccessfulAuthentication(
                        any(UUID.class),
                        any(Instant.class)
                );
    }

    @Test
    void deniedAuthenticationDoesNotUpdateTimestamp() {

        registerIdentity(GOOGLE_ISSUER);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(
                        createUser(UserStatus.SUSPENDED)
                ));

        assertThrows(
                AuthenticationDeniedException.class,
                () -> service.resolve(
                        GOOGLE_ISSUER,
                        SUBJECT
                )
        );

        verify(externalIdentityRepository, never())
                .recordSuccessfulAuthentication(
                        any(UUID.class),
                        any(Instant.class)
                );
    }

    @Test
    void preservesExactExternalIdentityIdentifiers() {

        String issuer =
                "https://example.com/Identity";

        String subject =
                "AbC123xYz";

        when(externalIdentityRepository
                .findByIssuerAndSubject(
                        issuer,
                        subject
                ))
                .thenReturn(Optional.empty());

        assertThrows(
                AuthenticationDeniedException.class,
                () -> service.resolve(
                        issuer,
                        subject
                )
        );

        verify(externalIdentityRepository)
                .findByIssuerAndSubject(
                        issuer,
                        subject
                );
    }

    @Test
    void rejectsMissingExternalIdentityRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new ExternalIdentityResolutionService(
                        null,
                        userRepository
                )
        );
    }

    @Test
    void rejectsMissingUserRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new ExternalIdentityResolutionService(
                        externalIdentityRepository,
                        null
                )
        );
    }

    @Test
    void denialMessageDoesNotExposeInternalReason() {

        for (AuthenticationDeniedException.Reason reason :
                AuthenticationDeniedException.Reason.values()) {

            AuthenticationDeniedException exception =
                    new AuthenticationDeniedException(reason);

            assertEquals(
                    "CHARRON authentication denied",
                    exception.getMessage()
            );

            assertEquals(
                    reason,
                    exception.getReason()
            );
        }
    }

    private void registerIdentity(String issuer) {

        ExternalIdentity identity =
                new ExternalIdentity(
                        EXTERNAL_IDENTITY_ID,
                        USER_ID,
                        issuer,
                        SUBJECT,
                        CREATED_AT,
                        null
                );

        when(externalIdentityRepository
                .findByIssuerAndSubject(
                        issuer,
                        SUBJECT
                ))
                .thenReturn(Optional.of(identity));
    }

    private User createUser(UserStatus status) {

        return new User(
                USER_ID,
                "user@example.com",
                "Authentication Test User",
                status,
                CREATED_AT,
                CREATED_AT
        );
    }

}