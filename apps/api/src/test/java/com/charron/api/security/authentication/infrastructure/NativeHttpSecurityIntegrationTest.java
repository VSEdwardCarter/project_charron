package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.PasswordCredentialRepository;
import com.charron.api.security.authentication.domain.PasswordCredential;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import com.charron.api.support.OrganizationTestFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
class NativeHttpSecurityIntegrationTest {

    private static final String TEST_PASSWORD =
            "Charron-Integration-Test-Only";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordCredentialRepository credentialRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final Set<UUID> fixtureUserIds =
            new LinkedHashSet<>();

    private UUID userId;

    private String email;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();

        fixtureUserIds.add(userId);

        email = userId + "@example.test";

        Instant now = Instant.now();

        userRepository.insert(
                new User(
                        userId,
                        email,
                        "Security Integration Test",
                        UserStatus.ACTIVE,
                        now,
                        now
                )
        );

        credentialRepository.insert(
                new PasswordCredential(
                        userId,
                        passwordEncoder.encode(TEST_PASSWORD),
                        now,
                        now
                )
        );
    }

    @AfterEach
    void tearDown() {

        for (UUID fixtureUserId : fixtureUserIds) {

            OrganizationTestFixture.deleteUserFixture(
                    jdbcTemplate,
                    fixtureUserId
            );
        }

        fixtureUserIds.clear();
    }

    @Test
    void presentsNativeLoginPage() throws Exception {

        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        containsString("username")
                ))
                .andExpect(content().string(
                        containsString("password")
                ));
    }

    @Test
    void doesNotPresentGoogleLoginWithoutGoogleProfile()
            throws Exception {

        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        not(containsString(
                                "/oauth2/authorization/google"
                        ))
                ));
    }

    @Test
    void rejectsUnauthenticatedOperationalRequest()
            throws Exception {

        mockMvc.perform(get("/api/equipment"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void rejectsLoginWithoutCsrfToken()
            throws Exception {

        mockMvc.perform(
                        post("/login")
                                .param("username", email)
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsLoginWithInvalidCsrfToken()
            throws Exception {

        mockMvc.perform(
                        post("/login")
                                .with(csrf().useInvalidToken())
                                .param("username", email)
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void authenticatesValidNativeCredentials()
            throws Exception {

        MockHttpSession session = authenticate();

        SecurityContext securityContext =
                (SecurityContext) session.getAttribute(
                        HttpSessionSecurityContextRepository
                                .SPRING_SECURITY_CONTEXT_KEY
                );

        assertNotNull(securityContext);

        assertNotNull(
                securityContext.getAuthentication()
        );

        assertTrue(
                securityContext.getAuthentication()
                        .isAuthenticated()
        );

        CharronNativePrincipal principal =
                assertInstanceOf(
                        CharronNativePrincipal.class,
                        securityContext.getAuthentication()
                                .getPrincipal()
                );

        assertEquals(
                userId,
                principal.getUserId()
        );

        UUID binding = authenticationBinding(session);

        AuthenticationRecord record =
                authenticationRecord(binding);

        assertEquals(userId, record.userId());
        assertEquals(
                record.authenticatedAt(),
                record.lastActivityAt()
        );

        assertAuthenticationLease(record);

        assertNull(record.invalidatedAt());
        assertNull(record.invalidationReason());

        assertEquals(1, authenticationCount(userId));
    }

    @Test
    void rejectsInvalidNativeCredentials()
            throws Exception {

        mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param("username", email)
                                .param(
                                        "password",
                                        "Incorrect-Test-Password"
                                )
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void rejectsUnknownNativeUser()
            throws Exception {

        mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param(
                                        "username",
                                        "unknown@example.test"
                                )
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void deniesOperationalAccessAfterAuthentication()
            throws Exception {

        MockHttpSession session = authenticate();

        mockMvc.perform(
                        get("/api/equipment")
                                .session(session)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void changesSessionIdAfterAuthentication()
            throws Exception {

        MockHttpSession initialSession =
                new MockHttpSession();

        String initialSessionId =
                initialSession.getId();

        MvcResult result = mockMvc.perform(
                        post("/login")
                                .session(initialSession)
                                .with(csrf())
                                .with(request -> {

                                    request.setRequestedSessionId(
                                            initialSessionId
                                    );

                                    request.setRequestedSessionIdValid(
                                            true
                                    );

                                    request.setRequestedSessionIdFromCookie(
                                            true
                                    );

                                    return request;
                                })
                                .param("username", email)
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isOk())
                .andReturn();

        MockHttpSession authenticatedSession =
                (MockHttpSession) result.getRequest()
                        .getSession(false);

        assertNotNull(authenticatedSession);

        assertNotEquals(
                initialSessionId,
                authenticatedSession.getId(),
                "Session ID must change after authentication"
        );
    }

    @Test
    void rejectsLogoutWithoutCsrfToken()
            throws Exception {

        MockHttpSession session = authenticate();

        mockMvc.perform(
                        post("/logout")
                                .session(session)
                )
                .andExpect(status().isForbidden());

        assertFalse(session.isInvalid());

        assertNotNull(
                session.getAttribute(
                        HttpSessionSecurityContextRepository
                                .SPRING_SECURITY_CONTEXT_KEY
                )
        );
    }

    @Test
    void invalidatesSessionAfterSuccessfulLogout()
            throws Exception {

        MockHttpSession session = authenticate();

        UUID binding = authenticationBinding(session);

        mockMvc.perform(
                        post("/logout")
                                .session(session)
                                .with(csrf())
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?logout"));

        assertTrue(session.isInvalid());

        assertInvalidated(binding, "LOGOUT");

        mockMvc.perform(get("/api/auth/session"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void protectsSwaggerOutsideDevelopmentProfile()
            throws Exception {

        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));

        MockHttpSession session = authenticate();

        mockMvc.perform(
                        get("/swagger-ui.html")
                                .session(session)
                )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                        get("/v3/api-docs")
                                .session(session)
                )
                .andExpect(status().isForbidden());
    }

    private MockHttpSession authenticate()
            throws Exception {

        MvcResult result = mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param("username", email)
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isOk())
                .andExpect(content().string(
                        "CHARRON authentication successful."
                ))
                .andReturn();

        MockHttpSession session =
                (MockHttpSession) result.getRequest()
                        .getSession(false);

        assertNotNull(session);

        return session;
    }

    @Test
    void invalidCredentialsDoNotEstablishAuthenticatedSession()
            throws Exception {

        MvcResult result = mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param("username", email)
                                .param(
                                        "password",
                                        "Incorrect-Test-Password"
                                )
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"))
                .andReturn();

        assertNoAuthenticatedSession(result);
    }

    @Test
    void unknownUserDoesNotEstablishAuthenticatedSession()
            throws Exception {

        MvcResult result = mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param(
                                        "username",
                                        UUID.randomUUID() + "@example.test"
                                )
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"))
                .andReturn();

        assertNoAuthenticatedSession(result);
    }

    @Test
    void rejectsSuspendedUserWithValidCredentials()
            throws Exception {

        String suspendedEmail =
                createUserWithStatus(UserStatus.SUSPENDED);

        MvcResult result = mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param("username", suspendedEmail)
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"))
                .andReturn();

        assertNoAuthenticatedSession(result);
    }

    @Test
    void rejectsDeactivatedUserWithValidCredentials()
            throws Exception {

        String deactivatedEmail =
                createUserWithStatus(UserStatus.DEACTIVATED);

        MvcResult result = mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param("username", deactivatedEmail)
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"))
                .andReturn();

        assertNoAuthenticatedSession(result);
    }

    @Test
    void invalidatedSessionCannotRetainSecurityContext()
            throws Exception {

        MockHttpSession session = authenticate();

        assertNotNull(
                session.getAttribute(
                        HttpSessionSecurityContextRepository
                                .SPRING_SECURITY_CONTEXT_KEY
                )
        );

        mockMvc.perform(
                        post("/logout")
                                .session(session)
                                .with(csrf())
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?logout"));

        assertTrue(session.isInvalid());

        assertThrows(
                IllegalStateException.class,
                () -> session.getAttribute(
                        HttpSessionSecurityContextRepository
                                .SPRING_SECURITY_CONTEXT_KEY
                )
        );
    }

    private String createUserWithStatus(
            UserStatus status
    ) {

        UUID additionalUserId = UUID.randomUUID();

        fixtureUserIds.add(additionalUserId);

        String additionalEmail =
                additionalUserId + "@example.test";

        Instant now = Instant.now();

        userRepository.insert(
                new User(
                        additionalUserId,
                        additionalEmail,
                        "Security Status Integration Test",
                        status,
                        now,
                        now
                )
        );

        credentialRepository.insert(
                new PasswordCredential(
                        additionalUserId,
                        passwordEncoder.encode(TEST_PASSWORD),
                        now,
                        now
                )
        );

        return additionalEmail;
    }

    private void assertNoAuthenticatedSession(
            MvcResult result
    ) {

        MockHttpSession session =
                (MockHttpSession) result.getRequest()
                        .getSession(false);

        if (session == null) {
            return;
        }

        SecurityContext securityContext =
                (SecurityContext) session.getAttribute(
                        HttpSessionSecurityContextRepository
                                .SPRING_SECURITY_CONTEXT_KEY
                );

        assertTrue(
                securityContext == null
                        || securityContext.getAuthentication() == null
                        || !securityContext.getAuthentication()
                        .isAuthenticated(),
                "Rejected authentication must not establish "
                        + "an authenticated session"
        );
    }

    @Test
    void throttlesRepeatedNativeAuthenticationAttempts()
            throws Exception {

        String sourceAddress = "192.0.2.100";

        for (int i = 0; i < 5; i++) {

            mockMvc.perform(
                            post("/login")
                                    .with(csrf())
                                    .with(request -> {
                                        request.setRemoteAddr(sourceAddress);
                                        return request;
                                    })
                                    .param("username", email)
                                    .param("password", "Incorrect-Test-Password")
                    )
                    .andExpect(status().isFound())
                    .andExpect(redirectedUrl("/login?error"));
        }

        // Correct credentials must also be rejected
        // while the account is throttled.

        MvcResult result = mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .with(request -> {
                                    request.setRemoteAddr(sourceAddress);
                                    return request;
                                })
                                .param("username", email)
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"))
                .andReturn();

        assertNoAuthenticatedSession(result);
    }

    @Test
    void revokesExistingSessionWhenAccountIsSuspended()
            throws Exception {

        assertSessionRevoked(UserStatus.SUSPENDED);
    }

    @Test
    void revokesExistingSessionWhenAccountIsDeactivated()
            throws Exception {

        assertSessionRevoked(UserStatus.DEACTIVATED);
    }

    private void assertSessionRevoked(
            UserStatus status
    ) throws Exception {

        MockHttpSession session = authenticate();

        UUID binding = authenticationBinding(session);

        int updated = jdbcTemplate.update(
                """
                    UPDATE users
                    SET status = ?,
                        updated_at = GREATEST(clock_timestamp(), updated_at, created_at)
                    WHERE id = ?
                """,
                status.name(),
                userId
        );

        assertEquals(1, updated);

        mockMvc.perform(
                        get("/api/auth/session")
                                .session(session)
                )
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        assertTrue(session.isInvalid());

        assertInvalidated(binding, "ACCOUNT_REVOKED");
    }

    // ========================================================
    // Persistent authentication lifecycle
    // ========================================================

    @Test
    void authenticatedRequestRenewsPersistentAuthentication()
            throws Exception {

        MockHttpSession session = authenticate();

        UUID binding = authenticationBinding(session);

        AuthenticationRecord before =
                authenticationRecord(binding);

        mockMvc.perform(
                        get("/api/auth/session")
                                .session(session)
                )
                .andExpect(status().isOk());

        AuthenticationRecord after =
                authenticationRecord(binding);

        assertEquals(before.userId(), after.userId());

        assertEquals(
                before.authenticatedAt(),
                after.authenticatedAt()
        );

        assertTrue(
                after.lastActivityAt()
                        .isAfter(before.lastActivityAt())
        );

        assertTrue(
                after.expiresAt()
                        .isAfter(before.expiresAt())
        );

        assertAuthenticationLease(after);

        assertNull(after.invalidatedAt());
        assertNull(after.invalidationReason());

        assertEquals(1, authenticationCount(userId));
    }

    @Test
    void rejectsAdministrativelyInvalidatedAuthentication()
            throws Exception {

        MockHttpSession session = authenticate();

        UUID binding = authenticationBinding(session);

        Boolean invalidated = jdbcTemplate.queryForObject(
                """
                SELECT public.invalidate_authentication_session(
                    ?, ?, 'ADMINISTRATIVE'
                )
                """,
                Boolean.class,
                userId,
                binding
        );

        assertEquals(Boolean.TRUE, invalidated);

        mockMvc.perform(
                        get("/api/auth/session")
                                .session(session)
                )
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        assertTrue(session.isInvalid());

        assertInvalidated(binding, "ADMINISTRATIVE");
    }

    @Test
    void rejectedLoginCreatesNoPersistentAuthentication()
            throws Exception {

        assertEquals(0, authenticationCount(userId));

        mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param("username", email)
                                .param(
                                        "password",
                                        "Incorrect-Test-Password"
                                )
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"));

        assertEquals(0, authenticationCount(userId));
    }

    // ========================================================
    // Persistent authentication assertions
    // ========================================================

    private UUID authenticationBinding(
            MockHttpSession session
    ) {

        var identity =
                AuthenticationSessionBinding.resolve(session)
                        .orElseThrow();

        assertEquals(userId, identity.userId());

        return identity.authenticationSessionBinding();
    }

    private int authenticationCount(UUID individualId) {

        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)::integer
                FROM public.authentication_sessions
                WHERE user_id = ?
                """,
                Integer.class,
                individualId
        );

        assertNotNull(count);

        return count;
    }

    private AuthenticationRecord authenticationRecord(
            UUID binding
    ) {

        AuthenticationRecord record =
                jdbcTemplate.queryForObject(
                        """
                        SELECT
                            user_id,
                            authenticated_at,
                            last_activity_at,
                            expires_at,
                            invalidated_at,
                            invalidation_reason
                        FROM public.authentication_sessions
                        WHERE id = ?
                        """,
                        (rs, rowNum) ->
                                new AuthenticationRecord(
                                        rs.getObject(
                                                "user_id",
                                                UUID.class
                                        ),
                                        rs.getObject(
                                                "authenticated_at",
                                                OffsetDateTime.class
                                        ),
                                        rs.getObject(
                                                "last_activity_at",
                                                OffsetDateTime.class
                                        ),
                                        rs.getObject(
                                                "expires_at",
                                                OffsetDateTime.class
                                        ),
                                        rs.getObject(
                                                "invalidated_at",
                                                OffsetDateTime.class
                                        ),
                                        rs.getString(
                                                "invalidation_reason"
                                        )
                                ),
                        binding
                );

        assertNotNull(record);

        return record;
    }

    private void assertAuthenticationLease(
            AuthenticationRecord record
    ) {

        assertEquals(
                Duration.ofMinutes(30),
                Duration.between(
                        record.lastActivityAt(),
                        record.expiresAt()
                )
        );
    }

    private void assertInvalidated(
            UUID binding,
            String expectedReason
    ) {

        AuthenticationRecord record =
                authenticationRecord(binding);

        assertEquals(userId, record.userId());

        assertNotNull(record.invalidatedAt());

        assertEquals(
                expectedReason,
                record.invalidationReason()
        );

        assertFalse(
                record.invalidatedAt()
                        .isBefore(record.lastActivityAt())
        );
    }

    private record AuthenticationRecord(
            UUID userId,
            OffsetDateTime authenticatedAt,
            OffsetDateTime lastActivityAt,
            OffsetDateTime expiresAt,
            OffsetDateTime invalidatedAt,
            String invalidationReason
    ) {
    }
}