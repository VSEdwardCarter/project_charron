package com.charron.api.business.web;

import com.charron.api.business.application.OrganizationOnboardingRepository;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;

import jakarta.servlet.ServletException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.PermissionDeniedDataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
@Transactional
class OrganizationOnboardingHttpIntegrationTest {

    private static final String ONBOARDING_URL =
            "/api/business/onboarding";

    private static final String AUTHORIZATION_ERROR =
            "ORGANIZATION_CREATION_NOT_AUTHORIZED";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private OrganizationOnboardingRepository onboardingRepository;

    private UUID userId;

    private UsernamePasswordAuthenticationToken authenticationToken;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO public.users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?,
                    'ACTIVE',
                    clock_timestamp(),
                    clock_timestamp()
                )
                """,
                userId,
                userId + "@example.test",
                "Onboarding HTTP Test User"
        );

        authenticationToken =
                UsernamePasswordAuthenticationToken.authenticated(
                        new CharronNativePrincipal(userId),
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_AUTHENTICATED_USER"
                                )
                        )
                );
    }

    @Test
    void rejectsIndividualWithoutAuthorization()
            throws Exception {

        mockMvc.perform(onboardingRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code")
                        .value(AUTHORIZATION_ERROR))
                .andExpect(jsonPath("$.message").isNotEmpty());

        verifyNoInteractions(onboardingRepository);
    }

    @Test
    void rejectsAuthorizationConsumedBeforeDatabaseCreation()
            throws Exception {

        issueAuthorization();

        configureDatabaseFailure(
                "Organization creation authorization required"
        );

        mockMvc.perform(onboardingRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code")
                        .value(AUTHORIZATION_ERROR))
                .andExpect(jsonPath("$.message").isNotEmpty());

        verify(onboardingRepository).create(
                eq(userId),
                any(),
                any(),
                anyList()
        );
    }

    @Test
    void rejectsAuthorizationUnavailableAtDatabase()
            throws Exception {

        issueAuthorization();

        configureDatabaseFailure(
                "Organization creation authorization unavailable"
        );

        mockMvc.perform(onboardingRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code")
                        .value(AUTHORIZATION_ERROR));
    }

    @Test
    void rejectsAccountDeactivatedBeforeDatabaseCreation()
            throws Exception {

        issueAuthorization();

        configureDatabaseFailure(
                "Active user account required"
        );

        mockMvc.perform(onboardingRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code")
                        .value(AUTHORIZATION_ERROR));
    }

    @Test
    void doesNotConcealUnexpectedDatabasePermissionFailure() {

        issueAuthorization();

        PermissionDeniedDataAccessException databaseFailure =
                configureDatabaseFailure(
                        "permission denied for table organizations"
                );

        ServletException failure = assertThrows(
                ServletException.class,
                () -> mockMvc.perform(onboardingRequest())
        );

        assertSame(
                databaseFailure,
                failure.getCause()
        );
    }

    @Test
    void returnsCreatedForAuthorizedOnboarding()
            throws Exception {

        issueAuthorization();

        UUID organizationId = UUID.randomUUID();

        when(onboardingRepository.create(
                eq(userId),
                any(),
                any(),
                anyList()
        )).thenReturn(organizationId);

        mockMvc.perform(onboardingRequest())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizationId")
                        .value(organizationId.toString()));
    }

    // ========================================================
    // Test fixture helpers
    // ========================================================

    private void issueAuthorization() {

        jdbcTemplate.update("""
                INSERT INTO
                    public.organization_creation_authorizations (
                        id,
                        user_id,
                        issued_by,
                        issued_at,
                        expires_at
                    )
                VALUES (
                    ?, ?, ?,
                    clock_timestamp(),
                    clock_timestamp() + INTERVAL '7 days'
                )
                """,
                UUID.randomUUID(),
                userId,
                userId
        );
    }

    private PermissionDeniedDataAccessException
    configureDatabaseFailure(String message) {

        PermissionDeniedDataAccessException failure =
                new PermissionDeniedDataAccessException(
                        "Organization provisioning failed",
                        new SQLException(message, "42501")
                );

        when(onboardingRepository.create(
                eq(userId),
                any(),
                any(),
                anyList()
        )).thenThrow(failure);

        return failure;
    }

    private MockHttpServletRequestBuilder onboardingRequest() {

        return post(ONBOARDING_URL)
                .with(authentication(authenticationToken))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                            "organizationName": "HTTP Test Logistics",
                            "legalName": "HTTP Test Logistics LLC",
                            "businessStructure": "LLC",
                            "countryCode": "US",
                            "registrations": []
                        }
                        """);
    }
}