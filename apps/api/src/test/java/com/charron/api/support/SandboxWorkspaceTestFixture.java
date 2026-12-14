package com.charron.api.support;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.sandbox.domain.SandboxAuthorizationContext;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

public final class SandboxWorkspaceTestFixture
        implements AutoCloseable {

    private static final String DATABASE =
            "charron_test_sandbox";

    private static final String LIFECYCLE_USER =
            "charron_test_sandbox_lifecycle";

    private final JdbcTemplate lifecycleJdbc;

    private final UUID sessionId;
    private final UUID userId;
    private final UUID organizationId;
    private final UUID membershipId;

    private final OffsetDateTime expiresAt;

    private JdbcTemplate persistentAdmin;
    private JdbcTemplate persistentRuntime;
    private JdbcTemplate persistentLifecycle;

    private UUID authenticatedUserId;
    private UUID authenticationBinding;

    private boolean terminated;

    private SandboxWorkspaceTestFixture(
            JdbcTemplate lifecycleJdbc,
            UUID sessionId,
            UUID userId,
            UUID organizationId,
            UUID membershipId,
            OffsetDateTime expiresAt
    ) {

        this.lifecycleJdbc = lifecycleJdbc;
        this.sessionId = sessionId;
        this.userId = userId;
        this.organizationId = organizationId;
        this.membershipId = membershipId;
        this.expiresAt = expiresAt;
    }

    // ========================================================
    // Independent sandbox database fixture
    // ========================================================

    public static SandboxWorkspaceTestFixture provision() {

        JdbcTemplate lifecycle = testConnection(
                DATABASE,
                LIFECYCLE_USER,
                "charron_test_sandbox_lifecycle_only"
        );

        SandboxWorkspaceTestFixture fixture =
                new SandboxWorkspaceTestFixture(
                        lifecycle,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        independentExpiration()
                );

        try {

            fixture.provisionWorkspace();

            return fixture;

        } catch (RuntimeException | AssertionError failure) {

            try {

                fixture.close();

            } catch (RuntimeException | AssertionError cleanupFailure) {

                failure.addSuppressed(cleanupFailure);
            }

            throw failure;
        }
    }

    private static OffsetDateTime independentExpiration() {

        OffsetDateTime now =
                OffsetDateTime.now(ZoneOffset.UTC);

        OffsetDateTime midnight =
                now.toLocalDate()
                        .plusDays(1)
                        .atStartOfDay()
                        .atOffset(ZoneOffset.UTC);

        OffsetDateTime requested =
                now.plusMinutes(10);

        return requested.isBefore(midnight)
                ? requested
                : midnight;
    }

    // ========================================================
    // Integrated persistent entitlement fixture
    // ========================================================

    public static SandboxWorkspaceTestFixture provisionAuthorized() {

        assertTrue(
                TenantContextHolder.current().isEmpty(),
                "Provisioning requires a context-free boundary"
        );

        JdbcTemplate admin = testConnection(
                "charron_test",
                "charron_test",
                "charron_test_only"
        );

        JdbcTemplate runtime = testConnection(
                "charron_test",
                "charron_test_runtime",
                "charron_test_runtime_only"
        );

        JdbcTemplate persistentLifecycle = testConnection(
                "charron_test",
                "charron_test_lifecycle",
                "charron_test_lifecycle_only"
        );

        JdbcTemplate sandboxLifecycle = testConnection(
                DATABASE,
                LIFECYCLE_USER,
                "charron_test_sandbox_lifecycle_only"
        );

        UUID authenticatedUserId =
                UUID.randomUUID();

        SandboxWorkspaceTestFixture fixture = null;

        try {

            admin.update("""
                    INSERT INTO public.users (
                        id,
                        email,
                        display_name,
                        status,
                        created_at,
                        updated_at
                    )
                    VALUES (
                        ?, ?, 'Sandbox Entitlement Test',
                        'ACTIVE',
                        clock_timestamp(),
                        clock_timestamp()
                    )
                    """,
                    authenticatedUserId,
                    authenticatedUserId + "@example.test"
            );

            UUID binding = runtime.queryForObject("""
                    SELECT public.create_authentication_session(?)
                    """,
                    UUID.class,
                    authenticatedUserId
            );

            assertNotNull(binding);

            fixture = runtime.queryForObject("""
                    SELECT
                        id,
                        synthetic_user_id,
                        synthetic_organization_id,
                        synthetic_membership_id,
                        expires_at
                    FROM public.reserve_sandbox_session(?, ?)
                    """,
                    (rs, rowNumber) ->
                            new SandboxWorkspaceTestFixture(
                                    sandboxLifecycle,
                                    rs.getObject(
                                            "id",
                                            UUID.class
                                    ),
                                    rs.getObject(
                                            "synthetic_user_id",
                                            UUID.class
                                    ),
                                    rs.getObject(
                                            "synthetic_organization_id",
                                            UUID.class
                                    ),
                                    rs.getObject(
                                            "synthetic_membership_id",
                                            UUID.class
                                    ),
                                    rs.getObject(
                                            "expires_at",
                                            OffsetDateTime.class
                                    )
                            ),
                    authenticatedUserId,
                    binding
            );

            assertNotNull(fixture);

            fixture.persistentAdmin = admin;
            fixture.persistentRuntime = runtime;
            fixture.persistentLifecycle = persistentLifecycle;

            fixture.authenticatedUserId = authenticatedUserId;
            fixture.authenticationBinding = binding;

            fixture.provisionWorkspace();

            assertEquals(
                    Boolean.TRUE,
                    persistentLifecycle.queryForObject("""
                            SELECT public.activate_sandbox_session(?)
                            """,
                            Boolean.class,
                            fixture.sessionId
                    )
            );

            return fixture;

        } catch (RuntimeException | AssertionError failure) {

            try {

                if (fixture != null) {

                    fixture.close();

                } else {

                    OrganizationTestFixture.deleteUserFixture(
                            admin,
                            authenticatedUserId
                    );
                }

            } catch (RuntimeException | AssertionError cleanupFailure) {

                failure.addSuppressed(cleanupFailure);
            }

            throw failure;
        }
    }

    // ========================================================
    // Physical workspace provisioning
    // ========================================================

    private void provisionWorkspace() {

        UUID provisionedSessionId =
                lifecycleJdbc.queryForObject("""
                        SELECT public.provision_sandbox_workspace(
                            CAST(? AS UUID),
                            CAST(? AS UUID),
                            CAST(? AS UUID),
                            CAST(? AS UUID),
                            CAST(? AS TIMESTAMPTZ)
                        )
                        """,
                        UUID.class,
                        sessionId,
                        userId,
                        organizationId,
                        membershipId,
                        expiresAt
                );

        assertEquals(
                sessionId,
                provisionedSessionId,
                "Workspace provisioning returned an unexpected identity"
        );
    }

    // ========================================================
    // Context and identity
    // ========================================================

    public TenantContext context() {

        if (terminated) {

            throw new IllegalStateException(
                    "Sandbox workspace has been terminated"
            );
        }

        return new TenantContext(
                userId,
                organizationId,
                membershipId,
                OrganizationRole.OPERATOR,
                Set.of(),
                ExecutionMode.SANDBOX
        );
    }

    public SandboxAuthorizationContext authorization() {

        if (authenticatedUserId == null
                || authenticationBinding == null) {

            throw new IllegalStateException(
                    "Fixture has no persistent entitlement"
            );
        }

        return new SandboxAuthorizationContext(
                new AuthenticationSessionIdentity(
                        authenticatedUserId,
                        authenticationBinding
                ),
                sessionId,
                userId,
                organizationId,
                membershipId
        );
    }

    public void establishContext() {

        TenantContextHolder.establish(
                context(),
                authorization()
        );
    }

    public UUID sessionId() {
        return sessionId;
    }

    public UUID userId() {
        return userId;
    }

    public UUID organizationId() {
        return organizationId;
    }

    public UUID membershipId() {
        return membershipId;
    }

    public OffsetDateTime expiresAt() {
        return expiresAt;
    }

    // ========================================================
    // Controlled expiration
    // ========================================================

    public void expire() {

        if (terminated) {

            throw new IllegalStateException(
                    "Cannot expire a terminated workspace"
            );
        }

        JdbcTemplate admin = testConnection(
                DATABASE,
                "charron_test",
                "charron_test_only"
        );

        assertEquals(
                1,
                admin.update("""
                        UPDATE public.sandbox_workspaces
                        SET created_at =
                                statement_timestamp()
                                - INTERVAL '20 minutes',
                            expires_at =
                                statement_timestamp()
                                - INTERVAL '10 minutes'
                        WHERE session_id = ?
                          AND synthetic_user_id = ?
                          AND synthetic_organization_id = ?
                          AND synthetic_membership_id = ?
                        """,
                        sessionId,
                        userId,
                        organizationId,
                        membershipId
                )
        );

        assertEquals(
                Boolean.TRUE,
                admin.queryForObject("""
                        SELECT expires_at <= clock_timestamp()
                        FROM public.sandbox_workspaces
                        WHERE session_id = ?
                        """,
                        Boolean.class,
                        sessionId
                )
        );
    }

    // ========================================================
    // Coordinated fixture cleanup
    // ========================================================

    @Override
    public void close() {

        if (terminated) {
            return;
        }

        if (persistentLifecycle != null) {

            assertEquals(
                    Boolean.TRUE,
                    persistentLifecycle.queryForObject("""
                            SELECT public.force_sandbox_termination(?)
                            """,
                            Boolean.class,
                            sessionId
                    )
            );
        }

        Boolean result = lifecycleJdbc.queryForObject("""
                SELECT public.terminate_sandbox_workspace(
                    CAST(? AS UUID),
                    CAST(? AS UUID)
                )
                """,
                Boolean.class,
                sessionId,
                organizationId
        );

        assertEquals(
                Boolean.TRUE,
                result,
                "Sandbox workspace termination failed"
        );

        if (persistentLifecycle != null) {

            assertEquals(
                    Boolean.TRUE,
                    persistentLifecycle.queryForObject("""
                            SELECT public.confirm_sandbox_termination(?)
                            """,
                            Boolean.class,
                            sessionId
                    )
            );

            assertEquals(
                    Boolean.TRUE,
                    persistentRuntime.queryForObject("""
                            SELECT public.invalidate_authentication_session(
                                ?, ?, CAST(? AS VARCHAR)
                            )
                            """,
                            Boolean.class,
                            authenticatedUserId,
                            authenticationBinding,
                            "ADMINISTRATIVE"
                    )
            );

            assertEquals(
                    1,
                    persistentAdmin.update("""
                            DELETE FROM public.sandbox_sessions
                            WHERE id = ?
                              AND user_id = ?
                              AND status = 'TERMINATED'
                            """,
                            sessionId,
                            authenticatedUserId
                    )
            );

            OrganizationTestFixture.deleteUserFixture(
                    persistentAdmin,
                    authenticatedUserId
            );
        }

        terminated = true;
    }

    // ========================================================
    // Restricted test database connections
    // ========================================================

    private static JdbcTemplate testConnection(
            String database,
            String username,
            String password
    ) {

        assertTrue(
                Set.of("charron_test", DATABASE)
                        .contains(database)
        );

        DriverManagerDataSource source =
                new DriverManagerDataSource();

        source.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/"
                        + database
                        + "?connectTimeout=5&socketTimeout=30"
        );

        source.setUsername(username);
        source.setPassword(password);

        JdbcTemplate jdbc = new JdbcTemplate(source);

        assertEquals(
                database,
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                username,
                jdbc.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        return jdbc;
    }
}