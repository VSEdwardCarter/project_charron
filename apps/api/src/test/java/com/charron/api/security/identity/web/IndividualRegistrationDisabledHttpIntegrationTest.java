package com.charron.api.security.identity.web;

import com.charron.api.security.identity.application.UserRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
@Transactional
class IndividualRegistrationDisabledHttpIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Test
    void advertisesRegistrationAsDisabled()
            throws Exception {

        mockMvc.perform(
                        get("/api/auth/providers")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.nativeAuthentication"
                ).value(true))
                .andExpect(jsonPath(
                        "$.registrationEnabled"
                ).value(false));
    }

    @Test
    void rejectsRegistrationWhenDisabled()
            throws Exception {

        String identifier = UUID.randomUUID().toString();

        String email = identifier + "@example.test";

        String username = "user-" + identifier;

        String body = """
                {
                    "firstName": "First",
                    "lastName": "Last",
                    "email": "%s",
                    "username": "%s",
                    "password": "Registration-Test-Password",
                    "passwordConfirmation": "Registration-Test-Password"
                }
                """.formatted(email, username);

        mockMvc.perform(
                        post("/api/auth/register")
                                .with(csrf())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                )
                .andExpect(status().isUnauthorized());

        assertTrue(
                userRepository.findByEmail(email).isEmpty()
        );

        assertTrue(
                userRepository.findByUsername(username).isEmpty()
        );
    }

    @Test
    void rejectsRegistrationWithoutCsrfToken()
            throws Exception {

        mockMvc.perform(
                        post("/api/auth/register")
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("{}")
                )
                .andExpect(status().isForbidden());
    }
}