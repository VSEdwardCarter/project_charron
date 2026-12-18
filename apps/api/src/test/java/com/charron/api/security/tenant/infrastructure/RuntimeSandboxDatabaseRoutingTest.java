package com.charron.api.security.tenant.infrastructure;

import com.charron.api.support.SandboxWorkspaceTestFixture;
import com.charron.api.support.OrganizationTestFixture;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import org.flywaydb.core.Flyway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test",
        "sandbox-test"
})
class RuntimeSandboxDatabaseRoutingTest {

    private static final String PERSISTENT_DATABASE =
            "charron_test";

    private static final String SANDBOX_DATABASE =
            "charron_test_sandbox";

    private static final String SANDBOX_RUNTIME_USER =
            "charron_test_sandbox_runtime";

    private static final String RUNTIME_USER =
            "charron_test_runtime";

    @Autowired
    @Qualifier("persistentJdbcTemplate")
    private JdbcTemplate persistentJdbc;

    @Autowired
    @Qualifier("operationalJdbcTemplate")
    private JdbcTemplate operationalJdbc;

    @Autowired
    @Qualifier("transactionManager")
    private PlatformTransactionManager transactionManager;

    @Autowired
    private Flyway flyway;

    private TenantContext organizationContext;

    private TenantContext sandboxContext;

    private SandboxWorkspaceTestFixture sandboxWorkspace;

    @BeforeEach
    void setUp() {

        assertTrue(TenantContextHolder.current().isEmpty());

        assertInstanceOf(
                ExecutionModeTransactionManager.class,
                transactionManager
        );

        assertInstanceOf(
                ExecutionModeJdbcTemplate.class,
                operationalJdbc
        );

        organizationContext =
                createContext(ExecutionMode.ORGANIZATION);

        sandboxWorkspace =
                SandboxWorkspaceTestFixture.provisionAuthorized();

        sandboxContext = sandboxWorkspace.context();
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (sandboxWorkspace != null) {

            sandboxWorkspace.close();
        }
    }

    // ========================================================
    // Physical database routing
    // ========================================================

    @Test
    void routesContextFreeTransactionsToPersistentDatabase() {

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    PERSISTENT_DATABASE,
                    databaseName(operationalJdbc)
            );

            assertEquals(
                    RUNTIME_USER,
                    databaseUser(operationalJdbc)
            );
        });
    }

    @Test
    void routesOrganizationTransactionsToPersistentDatabase() {

        TenantContextHolder.establish(organizationContext);

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    PERSISTENT_DATABASE,
                    databaseName(operationalJdbc)
            );

            assertEquals(
                    PERSISTENT_DATABASE,
                    databaseName(persistentJdbc)
            );

            assertEquals(
                    RUNTIME_USER,
                    databaseUser(operationalJdbc)
            );

            assertDatabaseContext(
                    operationalJdbc,
                    organizationContext
            );
        });
    }

    @Test
    void routesSandboxTransactionsToSeparateDatabase() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );

            assertEquals(
                    SANDBOX_RUNTIME_USER,
                    databaseUser(operationalJdbc)
            );

            assertDatabaseContext(
                    operationalJdbc,
                    sandboxContext
            );
        });
    }

    // ========================================================
    // Transaction-bound connection reuse
    // ========================================================

    @Test
    void organizationTemplatesShareTransactionConnection() {

        TenantContextHolder.establish(organizationContext);

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    backendPid(persistentJdbc),
                    backendPid(operationalJdbc)
            );

            assertDatabaseContext(
                    persistentJdbc,
                    organizationContext
            );

            assertDatabaseContext(
                    operationalJdbc,
                    organizationContext
            );
        });
    }

    @Test
    void sandboxRequiredPropagationReusesConnection() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(outer -> {

            Integer originalPid =
                    backendPid(operationalJdbc);

            transaction().executeWithoutResult(inner -> {

                assertFalse(inner.isNewTransaction());

                assertEquals(
                        originalPid,
                        backendPid(operationalJdbc)
                );

                assertEquals(
                        SANDBOX_DATABASE,
                        databaseName(operationalJdbc)
                );
            });

            assertEquals(
                    originalPid,
                    backendPid(operationalJdbc)
            );
        });
    }

    @Test
    void sandboxRequiresNewPreservesOuterTransaction() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        TransactionTemplate requiresNew = transaction();

        requiresNew.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        transaction().executeWithoutResult(outer -> {

            Integer outerPid =
                    backendPid(operationalJdbc);

            requiresNew.executeWithoutResult(inner -> {

                assertTrue(inner.isNewTransaction());

                assertNotEquals(
                        outerPid,
                        backendPid(operationalJdbc)
                );

                assertEquals(
                        SANDBOX_DATABASE,
                        databaseName(operationalJdbc)
                );

                assertDatabaseContext(
                        operationalJdbc,
                        sandboxContext
                );
            });

            assertEquals(
                    outerPid,
                    backendPid(operationalJdbc)
            );
        });
    }

    @Test
    void sandboxReadOnlyTransactionPreservesReadOnlyMode() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        TransactionTemplate readOnly = transaction();

        readOnly.setReadOnly(true);

        readOnly.executeWithoutResult(status -> {

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );

            assertEquals(
                    "on",
                    operationalJdbc.queryForObject(
                            "SHOW transaction_read_only",
                            String.class
                    )
            );
        });
    }

    // ========================================================
    // Persistence boundary enforcement
    // ========================================================

    @Test
    void rejectsPersistentAccessDuringSandboxTransaction() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(status -> {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> databaseName(persistentJdbc)
            );

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );
        });
    }

    @Test
    void rejectsSandboxAccessWithoutTransaction() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        assertThrows(
                IllegalTransactionStateException.class,
                () -> databaseName(operationalJdbc)
        );
    }

    @Test
    void rejectsOrganizationSwitchDuringSandboxTransaction() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(status -> {

            TenantContextHolder.clear();

            TenantContextHolder.establish(
                    organizationContext
            );

            try {

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> databaseName(operationalJdbc)
                );

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> databaseName(persistentJdbc)
                );

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> transaction().executeWithoutResult(
                                inner -> fail(
                                        "Cross-database transaction must not execute"
                                )
                        )
                );

            } finally {

                TenantContextHolder.clear();

                TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());
            }

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );
        });
    }

    @Test
    void rejectsSandboxSwitchDuringOrganizationTransaction() {

        TenantContextHolder.establish(organizationContext);

        transaction().executeWithoutResult(status -> {

            TenantContextHolder.clear();

            TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

            try {

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> databaseName(operationalJdbc)
                );

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> transaction().executeWithoutResult(
                                inner -> fail(
                                        "Sandbox transaction must not execute"
                                )
                        )
                );

            } finally {

                TenantContextHolder.clear();

                TenantContextHolder.establish(
                        organizationContext
                );
            }

            assertEquals(
                    PERSISTENT_DATABASE,
                    databaseName(operationalJdbc)
            );
        });
    }

    @Test
    void rejectsPersistentAccessAfterSandboxContextCleared() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(status -> {

            TenantContextHolder.clear();

            try {

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> databaseName(persistentJdbc)
                );

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> databaseName(operationalJdbc)
                );

            } finally {

                TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());
            }
        });
    }

    // ========================================================
    // Transaction completion and recovery
    // ========================================================

    @Test
    void permitsOrganizationTransactionAfterSandboxCommit() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );
        });

        assertOrganizationRecovery();
    }

    @Test
    void permitsOrganizationTransactionAfterSandboxRollback() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );

            status.setRollbackOnly();
        });

        assertOrganizationRecovery();
    }

    @Test
    void permitsOrganizationTransactionAfterSandboxException() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        assertThrows(
                IllegalArgumentException.class,
                () -> transaction().executeWithoutResult(status -> {

                    assertEquals(
                            SANDBOX_DATABASE,
                            databaseName(operationalJdbc)
                    );

                    throw new IllegalArgumentException(
                            "Intentional sandbox transaction failure"
                    );
                })
        );

        assertOrganizationRecovery();
    }

    // ========================================================
    // Actual transactional writes
    // ========================================================

    @Test
    void sandboxCommitPersistsTransactionalWrite() {

        UUID cargoId = UUID.randomUUID();

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(outer -> {

            TransactionTemplate nested = transaction();

            nested.setPropagationBehavior(
                    TransactionDefinition.PROPAGATION_NESTED
            );

            nested.executeWithoutResult(inner -> {

                assertTrue(inner.hasSavepoint());

                insertSandboxCargo(
                        cargoId,
                        "Sandbox Commit Probe"
                );
            });

            assertEquals(
                    "Sandbox Commit Probe",
                    cargoName(cargoId)
            );

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );
        });

        // Verify persistence in a separate transaction.

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    "Sandbox Commit Probe",
                    cargoName(cargoId)
            );
        });

        assertOrganizationRecovery();

        // The committed sandbox record must not exist
        // in the persistent database.

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    0,
                    cargoCount(cargoId)
            );
        });
    }

    @Test
    void sandboxNestedRollbackRevertsTransactionalWrite() {

        UUID cargoId = UUID.randomUUID();

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(outer -> {

            insertSandboxCargo(
                    cargoId,
                    "Original Cargo"
            );

            TransactionTemplate nested = transaction();

            nested.setPropagationBehavior(
                    TransactionDefinition.PROPAGATION_NESTED
            );

            nested.executeWithoutResult(inner -> {

                assertTrue(inner.hasSavepoint());

                assertEquals(
                        1,
                        operationalJdbc.update("""
                                UPDATE public.cargo
                                SET name = ?
                                WHERE id = ?
                                """,
                                "Modified Cargo",
                                cargoId
                        )
                );

                assertEquals(
                        "Modified Cargo",
                        cargoName(cargoId)
                );

                inner.setRollbackOnly();
            });

            assertEquals(
                    "Original Cargo",
                    cargoName(cargoId)
            );
        });

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    "Original Cargo",
                    cargoName(cargoId)
            );
        });

        assertOrganizationRecovery();
    }

    @Test
    void sandboxRollbackDiscardsTransactionalWrite() {

        UUID cargoId = UUID.randomUUID();

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        transaction().executeWithoutResult(status -> {

            insertSandboxCargo(
                    cargoId,
                    "Sandbox Rollback Probe"
            );

            assertEquals(1, cargoCount(cargoId));

            status.setRollbackOnly();
        });

        transaction().executeWithoutResult(status -> {

            assertEquals(0, cargoCount(cargoId));
        });

        assertOrganizationRecovery();
    }

    private void insertSandboxCargo(
            UUID cargoId,
            String name
    ) {

        assertEquals(
                1,
                operationalJdbc.update("""
                        INSERT INTO public.cargo (
                            id,
                            name,
                            organization_id
                        )
                        VALUES (?, ?, ?)
                        """,
                        cargoId,
                        name,
                        sandboxContext.organizationId()
                )
        );
    }

    private String cargoName(UUID cargoId) {

        return operationalJdbc.queryForObject("""
                SELECT name
                FROM public.cargo
                WHERE id = ?
                """,
                String.class,
                cargoId
        );
    }

    private int cargoCount(UUID cargoId) {

        return operationalJdbc.queryForObject("""
                SELECT COUNT(*)::integer
                FROM public.cargo
                WHERE id = ?
                """,
                Integer.class,
                cargoId
        );
    }

    // ========================================================
    // Sandbox authorization enforcement
    // ========================================================

    @Test
    void rejectsUnprovisionedSandboxWorkspace() {

        assertSandboxAdmissionDenied(
                createContext(ExecutionMode.SANDBOX)
        );
    }

    @Test
    void rejectsIncorrectSandboxUser() {

        assertSandboxAdmissionDenied(
                new TenantContext(
                        UUID.randomUUID(),
                        sandboxContext.organizationId(),
                        sandboxContext.membershipId(),
                        OrganizationRole.OPERATOR,
                        Set.of(),
                        ExecutionMode.SANDBOX
                )
        );
    }

    @Test
    void rejectsIncorrectSandboxOrganization() {

        assertSandboxAdmissionDenied(
                new TenantContext(
                        sandboxContext.userId(),
                        UUID.randomUUID(),
                        sandboxContext.membershipId(),
                        OrganizationRole.OPERATOR,
                        Set.of(),
                        ExecutionMode.SANDBOX
                )
        );
    }

    @Test
    void rejectsIncorrectSandboxMembership() {

        assertSandboxAdmissionDenied(
                new TenantContext(
                        sandboxContext.userId(),
                        sandboxContext.organizationId(),
                        UUID.randomUUID(),
                        OrganizationRole.OPERATOR,
                        Set.of(),
                        ExecutionMode.SANDBOX
                )
        );
    }

    @Test
    void rejectsExpiredSandboxWorkspaceBeforeCleanup() {

        UUID cargoId = UUID.randomUUID();

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        // Confirm that the workspace is initially authorized.

        transaction().executeWithoutResult(status -> {

            insertSandboxCargo(
                    cargoId,
                    "Expiration Test Cargo"
            );

            assertEquals(1, cargoCount(cargoId));
        });

        TenantContextHolder.clear();

        // Expire the workspace without terminating it.

        sandboxWorkspace.expire();

        // Admission must fail independently of cleanup.

        assertSandboxAdmissionDenied(sandboxContext);
    }

    @Test
    void sandboxTerminationRemovesHandlingProfilesAndPreservesPersistentData() {

        JdbcTemplate sandboxAdmin =
                handlingProfileTestAdmin(SANDBOX_DATABASE);

        JdbcTemplate persistentAdmin =
                handlingProfileTestAdmin(PERSISTENT_DATABASE);

        UUID persistentOrganizationId =
                OrganizationTestFixture.create(persistentAdmin);

        UUID sandboxOrganizationId =
                sandboxContext.organizationId();

        UUID sandboxLocationId = UUID.randomUUID();

        UUID defaultProfileId = UUID.randomUUID();

        UUID locationProfileId = UUID.randomUUID();

        try {

            // Deliberately reuse the default profile identifier
            // in both physical databases.

            assertEquals(

                    1,

                    persistentAdmin.update("""

                            INSERT INTO public.handling_duration_profiles (
                                id,
                                organization_id,
                                loading_minimum_seconds,
                                loading_maximum_seconds
                            )
                            VALUES (?, ?, 2400, 3600)

                            """,

                            defaultProfileId,

                            persistentOrganizationId
                    )
            );

            TenantContextHolder.establish(

                    sandboxContext,

                    sandboxWorkspace.authorization()
            );

            try {

                transaction().executeWithoutResult(status -> {

                    assertEquals(

                            SANDBOX_DATABASE,

                            databaseName(operationalJdbc)
                    );

                    assertEquals(

                            SANDBOX_RUNTIME_USER,

                            databaseUser(operationalJdbc)
                    );

                    // Create the location through the actual
                    // restricted sandbox runtime.

                    assertEquals(

                            1,

                            operationalJdbc.update("""

                                    INSERT INTO public.operational_locations (
                                        id,
                                        organization_id,
                                        name,
                                        location_type,
                                        country_code,
                                        latitude,
                                        longitude,
                                        coordinate_source
                                    )
                                    VALUES (
                                        ?, ?,
                                        'Handling Profile Test Location',
                                        'WAREHOUSE',
                                        'US',
                                        39.7,
                                        -104.9,
                                        'USER_PROVIDED'
                                    )

                                    """,

                                    sandboxLocationId,

                                    sandboxOrganizationId
                            )
                    );

                    // Organization-wide sandbox profile.

                    assertEquals(

                            1,

                            operationalJdbc.update("""

                                    INSERT INTO
                                        public.handling_duration_profiles (
                                            id,
                                            organization_id,
                                            loading_minimum_seconds,
                                            loading_maximum_seconds
                                        )
                                    VALUES (?, ?, 1200, 1800)

                                    """,

                                    defaultProfileId,

                                    sandboxOrganizationId
                            )
                    );

                    // Location-specific sandbox profile.

                    assertEquals(

                            1,

                            operationalJdbc.update("""

                                    INSERT INTO
                                        public.handling_duration_profiles (
                                            id,
                                            organization_id,
                                            location_id,
                                            loading_minimum_seconds,
                                            loading_maximum_seconds
                                        )
                                    VALUES (?, ?, ?, 1800, 2700)

                                    """,

                                    locationProfileId,

                                    sandboxOrganizationId,

                                    sandboxLocationId
                            )
                    );

                    assertEquals(

                            2,

                            handlingProfileCount(

                                    operationalJdbc,

                                    sandboxOrganizationId
                            )
                    );
                });

            } finally {

                TenantContextHolder.clear();
            }

            // Verify that the sandbox writes were committed
            // to their intended physical database.

            assertEquals(

                    2,

                    handlingProfileCount(

                            sandboxAdmin,

                            sandboxOrganizationId
                    )
            );

            assertEquals(

                    0,

                    handlingProfileCount(

                            persistentAdmin,

                            sandboxOrganizationId
                    )
            );

            assertEquals(

                    1,

                    handlingProfileCount(

                            persistentAdmin,

                            persistentOrganizationId
                    )
            );

            assertEquals(

                    0,

                    handlingProfileCount(

                            sandboxAdmin,

                            persistentOrganizationId
                    )
            );

            // Execute the controlled lifecycle operation.

            sandboxWorkspace.close();

            // Administrative verification of physical deletion.

            assertEquals(

                    0,

                    handlingProfileCount(

                            sandboxAdmin,

                            sandboxOrganizationId
                    )
            );

            assertEquals(

                    0,

                    sandboxAdmin.queryForObject("""

                            SELECT COUNT(*)::integer
                            FROM public.operational_locations
                            WHERE id = ?
                              AND organization_id = ?

                            """,

                            Integer.class,

                            sandboxLocationId,

                            sandboxOrganizationId
                    )
            );

            assertEquals(

                    0,

                    sandboxAdmin.queryForObject("""

                            SELECT COUNT(*)::integer
                            FROM public.organizations
                            WHERE id = ?

                            """,

                            Integer.class,

                            sandboxOrganizationId
                    )
            );

            assertEquals(

                    0,

                    sandboxAdmin.queryForObject("""

                            SELECT COUNT(*)::integer
                            FROM public.sandbox_workspaces
                            WHERE session_id = ?

                            """,

                            Integer.class,

                            sandboxWorkspace.sessionId()
                    )
            );

            // Persistent data must remain intact, even though
            // the profile identifier was shared across databases.

            assertEquals(

                    1,

                    handlingProfileCount(

                            persistentAdmin,

                            persistentOrganizationId
                    )
            );

            assertEquals(

                    2400L,

                    persistentAdmin.queryForObject("""

                            SELECT loading_minimum_seconds
                            FROM public.handling_duration_profiles
                            WHERE id = ?
                              AND organization_id = ?

                            """,

                            Long.class,

                            defaultProfileId,

                            persistentOrganizationId
                    )
            );

            assertEquals(

                    3600L,

                    persistentAdmin.queryForObject("""

                            SELECT loading_maximum_seconds
                            FROM public.handling_duration_profiles
                            WHERE id = ?
                              AND organization_id = ?

                            """,

                            Long.class,

                            defaultProfileId,

                            persistentOrganizationId
                    )
            );

            assertSandboxAdmissionDenied(sandboxContext);

        } finally {

            TenantContextHolder.clear();

            OrganizationTestFixture.deleteOperationalFixtures(

                    persistentAdmin,

                    persistentOrganizationId
            );
        }
    }

    private JdbcTemplate handlingProfileTestAdmin(
            String database
    ) {

        assertTrue(

                Set.of(

                        PERSISTENT_DATABASE,

                        SANDBOX_DATABASE

                ).contains(database)
        );

        DriverManagerDataSource source =
                new DriverManagerDataSource();

        source.setUrl(

                "jdbc:postgresql://127.0.0.1:5435/"

                        + database

                        + "?connectTimeout=5&socketTimeout=30"
        );

        source.setUsername("charron_test");

        source.setPassword("charron_test_only");

        JdbcTemplate admin = new JdbcTemplate(source);

        assertEquals(

                database,

                databaseName(admin)
        );

        assertEquals(

                "charron_test",

                databaseUser(admin)
        );

        return admin;
    }

    private int handlingProfileCount(

            JdbcTemplate template,

            UUID organizationId

    ) {

        return template.queryForObject("""

                SELECT COUNT(*)::integer
                FROM public.handling_duration_profiles
                WHERE organization_id = ?

                """,

                Integer.class,

                organizationId
        );
    }

    @Test
    void rejectsTerminatedSandboxWorkspace() {

        sandboxWorkspace.close();

        assertSandboxAdmissionDenied(sandboxContext);
    }

    @Test
    void rejectsUnsupportedSandboxIsolationLevel() {

        TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

        TransactionTemplate repeatableRead = transaction();

        repeatableRead.setIsolationLevel(
                TransactionDefinition.ISOLATION_REPEATABLE_READ
        );

        var failure = assertThrows(
                org.springframework.transaction
                        .CannotCreateTransactionException.class,
                () -> repeatableRead.executeWithoutResult(
                        status -> fail(
                                "Unsupported transaction must not execute"
                        )
                )
        );

        assertAdmissionSqlState("25000", failure);

        assertOrganizationRecovery();
    }

    private void assertSandboxAdmissionDenied(
            TenantContext context
    ) {

        var original = sandboxWorkspace.authorization();

        var presented = new com.charron.api.security.sandbox.domain
                .SandboxAuthorizationContext(
                        original.authenticationIdentity(),
                        original.sessionId(),
                        context.userId(),
                        context.organizationId(),
                        context.membershipId()
                );

        TenantContextHolder.establish(context, presented);

        var failure = assertThrows(
                org.springframework.transaction
                        .CannotCreateTransactionException.class,
                () -> transaction().executeWithoutResult(
                        status -> fail(
                                "Unauthorized transaction must not execute"
                        )
                )
        );

        assertAdmissionSqlState("42501", failure);

        assertOrganizationRecovery();
    }

    private void assertAdmissionSqlState(
            String expected,
            Throwable failure
    ) {

        Throwable current = failure;

        while (current != null) {

            if (current instanceof java.sql.SQLException sqlException) {

                assertEquals(
                        expected,
                        sqlException.getSQLState()
                );

                return;
            }

            current = current.getCause();
        }

        fail("Expected SQL exception was not found", failure);
    }

    // ========================================================
    // Cross-workspace isolation
    // ========================================================

    @Test
    void isolatesIndependentSandboxWorkspaces() {

        UUID firstCargoId = UUID.randomUUID();
        UUID secondCargoId = UUID.randomUUID();

        try (var secondWorkspace =
                     SandboxWorkspaceTestFixture.provisionAuthorized()) {

            TenantContext secondContext =
                    secondWorkspace.context();

            try {

                TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

                transaction().executeWithoutResult(status -> {

                    insertSandboxCargo(
                            firstCargoId,
                            "First Workspace Cargo"
                    );
                });

                TenantContextHolder.clear();

                TenantContextHolder.establish(
                        secondContext,
                        secondWorkspace.authorization()
                );

                transaction().executeWithoutResult(status -> {

                    assertEquals(
                            1,
                            operationalJdbc.update("""
                                    INSERT INTO public.cargo (
                                        id,
                                        name,
                                        organization_id
                                    )
                                    VALUES (?, ?, ?)
                                    """,
                                    secondCargoId,
                                    "Second Workspace Cargo",
                                    secondContext.organizationId()
                            )
                    );

                    assertEquals(1, cargoCount(secondCargoId));

                    assertForeignCargoInaccessible(firstCargoId);
                });

                assertCrossWorkspaceInsertDenied(
                        sandboxContext.organizationId()
                );

                TenantContextHolder.clear();

                TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

                transaction().executeWithoutResult(status -> {

                    assertEquals(
                            "First Workspace Cargo",
                            cargoName(firstCargoId)
                    );

                    assertForeignCargoInaccessible(secondCargoId);
                });

                assertCrossWorkspaceInsertDenied(
                        secondContext.organizationId()
                );

                TenantContextHolder.clear();

                secondWorkspace.close();

                // Terminating one workspace must not
                // remove or invalidate another workspace.

                TenantContextHolder.establish(sandboxContext, sandboxWorkspace.authorization());

                transaction().executeWithoutResult(status -> {

                    assertEquals(
                            "First Workspace Cargo",
                            cargoName(firstCargoId)
                    );
                });

                assertSandboxAdmissionDeniedAfterContextClear(
                        secondContext
                );

            } finally {

                TenantContextHolder.clear();
            }
        }
    }

    private void assertForeignCargoInaccessible(UUID cargoId) {

        assertEquals(0, cargoCount(cargoId));

        assertEquals(
                0,
                operationalJdbc.update("""
                        UPDATE public.cargo
                        SET name = 'Unauthorized Modification'
                        WHERE id = ?
                        """,
                        cargoId
                )
        );

        assertEquals(
                0,
                operationalJdbc.update("""
                        DELETE FROM public.cargo
                        WHERE id = ?
                        """,
                        cargoId
                )
        );
    }

    private void assertCrossWorkspaceInsertDenied(
            UUID foreignOrganizationId
    ) {

        var failure = assertThrows(
                org.springframework.dao.DataAccessException.class,
                () -> transaction().executeWithoutResult(status -> {

                    operationalJdbc.update("""
                            INSERT INTO public.cargo (
                                id,
                                name,
                                organization_id
                            )
                            VALUES (?, ?, ?)
                            """,
                            UUID.randomUUID(),
                            "Unauthorized Cargo",
                            foreignOrganizationId
                    );
                })
        );

        assertAdmissionSqlState("42501", failure);
    }

    private void assertSandboxAdmissionDeniedAfterContextClear(
            TenantContext context
    ) {

        TenantContextHolder.clear();

        assertSandboxAdmissionDenied(context);
    }

    // ========================================================
    // Migration isolation
    // ========================================================

    @Test
    void flywayTargetsPersistentDatabase() throws Exception {

        try (
                Connection connection =
                        flyway.getConfiguration()
                                .getDataSource()
                                .getConnection();

                Statement statement =
                        connection.createStatement();

                ResultSet result =
                        statement.executeQuery(
                                "SELECT current_database()"
                        )
        ) {

            assertTrue(result.next());

            assertEquals(
                    PERSISTENT_DATABASE,
                    result.getString(1)
            );
        }
    }

    // ========================================================
    // Helpers
    // ========================================================

    private TransactionTemplate transaction() {

        return new TransactionTemplate(transactionManager);
    }

    private String databaseName(JdbcTemplate jdbc) {

        return jdbc.queryForObject(
                "SELECT current_database()",
                String.class
        );
    }

    private String databaseUser(JdbcTemplate jdbc) {

        return jdbc.queryForObject(
                "SELECT current_user",
                String.class
        );
    }

    private Integer backendPid(JdbcTemplate jdbc) {

        return jdbc.queryForObject(
                "SELECT pg_backend_pid()",
                Integer.class
        );
    }

    private void assertDatabaseContext(
            JdbcTemplate jdbc,
            TenantContext context
    ) {

        assertEquals(
                context.organizationId().toString(),
                databaseSetting(jdbc, "charron.organization_id")
        );

        assertEquals(
                context.userId().toString(),
                databaseSetting(jdbc, "charron.user_id")
        );

        assertEquals(
                context.membershipId().toString(),
                databaseSetting(jdbc, "charron.membership_id")
        );
    }

    private String databaseSetting(
            JdbcTemplate jdbc,
            String setting
    ) {

        return jdbc.queryForObject(
                "SELECT NULLIF(current_setting(?, true), '')",
                String.class,
                setting
        );
    }

    private void assertOrganizationRecovery() {

        TenantContextHolder.clear();

        TenantContextHolder.establish(
                organizationContext
        );

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    PERSISTENT_DATABASE,
                    databaseName(operationalJdbc)
            );

            assertDatabaseContext(
                    operationalJdbc,
                    organizationContext
            );
        });
    }

    private TenantContext createContext(
            ExecutionMode executionMode
    ) {

        return new TenantContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of(),
                executionMode
        );
    }
}