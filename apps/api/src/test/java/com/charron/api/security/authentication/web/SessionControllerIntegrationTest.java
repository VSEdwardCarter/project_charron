package com.charron.api.security.authentication.web;

import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
@Transactional
class SessionControllerIntegrationTest {

    private static final String SESSION_URL =
            "/api/auth/session";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID userId;

    private String email;

    private UsernamePasswordAuthenticationToken authenticationToken;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();
        email = userId + "@example.test";

        jdbcTemplate.update(
                """
                INSERT INTO users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?, 'ACTIVE',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                userId,
                email,
                "Session Test User"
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

    // ========================================================
    // Session authentication
    // ========================================================

    @Test
    void rejectsUnauthenticatedSessionDiscovery()
            throws Exception {

        mockMvc.perform(get(SESSION_URL))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void returnsAuthenticatedUserIdentity()
            throws Exception {

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCreateOrganization").value(false))
                .andExpect(jsonPath("$.userId").value(
                        userId.toString()
                ))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value(
                        "Session Test User"
                ))
                .andExpect(jsonPath("$.organizations").isArray())
                .andExpect(jsonPath("$.organizations.length()")
                        .value(0))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    @Test
    void rejectsAuthenticationWithoutCharronPrincipal()
            throws Exception {

        var invalidAuthentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        "unsupported-principal",
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_AUTHENTICATED_USER"
                                )
                        )
                );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        invalidAuthentication
                                ))
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsSuspendedUser()
            throws Exception {

        updateUserStatus("SUSPENDED");

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void rejectsDeactivatedUser()
            throws Exception {

        updateUserStatus("DEACTIVATED");

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }

    // ========================================================
    // Organization membership
    // ========================================================

    @Test
    void returnsActiveOrganizationMembership()
            throws Exception {

        UUID organizationId =
                createOrganization("Active Organization", "ACTIVE");

        createMembership(
                organizationId,
                "OWNER",
                "ACTIVE"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCreateOrganization").value(false))
                .andExpect(jsonPath("$.organizations.length()")
                        .value(1))
                .andExpect(jsonPath("$.organizations[0].id")
                        .value(organizationId.toString()))
                .andExpect(jsonPath("$.organizations[0].name")
                        .value("Active Organization"))
                .andExpect(jsonPath("$.organizations[0].role")
                        .value("OWNER"));
    }

    @Test
    void excludesOrganizationsWithoutMembership()
            throws Exception {

        createOrganization(
                "Unrelated Organization",
                "ACTIVE"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations.length()")
                        .value(0));
    }

    @Test
    void excludesSuspendedMembership()
            throws Exception {

        UUID organizationId =
                createOrganization("Restricted Organization", "ACTIVE");

        createMembership(
                organizationId,
                "OWNER",
                "SUSPENDED"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations.length()")
                        .value(0));
    }

    @Test
    void excludesRevokedMembership()
            throws Exception {

        UUID organizationId =
                createOrganization("Revoked Organization", "ACTIVE");

        createMembership(
                organizationId,
                "OWNER",
                "REVOKED"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations.length()")
                        .value(0));
    }

    @Test
    void excludesInactiveOrganization()
            throws Exception {

        UUID organizationId =
                createOrganization(
                        "Inactive Organization",
                        "SUSPENDED"
                );

        createMembership(
                organizationId,
                "OWNER",
                "ACTIVE"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations.length()")
                        .value(0));
    }

    @Test
    void sortsOrganizationsByName()
            throws Exception {

        UUID second =
                createOrganization("Zulu Logistics", "ACTIVE");

        UUID first =
                createOrganization("alpha Logistics", "ACTIVE");

        createMembership(second, "OWNER", "ACTIVE");
        createMembership(first, "VIEWER", "ACTIVE");

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations.length()")
                        .value(2))
                .andExpect(jsonPath("$.organizations[0].id")
                        .value(first.toString()))
                .andExpect(jsonPath("$.organizations[1].id")
                        .value(second.toString()));
    }

    // ========================================================
    // Effective permissions
    // ========================================================

    @Test
    void returnsAllOwnerPermissions()
            throws Exception {

        UUID organizationId =
                createOrganization("Owner Organization", "ACTIVE");

        createMembership(
                organizationId,
                "OWNER",
                "ACTIVE"
        );

        var result = mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations[0].permissions.length()")
                        .value(OrganizationPermission.values().length));

        for (OrganizationPermission permission :
                OrganizationPermission.values()) {

            result.andExpect(
                    jsonPath(
                            "$.organizations[0].permissions",
                            hasItem(permission.name())
                    )
            );
        }
    }

    @Test
    void returnsOnlyViewerPermission()
            throws Exception {

        UUID organizationId =
                createOrganization("Viewer Organization", "ACTIVE");

        createMembership(
                organizationId,
                "VIEWER",
                "ACTIVE"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations[0].role")
                        .value("VIEWER"))
                .andExpect(jsonPath("$.organizations[0].permissions.length()")
                        .value(1))
                .andExpect(jsonPath("$.organizations[0].permissions[0]")
                        .value("READ_OPERATIONAL_DATA"));
    }

    @Test
    void returnsOperatorPermissionsWithoutAdministrativeAccess()
            throws Exception {

        UUID organizationId =
                createOrganization("Operator Organization", "ACTIVE");

        createMembership(
                organizationId,
                "OPERATOR",
                "ACTIVE"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations[0].role")
                        .value("OPERATOR"))
                .andExpect(jsonPath("$.organizations[0].permissions.length()")
                        .value(8))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY"))
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("MANAGE_HANDLING_DURATION_PROFILES"))
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("MANAGE_TRAVEL_ESTIMATION_POLICY"))
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("READ_COMMERCIAL_DATA"))
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("MANAGE_COMMERCIAL_DATA"))
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_SHIPMENTS")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_LOCATIONS")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_MOVEMENTS")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("ISSUE_MANIFESTS")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("MANAGE_MEMBERS"))
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("TRANSFER_OWNERSHIP"))
                ));
    }

    @Test
    void returnsAdminPermissionsWithoutOwnerPrivileges()
            throws Exception {

        UUID organizationId =
                createOrganization("Admin Organization", "ACTIVE");

        createMembership(
                organizationId,
                "ADMIN",
                "ACTIVE"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations[0].role")
                        .value("ADMIN"))
                .andExpect(jsonPath("$.organizations[0].permissions.length()")
                        .value(16))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_HANDLING_DURATION_PROFILES")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_TRAVEL_ESTIMATION_POLICY")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("READ_COMMERCIAL_DATA")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_COMMERCIAL_DATA")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_SHIPMENTS")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_LOCATIONS")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        hasItem("MANAGE_MEMBERS")
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("TRANSFER_OWNERSHIP"))
                ))
                .andExpect(jsonPath(
                        "$.organizations[0].permissions",
                        not(hasItem("DEACTIVATE_ORGANIZATION"))
                ));
    }

    @Test
    void reflectsMembershipRoleChanges()
            throws Exception {

        UUID organizationId =
                createOrganization("Changing Organization", "ACTIVE");

        createMembership(
                organizationId,
                "OWNER",
                "ACTIVE"
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations[0].role")
                        .value("OWNER"));

        jdbcTemplate.update(
                """
                UPDATE organization_memberships
                SET role = 'VIEWER',
                    updated_at = CURRENT_TIMESTAMP
                WHERE organization_id = ?
                  AND user_id = ?
                """,
                organizationId,
                userId
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizations[0].role")
                        .value("VIEWER"))
                .andExpect(jsonPath("$.organizations[0].permissions.length()")
                        .value(1));
    }

    @Test
    void returnsOrganizationCreationAuthorization()
            throws Exception {

        issueCreationAuthorization();

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCreateOrganization")
                        .value(true))
                .andExpect(jsonPath("$.organizations.length()")
                        .value(0));
    }

    @Test
    void reflectsOrganizationCreationAuthorizationRevocation()
            throws Exception {

        UUID authorizationId =
                issueCreationAuthorization();

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCreateOrganization")
                        .value(true));

        jdbcTemplate.update("""
            UPDATE public.organization_creation_authorizations
            SET revoked_at = clock_timestamp()
            WHERE id = ?
            """,
                authorizationId
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCreateOrganization")
                        .value(false));
    }

    @Test
    void excludesExpiredOrganizationCreationAuthorization()
            throws Exception {

        UUID authorizationId =
                issueCreationAuthorization();

        jdbcTemplate.update("""
            UPDATE public.organization_creation_authorizations
            SET issued_at =
                    clock_timestamp() - INTERVAL '8 days',
                expires_at =
                    clock_timestamp() - INTERVAL '1 day'
            WHERE id = ?
            """,
                authorizationId
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCreateOrganization")
                        .value(false));
    }

    @Test
    void reflectsAuthorizationConsumptionAfterOrganizationCreation()
            throws Exception {

        issueCreationAuthorization();

        UUID organizationId = jdbcTemplate.queryForObject("""
            SELECT public.create_organization(
                ?,
                'Session Authorization Test',
                jsonb_build_object(
                    'legalName', 'Session Authorization Test LLC',
                    'businessStructure', 'LLC',
                    'countryCode', 'US'
                ),
                '[]'::JSONB
            )
            """,
                UUID.class,
                userId
        );

        mockMvc.perform(
                        get(SESSION_URL)
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCreateOrganization")
                        .value(false))
                .andExpect(jsonPath("$.organizations.length()")
                        .value(1))
                .andExpect(jsonPath("$.organizations[0].id")
                        .value(organizationId.toString()))
                .andExpect(jsonPath("$.organizations[0].role")
                        .value("OWNER"));
    }
    // ========================================================
    // Public authentication discovery endpoints
    // ========================================================

    @Test
    void returnsNativeAuthenticationProvider()
            throws Exception {

        mockMvc.perform(get("/api/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nativeAuthentication")
                        .value(true))
                .andExpect(jsonPath("$.google")
                        .value(false))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    @Test
    void returnsCsrfTokenBeforeAuthentication()
            throws Exception {

        mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.headerName")
                        .value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.parameterName")
                        .value("_csrf"))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    @Test
    void returnsCsrfTokenAfterAuthentication()
            throws Exception {

        mockMvc.perform(
                        get("/api/auth/csrf")
                                .with(authentication(
                                        authenticationToken
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.headerName")
                        .value("X-CSRF-TOKEN"))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    // ========================================================
    // Test fixture helpers
    // ========================================================

    private UUID createOrganization(
            String name,
            String status
    ) {

        UUID organizationId = UUID.randomUUID();

        jdbcTemplate.update(
                """
                INSERT INTO organizations (
                    id,
                    name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?,
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                organizationId,
                name,
                status
        );

        return organizationId;
    }

    private void createMembership(
            UUID organizationId,
            String role,
            String status
    ) {

        jdbcTemplate.update(
                """
                INSERT INTO organization_memberships (
                    id,
                    organization_id,
                    user_id,
                    role,
                    status,
                    joined_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?, ?, ?,
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                UUID.randomUUID(),
                organizationId,
                userId,
                role,
                status
        );
    }

    private void updateUserStatus(
            String status
    ) {

        jdbcTemplate.update(
                """
                UPDATE users
                SET status = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                status,
                userId
        );
    }

    private UUID issueCreationAuthorization() {

        UUID authorizationId = UUID.randomUUID();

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
                authorizationId,
                userId,
                userId
        );

        return authorizationId;
    }
}