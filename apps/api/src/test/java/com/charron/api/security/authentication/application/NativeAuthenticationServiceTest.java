package com.charron.api.security.authentication.application;

import com.charron.api.security.authentication.domain.PasswordCredential;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.charron.api.security.authentication.application
        .AuthenticationDeniedException.Reason;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeAuthenticationServiceTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final String EMAIL =
            "developer@example.com";

    private static final String PASSWORD =
            "Test passphrase 123!";

    private static final String PASSWORD_HASH =
            "stored-password-hash";

    private static final String DUMMY_HASH =
            "dummy-password-hash";

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private UserRepository userRepository;

    private PasswordCredentialRepository credentialRepository;

    private PasswordEncoder passwordEncoder;

    private NativeAuthenticationService service;

    @BeforeEach
    void setUp() {

        userRepository =
                mock(UserRepository.class);

        credentialRepository =
                mock(PasswordCredentialRepository.class);

        passwordEncoder =
                mock(PasswordEncoder.class);

        when(passwordEncoder.encode(anyString()))
                .thenReturn(DUMMY_HASH);

        service = new NativeAuthenticationService(
                userRepository,
                credentialRepository,
                passwordEncoder
        );

        clearInvocations(passwordEncoder);
    }

    @Test
    void authenticatesActiveUserWithCorrectPassword() {

        User user = registerUser(UserStatus.ACTIVE);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenReturn(true);

        User authenticated =
                service.authenticate(
                        EMAIL,
                        PASSWORD
                );

        assertEquals(user, authenticated);

        verify(passwordEncoder)
                .matches(PASSWORD, PASSWORD_HASH);
    }

    @Test
    void rejectsIncorrectPassword() {

        registerUser(UserStatus.ACTIVE);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenReturn(false);

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                PASSWORD
        );
    }

    @Test
    void rejectsUnknownEmailAddress() {

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.empty());

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                PASSWORD
        );

        verifyNoInteractions(credentialRepository);
    }

    @Test
    void performsDummyVerificationForUnknownUser() {

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.empty());

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                PASSWORD
        );

        verify(passwordEncoder)
                .matches(PASSWORD, DUMMY_HASH);
    }

    @Test
    void dummyVerificationCannotAuthenticateUnknownUser() {

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.empty());

        when(passwordEncoder.matches(
                PASSWORD,
                DUMMY_HASH
        )).thenReturn(true);

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                PASSWORD
        );
    }

    @Test
    void rejectsUserWithoutPasswordCredentials() {

        registerUser(UserStatus.ACTIVE);

        when(credentialRepository.findByUserId(USER_ID))
                .thenReturn(Optional.empty());

        assertDenied(
                Reason.PASSWORD_CREDENTIAL_NOT_CONFIGURED,
                EMAIL,
                PASSWORD
        );

        verify(passwordEncoder)
                .matches(PASSWORD, DUMMY_HASH);
    }

    @Test
    void dummyVerificationCannotAuthenticateUserWithoutCredentials() {

        registerUser(UserStatus.ACTIVE);

        when(credentialRepository.findByUserId(USER_ID))
                .thenReturn(Optional.empty());

        when(passwordEncoder.matches(
                PASSWORD,
                DUMMY_HASH
        )).thenReturn(true);

        assertDenied(
                Reason.PASSWORD_CREDENTIAL_NOT_CONFIGURED,
                EMAIL,
                PASSWORD
        );
    }

    @Test
    void rejectsSuspendedUserWithCorrectPassword() {

        registerUser(UserStatus.SUSPENDED);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenReturn(true);

        assertDenied(
                Reason.ACCOUNT_SUSPENDED,
                EMAIL,
                PASSWORD
        );
    }

    @Test
    void rejectsDeactivatedUserWithCorrectPassword() {

        registerUser(UserStatus.DEACTIVATED);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenReturn(true);

        assertDenied(
                Reason.ACCOUNT_DEACTIVATED,
                EMAIL,
                PASSWORD
        );
    }

    @Test
    void verifiesPasswordBeforeRejectingSuspendedAccount() {

        registerUser(UserStatus.SUSPENDED);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenReturn(false);

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                PASSWORD
        );

        verify(passwordEncoder)
                .matches(PASSWORD, PASSWORD_HASH);
    }

    @Test
    void verifiesPasswordBeforeRejectingDeactivatedAccount() {

        registerUser(UserStatus.DEACTIVATED);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenReturn(false);

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                PASSWORD
        );

        verify(passwordEncoder)
                .matches(PASSWORD, PASSWORD_HASH);
    }

    @Test
    void rejectsInvalidStoredPasswordHash() {

        registerUser(UserStatus.ACTIVE);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenThrow(
                new IllegalArgumentException(
                        "Unsupported password hash"
                )
        );

        assertDenied(
                Reason.INVALID_STORED_PASSWORD_HASH,
                EMAIL,
                PASSWORD
        );

        verify(passwordEncoder)
                .matches(PASSWORD, DUMMY_HASH);
    }

    @Test
    void stripsSurroundingEmailWhitespace() {

        User user = registerUser(UserStatus.ACTIVE);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenReturn(true);

        User authenticated =
                service.authenticate(
                        "  " + EMAIL + "  ",
                        PASSWORD
                );

        assertEquals(user, authenticated);

        verify(userRepository)
                .findByEmail(EMAIL);
    }

    @Test
    void preservesPasswordWhitespace() {

        String password =
                "  whitespace-sensitive password  ";

        User user = registerUser(UserStatus.ACTIVE);

        registerCredential();

        when(passwordEncoder.matches(
                password,
                PASSWORD_HASH
        )).thenReturn(true);

        assertEquals(
                user,
                service.authenticate(
                        EMAIL,
                        password
                )
        );

        verify(passwordEncoder)
                .matches(password, PASSWORD_HASH);

        verify(passwordEncoder, never())
                .matches(
                        password.strip(),
                        PASSWORD_HASH
                );
    }

    @Test
    void preservesPasswordCase() {

        String password =
                "CaseSensitivePassword";

        User user = registerUser(UserStatus.ACTIVE);

        registerCredential();

        when(passwordEncoder.matches(
                password,
                PASSWORD_HASH
        )).thenReturn(true);

        assertEquals(
                user,
                service.authenticate(
                        EMAIL,
                        password
                )
        );

        verify(passwordEncoder)
                .matches(password, PASSWORD_HASH);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    void rejectsMissingOrBlankEmail(String email) {

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                email,
                PASSWORD
        );

        verifyNoInteractions(
                userRepository,
                credentialRepository,
                passwordEncoder
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsMissingOrEmptyPassword(String password) {

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                password
        );

        verifyNoInteractions(
                userRepository,
                credentialRepository,
                passwordEncoder
        );
    }

    @Test
    void rejectsExcessiveEmailLength() {

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                "a".repeat(255),
                PASSWORD
        );

        verifyNoInteractions(
                userRepository,
                credentialRepository,
                passwordEncoder
        );
    }

    @Test
    void rejectsExcessivePasswordLength() {

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                "a".repeat(1025)
        );

        verifyNoInteractions(
                userRepository,
                credentialRepository,
                passwordEncoder
        );
    }

    @Test
    void acceptsMaximumSubmittedPasswordLength() {

        String password =
                "a".repeat(1024);

        User user = registerUser(UserStatus.ACTIVE);

        registerCredential();

        when(passwordEncoder.matches(
                password,
                PASSWORD_HASH
        )).thenReturn(true);

        assertEquals(
                user,
                service.authenticate(
                        EMAIL,
                        password
                )
        );
    }

    @Test
    void doesNotCreateUsersDuringAuthentication() {

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.empty());

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                EMAIL,
                PASSWORD
        );

        verify(userRepository, never())
                .insert(any(User.class));
    }

    @Test
    void doesNotCreatePasswordCredentialsDuringAuthentication() {

        registerUser(UserStatus.ACTIVE);

        when(credentialRepository.findByUserId(USER_ID))
                .thenReturn(Optional.empty());

        assertDenied(
                Reason.PASSWORD_CREDENTIAL_NOT_CONFIGURED,
                EMAIL,
                PASSWORD
        );

        verify(credentialRepository, never())
                .insert(any(PasswordCredential.class));
    }

    @Test
    void doesNotModifyPasswordHashDuringAuthentication() {

        registerUser(UserStatus.ACTIVE);

        registerCredential();

        when(passwordEncoder.matches(
                PASSWORD,
                PASSWORD_HASH
        )).thenReturn(true);

        service.authenticate(
                EMAIL,
                PASSWORD
        );

        verify(credentialRepository, never())
                .replacePasswordHash(
                        any(UUID.class),
                        anyString(),
                        anyString(),
                        any(Instant.class)
                );
    }

    @Test
    void generatesDummyHashOnlyDuringInitialization() {

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.empty());

        for (int i = 0; i < 3; i++) {

            assertDenied(
                    Reason.INVALID_CREDENTIALS,
                    EMAIL,
                    PASSWORD
            );
        }

        verify(passwordEncoder, times(3))
                .matches(PASSWORD, DUMMY_HASH);

        verify(passwordEncoder, never())
                .encode(anyString());
    }

    @Test
    void rejectsMissingUserRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new NativeAuthenticationService(
                        null,
                        credentialRepository,
                        passwordEncoder
                )
        );
    }

    @Test
    void rejectsMissingCredentialRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new NativeAuthenticationService(
                        userRepository,
                        null,
                        passwordEncoder
                )
        );
    }

    @Test
    void rejectsMissingPasswordEncoder() {

        assertThrows(
                NullPointerException.class,
                () -> new NativeAuthenticationService(
                        userRepository,
                        credentialRepository,
                        null
                )
        );
    }

    @Test
    void authenticatesUserByUsername() {

        User user = registerUser(UserStatus.ACTIVE);

        when(userRepository.findByUsername("developer"))
                .thenReturn(Optional.of(user));

        registerCredential();

        when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH))
                .thenReturn(true);

        assertEquals(
                user,
                service.authenticate("developer", PASSWORD)
        );

        verify(userRepository).findByUsername("developer");

        verify(userRepository, never()).findByEmail(anyString());
    }

    @Test
    void stripsSurroundingUsernameWhitespace() {

        User user = registerUser(UserStatus.ACTIVE);

        when(userRepository.findByUsername("developer"))
                .thenReturn(Optional.of(user));

        registerCredential();

        when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH))
                .thenReturn(true);

        assertEquals(
                user,
                service.authenticate("  developer  ", PASSWORD)
        );
    }

    @Test
    void rejectsUnknownUsername() {

        when(userRepository.findByUsername("unknown"))
                .thenReturn(Optional.empty());

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                "unknown",
                PASSWORD
        );

        verify(passwordEncoder).matches(PASSWORD, DUMMY_HASH);

        verifyNoInteractions(credentialRepository);
    }

    @Test
    void rejectsIncorrectPasswordWithUsername() {

        User user = registerUser(UserStatus.ACTIVE);

        when(userRepository.findByUsername("developer"))
                .thenReturn(Optional.of(user));

        registerCredential();

        when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH))
                .thenReturn(false);

        assertDenied(
                Reason.INVALID_CREDENTIALS,
                "developer",
                PASSWORD
        );
    }

    @Test
    void rejectsSuspendedUserWithUsername() {

        User user = registerUser(UserStatus.SUSPENDED);

        when(userRepository.findByUsername("developer"))
                .thenReturn(Optional.of(user));

        registerCredential();

        when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH))
                .thenReturn(true);

        assertDenied(
                Reason.ACCOUNT_SUSPENDED,
                "developer",
                PASSWORD
        );
    }

    @Test
    void rejectsDeactivatedUserWithUsername() {

        User user = registerUser(UserStatus.DEACTIVATED);

        when(userRepository.findByUsername("developer"))
                .thenReturn(Optional.of(user));

        registerCredential();

        when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH))
                .thenReturn(true);

        assertDenied(
                Reason.ACCOUNT_DEACTIVATED,
                "developer",
                PASSWORD
        );
    }

    private User registerUser(UserStatus status) {

        User user = new User(
                USER_ID,
                EMAIL,
                "Native Authentication Test User",
                status,
                CREATED_AT,
                CREATED_AT
        );

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.of(user));

        return user;
    }

    private void registerCredential() {

        PasswordCredential credential =
                new PasswordCredential(
                        USER_ID,
                        PASSWORD_HASH,
                        CREATED_AT,
                        CREATED_AT
                );

        when(credentialRepository.findByUserId(USER_ID))
                .thenReturn(Optional.of(credential));
    }

    private void assertDenied(
            Reason expectedReason,
            String email,
            String password
    ) {

        AuthenticationDeniedException exception =
                assertThrows(
                        AuthenticationDeniedException.class,
                        () -> service.authenticate(
                                email,
                                password
                        )
                );

        assertEquals(
                expectedReason,
                exception.getReason()
        );

        assertEquals(
                "CHARRON authentication denied",
                exception.getMessage()
        );
    }

}