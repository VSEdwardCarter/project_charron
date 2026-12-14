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
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "CHARRON_GOOGLE_CLIENT_ID=charron-test-client",
        "CHARRON_GOOGLE_CLIENT_SECRET=charron-test-secret"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test", "google"})
class CombinedHttpSecurityIntegrationTest {

    private static final String TEST_PASSWORD =
            "Charron-Combined-Integration-Test-Only";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordCredentialRepository credentialRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private UUID userId;

    private String email;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();

        email = userId + "@example.test";

        Instant now = Instant.now();

        userRepository.insert(
                new User(
                        userId,
                        email,
                        "Combined Authentication Test",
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

        OrganizationTestFixture.deleteUserFixture(
                jdbcTemplate,
                userId
        );
    }

    @Test
    void presentsBothAuthenticationMethods()
            throws Exception {

        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        containsString("username")
                ))
                .andExpect(content().string(
                        containsString("password")
                ))
                .andExpect(content().string(
                        containsString(
                                "/oauth2/authorization/google"
                        )
                ));
    }

    @Test
    void rejectsUnauthenticatedApiRequests()
            throws Exception {

        mockMvc.perform(get("/api/equipment"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void initiatesGoogleAuthenticationWhenExplicitlySelected()
            throws Exception {

        mockMvc.perform(
                        get("/oauth2/authorization/google")
                )
                .andExpect(status().isFound())
                .andExpect(header().string(
                        "Location",
                        containsString(
                                "https://accounts.google.com/"
                        )
                ))
                .andExpect(header().string(
                        "Location",
                        containsString("state=")
                ))
                .andExpect(header().string(
                        "Location",
                        containsString(
                                "client_id=charron-test-client"
                        )
                ));
    }

    @Test
    void nativeAuthenticationRemainsAvailable()
            throws Exception {

        MockHttpSession session = authenticateNative();

        SecurityContext context =
                (SecurityContext) session.getAttribute(
                        HttpSessionSecurityContextRepository
                                .SPRING_SECURITY_CONTEXT_KEY
                );

        assertNotNull(context);

        assertTrue(
                context.getAuthentication()
                        .isAuthenticated()
        );

        CharronNativePrincipal principal =
                assertInstanceOf(
                        CharronNativePrincipal.class,
                        context.getAuthentication()
                                .getPrincipal()
                );

        assertEquals(
                userId,
                principal.getUserId()
        );
    }

    @Test
    void rejectsInvalidNativeCredentialsWithGoogleEnabled()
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
    void preservesDefaultDenyAfterNativeAuthentication()
            throws Exception {

        MockHttpSession session = authenticateNative();

        mockMvc.perform(
                        get("/api/equipment")
                                .session(session)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void nativeLogoutReturnsToCharronLogin()
            throws Exception {

        MockHttpSession session = authenticateNative();

        mockMvc.perform(
                        post("/logout")
                                .session(session)
                                .with(csrf())
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?logout"));

        assertTrue(session.isInvalid());
    }

    @Test
    void rejectsUnsolicitedGoogleCallback()
            throws Exception {

        mockMvc.perform(
                        get("/login/oauth2/code/google")
                                .param("code", "invalid-test-code")
                                .param("state", "invalid-test-state")
                )
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void preservesLoginCsrfProtectionWithGoogleEnabled()
            throws Exception {

        mockMvc.perform(
                        post("/login")
                                .param("username", email)
                                .param("password", TEST_PASSWORD)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void preservesLogoutCsrfProtectionWithGoogleEnabled()
            throws Exception {

        MockHttpSession session = authenticateNative();

        mockMvc.perform(
                        post("/logout")
                                .session(session)
                )
                .andExpect(status().isForbidden());

        assertFalse(session.isInvalid());
    }

    private MockHttpSession authenticateNative()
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
    void discoversBothAuthenticationProviders()
            throws Exception {

        mockMvc.perform(get("/api/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nativeAuthentication")
                        .value(true))
                .andExpect(jsonPath("$.google")
                        .value(true))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    @Test
    void discoversSessionAfterNativeAuthentication()
            throws Exception {

        MockHttpSession session = authenticateNative();

        mockMvc.perform(
                        get("/api/auth/session")
                                .session(session)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId")
                        .value(userId.toString()))
                .andExpect(jsonPath("$.email")
                        .value(email))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    @Test
    void rejectsAnonymousSessionDiscoveryWithGoogleEnabled()
            throws Exception {

        mockMvc.perform(get("/api/auth/session"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }
}