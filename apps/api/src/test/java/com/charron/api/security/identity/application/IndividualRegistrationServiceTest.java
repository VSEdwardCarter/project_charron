package com.charron.api.security.identity.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IndividualRegistrationServiceTest {

    private static final String FIRST_NAME = "First";

    private static final String LAST_NAME = "Last";

    private static final String EMAIL = "user@example.com";

    private static final String USERNAME = "developer";

    private static final String PASSWORD =
            "Individual registration test password";

    private static final String PASSWORD_HASH =
            "encoded-password-hash";

    private IndividualRegistrationRepository repository;

    private PasswordEncoder passwordEncoder;

    private IndividualRegistrationService service;

    @BeforeEach
    void setUp() {

        repository = mock(
                IndividualRegistrationRepository.class
        );

        passwordEncoder = mock(PasswordEncoder.class);

        service = new IndividualRegistrationService(
                repository,
                passwordEncoder
        );
    }

    @Test
    void registersValidIndividualAccount() {

        UUID userId = prepareRegistration(PASSWORD);

        assertEquals(userId, register());

        verify(passwordEncoder).encode(PASSWORD);

        verify(repository).register(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD_HASH
        );
    }

    @Test
    void normalizesIdentityAttributes() {

        UUID userId = prepareRegistration(PASSWORD);

        UUID registered = service.register(
                "  First  ",
                "  Last  ",
                "  USER@EXAMPLE.COM  ",
                "  Developer  ",
                PASSWORD,
                PASSWORD
        );

        assertEquals(userId, registered);

        verify(repository).register(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD_HASH
        );
    }

    @Test
    void preservesPasswordWhitespaceAndCapitalization() {

        String password = "  Case Sensitive Password  ";

        UUID userId = prepareRegistration(password);

        assertEquals(
                userId,
                service.register(
                        FIRST_NAME,
                        LAST_NAME,
                        EMAIL,
                        USERNAME,
                        password,
                        password
                )
        );

        verify(passwordEncoder).encode(password);
    }

    @Test
    void repositoryReceivesOnlyEncodedPassword() {

        prepareRegistration(PASSWORD);

        register();

        verify(repository).register(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD_HASH
        );

        verify(repository, never()).register(
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                eq(PASSWORD)
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    void rejectsMissingFirstName(String firstName) {

        assertInvalid(
                firstName,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD,
                PASSWORD
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    void rejectsMissingLastName(String lastName) {

        assertInvalid(
                FIRST_NAME,
                lastName,
                EMAIL,
                USERNAME,
                PASSWORD,
                PASSWORD
        );
    }

    @Test
    void rejectsExcessiveFirstNameLength() {

        assertInvalid(
                "a".repeat(101),
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD,
                PASSWORD
        );
    }

    @Test
    void rejectsExcessiveLastNameLength() {

        assertInvalid(
                FIRST_NAME,
                "a".repeat(101),
                EMAIL,
                USERNAME,
                PASSWORD,
                PASSWORD
        );
    }

    @Test
    void rejectsControlCharactersInNames() {

        assertInvalid(
                "First\nName",
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD,
                PASSWORD
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-email",
            "@example.com",
            "user@",
            "user@@example.com",
            "user name@example.com"
    })
    void rejectsInvalidEmail(String email) {

        assertInvalid(
                FIRST_NAME,
                LAST_NAME,
                email,
                USERNAME,
                PASSWORD,
                PASSWORD
        );
    }

    @Test
    void rejectsExcessiveEmailLength() {

        assertInvalid(
                FIRST_NAME,
                LAST_NAME,
                "a".repeat(255) + "@example.com",
                USERNAME,
                PASSWORD,
                PASSWORD
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "ab",
            "-developer",
            "developer one",
            "developer@example.com",
            "developer!"
    })
    void rejectsInvalidUsername(String username) {

        assertInvalid(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                username,
                PASSWORD,
                PASSWORD
        );
    }

    @Test
    void rejectsExcessiveUsernameLength() {

        assertInvalid(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                "a".repeat(65),
                PASSWORD,
                PASSWORD
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "short-password"})
    void rejectsInvalidPassword(String password) {

        assertInvalid(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                password,
                password
        );
    }

    @Test
    void rejectsExcessivePasswordLength() {

        String password = "a".repeat(1025);

        assertInvalid(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                password,
                password
        );
    }

    @Test
    void rejectsMissingPasswordConfirmation() {

        assertInvalid(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD,
                null
        );
    }

    @Test
    void rejectsMismatchedPasswordConfirmation() {

        assertInvalid(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD,
                PASSWORD + "!"
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {15, 1024})
    void acceptsPasswordLengthBoundaries(int length) {

        String password = "a".repeat(length);

        UUID userId = prepareRegistration(password);

        assertEquals(
                userId,
                service.register(
                        FIRST_NAME,
                        LAST_NAME,
                        EMAIL,
                        USERNAME,
                        password,
                        password
                )
        );
    }

    @Test
    void translatesDuplicateIdentityIntoRegistrationConflict() {

        when(passwordEncoder.encode(PASSWORD))
                .thenReturn(PASSWORD_HASH);

        when(repository.register(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD_HASH
        )).thenThrow(
                new DuplicateKeyException(
                        "Internal database constraint information"
                )
        );

        IndividualRegistrationConflictException exception =
                assertThrows(
                        IndividualRegistrationConflictException.class,
                        this::register
                );

        assertEquals(
                "Unable to register with the supplied account information.",
                exception.getMessage()
        );
    }

    @Test
    void doesNotMisrepresentDatabaseFailureAsConflict() {

        when(passwordEncoder.encode(PASSWORD))
                .thenReturn(PASSWORD_HASH);

        when(repository.register(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD_HASH
        )).thenThrow(
                new DataAccessResourceFailureException(
                        "Database unavailable"
                )
        );

        assertThrows(
                DataAccessResourceFailureException.class,
                this::register
        );
    }

    @Test
    void doesNotPersistAccountWhenPasswordEncodingFails() {

        when(passwordEncoder.encode(PASSWORD))
                .thenThrow(
                        new IllegalStateException(
                                "Password encoding unavailable"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                this::register
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new IndividualRegistrationService(
                        null,
                        passwordEncoder
                )
        );
    }

    @Test
    void rejectsMissingPasswordEncoder() {

        assertThrows(
                NullPointerException.class,
                () -> new IndividualRegistrationService(
                        repository,
                        null
                )
        );
    }

    private UUID register() {

        return service.register(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD,
                PASSWORD
        );
    }

    private UUID prepareRegistration(String password) {

        UUID userId = UUID.randomUUID();

        when(passwordEncoder.encode(password))
                .thenReturn(PASSWORD_HASH);

        when(repository.register(
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                USERNAME,
                PASSWORD_HASH
        )).thenReturn(userId);

        return userId;
    }

    private void assertInvalid(
            String firstName,
            String lastName,
            String email,
            String username,
            String password,
            String passwordConfirmation
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.register(
                        firstName,
                        lastName,
                        email,
                        username,
                        password,
                        passwordConfirmation
                )
        );

        verifyNoInteractions(
                passwordEncoder,
                repository
        );
    }
}