package com.charron.api.security.identity.infrastructure;

import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import com.charron.api.security.authentication.application.PasswordCredentialRepository;
import com.charron.api.security.authentication.application.NativeAuthenticationService;
import com.charron.api.security.organization.application.OrganizationMembershipRepository;
import com.charron.api.security.identity.application.IndividualRegistrationRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({"test", "restricted-runtime", "security-test"})
@Transactional
class RuntimeSecurityIndividualRegistrationTest {

    private static final String PASSWORD =
            "Individual registration test password";

    @Autowired
    private IndividualRegistrationRepository registrationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordCredentialRepository credentialRepository;

    @Autowired
    private OrganizationMembershipRepository membershipRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private NativeAuthenticationService authenticationService;

    private String email;

    private String username;

    private String passwordHash;

    @BeforeEach
    void setUp() {

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test_runtime",
                jdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        UUID identifier = UUID.randomUUID();

        email = identifier + "@example.com";

        username = "user-" + identifier;

        passwordHash = passwordEncoder.encode(PASSWORD);
    }

    @Test
    void registersIndividualAccount() {

        UUID userId = register();

        User user = userRepository.findById(userId)
                .orElseThrow();

        assertEquals(userId, user.id());
        assertEquals(email, user.email());
        assertEquals(username, user.username());
        assertEquals("First", user.firstName());
        assertEquals("Last", user.lastName());
        assertEquals("First Last", user.displayName());
        assertEquals(UserStatus.ACTIVE, user.status());

        assertNotNull(user.createdAt());
        assertEquals(user.createdAt(), user.updatedAt());
    }

    @Test
    void persistsEncodedPasswordCredential() {

        UUID userId = register();

        var credential = credentialRepository
                .findByUserId(userId)
                .orElseThrow();

        assertEquals(userId, credential.userId());

        assertEquals(
                passwordHash,
                credential.passwordHash()
        );

        assertNotEquals(
                PASSWORD,
                credential.passwordHash()
        );

        assertTrue(
                passwordEncoder.matches(
                        PASSWORD,
                        credential.passwordHash()
                )
        );
    }

    @Test
    void normalizesIdentityAttributes() {

        UUID userId = register(
                "  First  ",
                "  Last  ",
                "  " + email.toUpperCase(Locale.ROOT) + "  ",
                "  " + username.toUpperCase(Locale.ROOT) + "  ",
                passwordHash
        );

        User user = userRepository.findById(userId)
                .orElseThrow();

        assertEquals(email, user.email());
        assertEquals(username, user.username());
        assertEquals("First", user.firstName());
        assertEquals("Last", user.lastName());
    }

    @Test
    void registeredAccountCanAuthenticateByEmail() {

        UUID userId = register();

        User authenticated =
                authenticationService.authenticate(
                        email,
                        PASSWORD
                );

        assertEquals(userId, authenticated.id());
    }

    @Test
    void registeredAccountCanAuthenticateByUsername() {

        UUID userId = register();

        User authenticated =
                authenticationService.authenticate(
                        username.toUpperCase(Locale.ROOT),
                        PASSWORD
                );

        assertEquals(userId, authenticated.id());
    }

    @Test
    void registrationDoesNotCreateOrganizationMembership() {

        UUID userId = register();

        assertTrue(
                membershipRepository
                        .findByUserId(userId)
                        .isEmpty()
        );
    }

    @Test
    void registeredEmailRemainsUnverified() {

        UUID userId = register();

        User user = userRepository.findById(userId)
                .orElseThrow();

        assertNull(user.emailVerifiedAt());

        assertFalse(user.isEmailVerified());
    }

    @Test
    void rejectsDuplicateEmailIgnoringCapitalization() {

        register();

        assertThrows(
                DataIntegrityViolationException.class,
                () -> register(
                        "Another",
                        "User",
                        email.toUpperCase(Locale.ROOT),
                        "other-" + UUID.randomUUID(),
                        passwordHash
                )
        );
    }

    @Test
    void rejectsDuplicateUsernameIgnoringCapitalization() {

        register();

        assertThrows(
                DataIntegrityViolationException.class,
                () -> register(
                        "Another",
                        "User",
                        UUID.randomUUID() + "@example.com",
                        username.toUpperCase(Locale.ROOT),
                        passwordHash
                )
        );
    }

    @Test
    void rejectsMissingFirstName() {

        assertThrows(
                DataAccessException.class,
                () -> register(
                        null,
                        "Last",
                        email,
                        username,
                        passwordHash
                )
        );
    }

    @Test
    void rejectsBlankLastName() {

        assertThrows(
                DataAccessException.class,
                () -> register(
                        "First",
                        "   ",
                        email,
                        username,
                        passwordHash
                )
        );
    }

    @Test
    void rejectsInvalidEmail() {

        assertThrows(
                DataAccessException.class,
                () -> register(
                        "First",
                        "Last",
                        "invalid-email",
                        username,
                        passwordHash
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ab",
            "invalid username",
            "user@example.com",
            "-invalid"
    })
    void rejectsInvalidUsername(String invalidUsername) {

        assertThrows(
                DataAccessException.class,
                () -> register(
                        "First",
                        "Last",
                        email,
                        invalidUsername,
                        passwordHash
                )
        );
    }

    @Test
    void rejectsPlaintextPassword() {

        assertThrows(
                DataAccessException.class,
                () -> register(
                        "First",
                        "Last",
                        email,
                        username,
                        PASSWORD
                )
        );
    }

    @Test
    void rejectsMissingPasswordHash() {

        assertThrows(
                DataAccessException.class,
                () -> register(
                        "First",
                        "Last",
                        email,
                        username,
                        null
                )
        );
    }

    @Test
    void runtimeCanExecuteRegistrationFunction() {

        assertEquals(
                Boolean.TRUE,
                jdbcTemplate.queryForObject("""
                        SELECT has_function_privilege(
                            current_user,
                            'public.register_individual_account(text,text,text,text,text)',
                            'EXECUTE'
                        )
                        """,
                        Boolean.class
                )
        );
    }

    @Test
    void publicCannotExecuteRegistrationFunction() {

        assertEquals(
                Boolean.FALSE,
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM pg_proc p
                            CROSS JOIN LATERAL aclexplode(
                                COALESCE(
                                    p.proacl,
                                    acldefault('f', p.proowner)
                                )
                            ) AS acl
                            WHERE p.oid =
                                'public.register_individual_account(text,text,text,text,text)'
                                ::regprocedure
                              AND acl.grantee = 0
                              AND acl.privilege_type = 'EXECUTE'
                        )
                        """,
                        Boolean.class
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT",
            "UPDATE",
            "DELETE",
            "TRUNCATE"
    })
    void runtimeCannotDirectlyModifyUsers(String privilege) {

        assertEquals(
                Boolean.FALSE,
                jdbcTemplate.queryForObject("""
                        SELECT has_table_privilege(
                            current_user,
                            'public.users',
                            ?
                        )
                        """,
                        Boolean.class,
                        privilege
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT",
            "UPDATE",
            "DELETE",
            "TRUNCATE"
    })
    void runtimeCannotDirectlyModifyCredentials(
            String privilege
    ) {

        assertEquals(
                Boolean.FALSE,
                jdbcTemplate.queryForObject("""
                        SELECT has_table_privilege(
                            current_user,
                            'public.user_password_credentials',
                            ?
                        )
                        """,
                        Boolean.class,
                        privilege
                )
        );
    }

    @Test
    void registrationFunctionUsesSecurityDefiner() {

        assertEquals(
                Boolean.TRUE,
                jdbcTemplate.queryForObject("""
                        SELECT prosecdef
                        FROM pg_proc
                        WHERE oid =
                            'public.register_individual_account(text,text,text,text,text)'
                            ::regprocedure
                        """,
                        Boolean.class
                )
        );
    }

    private UUID register() {

        return register(
                "First",
                "Last",
                email,
                username,
                passwordHash
        );
    }

    private UUID register(
            String firstName,
            String lastName,
            String email,
            String username,
            String passwordHash
    ) {

        return registrationRepository.register(
                firstName,
                lastName,
                email,
                username,
                passwordHash
        );
    }
}