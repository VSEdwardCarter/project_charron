package com.charron.api.security.identity.web;

import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.authentication.application.PasswordCredentialRepository;
import com.charron.api.security.organization.application.OrganizationMembershipRepository;

import com.charron.api.support.OrganizationTestFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "charron.auth.registration-enabled=true"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
class IndividualRegistrationHttpIntegrationTest {

    private static final String PASSWORD =
            "Registration-Integration-Test-Password";

    private static final AtomicInteger SOURCE_SEQUENCE =
            new AtomicInteger();

    @Autowired
    private MockMvc mockMvc;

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

    private String email;

    private String username;

    private String sourceAddress;

    @BeforeEach
    void setUp() {

        String identifier = UUID.randomUUID().toString();

        email = identifier + "@example.test";

        username = "user-" + identifier;

        sourceAddress =
                "192.0.2." + SOURCE_SEQUENCE.incrementAndGet();
    }

    @AfterEach
    void tearDown() {

        if (email == null) {
            return;
        }

        userRepository.findByEmail(email)
                .ifPresent(user ->
                        OrganizationTestFixture.deleteUserFixture(
                                jdbcTemplate,
                                user.id(),
                                email
                        )
                );
    }

    @Test
    void advertisesRegistrationAsEnabled()
            throws Exception {

        mockMvc.perform(
                        get("/api/auth/providers")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.registrationEnabled"
                ).value(true));
    }

    @Test
    void registersIndividualAccount()
            throws Exception {

        mockMvc.perform(
                        registrationRequest(validBody())
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").isNotEmpty())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        User user = registeredUser();

        assertEquals(email, user.email());
        assertEquals(username, user.username());
        assertEquals("First", user.firstName());
        assertEquals("Last", user.lastName());

        assertTrue(user.isActive());
        assertFalse(user.isEmailVerified());

        var credential = credentialRepository
                .findByUserId(user.id())
                .orElseThrow();

        assertTrue(
                passwordEncoder.matches(
                        PASSWORD,
                        credential.passwordHash()
                )
        );

        assertTrue(
                membershipRepository
                        .findByUserId(user.id())
                        .isEmpty()
        );
    }

    @Test
    void registrationDoesNotAuthenticateUser()
            throws Exception {

        MvcResult result = mockMvc.perform(
                        registrationRequest(validBody())
                )
                .andExpect(status().isCreated())
                .andReturn();

        MockHttpSession session =
                (MockHttpSession) result.getRequest()
                        .getSession(false);

        if (session != null) {

            assertNull(
                    session.getAttribute(
                            HttpSessionSecurityContextRepository
                                    .SPRING_SECURITY_CONTEXT_KEY
                    )
            );
        }
    }

    @Test
    void registeredIndividualCanAuthenticateByUsername()
            throws Exception {

        mockMvc.perform(
                        registrationRequest(validBody())
                )
                .andExpect(status().isCreated());

        MvcResult login = mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .with(request -> {

                                    request.setRemoteAddr(
                                            sourceAddress
                                    );

                                    return request;
                                })
                                .param("username", username)
                                .param("password", PASSWORD)
                )
                .andExpect(status().isOk())
                .andReturn();

        MockHttpSession session =
                (MockHttpSession) login.getRequest()
                        .getSession(false);

        assertNotNull(session);

        mockMvc.perform(
                        get("/api/auth/session")
                                .session(session)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.userId"
                ).value(registeredUser().id().toString()))
                .andExpect(jsonPath(
                        "$.canCreateOrganization"
                ).value(false))
                .andExpect(jsonPath(
                        "$.organizations"
                ).isEmpty());
    }

    @Test
    void rejectsRegistrationWithoutCsrfToken()
            throws Exception {

        mockMvc.perform(
                        post("/api/auth/register")
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validBody())
                )
                .andExpect(status().isForbidden());

        assertAccountDoesNotExist();
    }

    @Test
    void rejectsRegistrationWithInvalidCsrfToken()
            throws Exception {

        mockMvc.perform(
                        post("/api/auth/register")
                                .with(csrf().useInvalidToken())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validBody())
                )
                .andExpect(status().isForbidden());

        assertAccountDoesNotExist();
    }

    @Test
    void rejectsInvalidRegistrationInformation()
            throws Exception {

        mockMvc.perform(
                        registrationRequest(
                                body(
                                        email,
                                        username,
                                        "short",
                                        "short"
                                )
                        )
                )
                .andExpect(status().isBadRequest());

        assertAccountDoesNotExist();
    }

    @Test
    void rejectsMismatchedPasswords()
            throws Exception {

        mockMvc.perform(
                        registrationRequest(
                                body(
                                        email,
                                        username,
                                        PASSWORD,
                                        PASSWORD + "!"
                                )
                        )
                )
                .andExpect(status().isBadRequest());

        assertAccountDoesNotExist();
    }

    @Test
    void rejectsUnsupportedContentType()
            throws Exception {

        mockMvc.perform(
                        post("/api/auth/register")
                                .with(csrf())
                                .with(request -> {

                                    request.setRemoteAddr(
                                            sourceAddress
                                    );

                                    return request;
                                })
                                .contentType(MediaType.TEXT_PLAIN)
                                .content(validBody())
                )
                .andExpect(
                        status().isUnsupportedMediaType()
                );

        assertAccountDoesNotExist();
    }

    @Test
    void rejectsMalformedJson()
            throws Exception {

        mockMvc.perform(
                        registrationRequest("{invalid-json")
                )
                .andExpect(status().isBadRequest());

        assertAccountDoesNotExist();
    }

    @Test
    void rejectsDuplicateEmail()
            throws Exception {

        mockMvc.perform(
                        registrationRequest(validBody())
                )
                .andExpect(status().isCreated());

        mockMvc.perform(
                        registrationRequest(
                                body(
                                        email,
                                        "other-" + UUID.randomUUID(),
                                        PASSWORD,
                                        PASSWORD
                                )
                        )
                )
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsDuplicateUsername()
            throws Exception {

        mockMvc.perform(
                        registrationRequest(validBody())
                )
                .andExpect(status().isCreated());

        mockMvc.perform(
                        registrationRequest(
                                body(
                                        UUID.randomUUID()
                                                + "@example.test",
                                        username,
                                        PASSWORD,
                                        PASSWORD
                                )
                        )
                )
                .andExpect(status().isConflict());
    }

    @Test
    void throttlesRepeatedRegistrationRequests()
            throws Exception {

        String invalidBody = body(
                email,
                username,
                "short",
                "short"
        );

        for (int i = 0; i < 5; i++) {

            mockMvc.perform(
                            registrationRequest(invalidBody)
                    )
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(
                        registrationRequest(validBody())
                )
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(jsonPath(
                        "$.message"
                ).isNotEmpty());

        assertAccountDoesNotExist();
    }

    @Test
    void throttledSourceDoesNotBlockDifferentSource()
            throws Exception {

        String invalidBody = body(
                email,
                username,
                "short",
                "short"
        );

        for (int i = 0; i < 5; i++) {

            mockMvc.perform(
                            registrationRequest(invalidBody)
                    )
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(
                        registrationRequest(validBody())
                )
                .andExpect(status().isTooManyRequests());

        sourceAddress = "198.51.100.10";

        mockMvc.perform(
                        registrationRequest(validBody())
                )
                .andExpect(status().isCreated());
    }

    private MockHttpServletRequestBuilder registrationRequest(
            String body
    ) {

        return post("/api/auth/register")
                .with(csrf())
                .with(request -> {

                    request.setRemoteAddr(sourceAddress);

                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private String validBody() {

        return body(
                email,
                username,
                PASSWORD,
                PASSWORD
        );
    }

    private String body(
            String email,
            String username,
            String password,
            String passwordConfirmation
    ) {

        return """
                {
                    "firstName": "First",
                    "lastName": "Last",
                    "email": "%s",
                    "username": "%s",
                    "password": "%s",
                    "passwordConfirmation": "%s"
                }
                """.formatted(
                email,
                username,
                password,
                passwordConfirmation
        );
    }

    private User registeredUser() {

        return userRepository.findByEmail(email)
                .orElseThrow();
    }

    private void assertAccountDoesNotExist() {

        assertTrue(
                userRepository.findByEmail(email).isEmpty()
        );

        assertTrue(
                userRepository.findByUsername(username).isEmpty()
        );
    }
}