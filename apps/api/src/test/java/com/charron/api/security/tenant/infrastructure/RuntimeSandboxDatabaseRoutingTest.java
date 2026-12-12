package com.charron.api.security.tenant.infrastructure;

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
            "charron_test_concurrency";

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

        sandboxContext =
                createContext(ExecutionMode.SANDBOX);
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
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

        TenantContextHolder.establish(sandboxContext);

        transaction().executeWithoutResult(status -> {

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );

            assertEquals(
                    RUNTIME_USER,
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

        TenantContextHolder.establish(sandboxContext);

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

        TenantContextHolder.establish(sandboxContext);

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

        TenantContextHolder.establish(sandboxContext);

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

        TenantContextHolder.establish(sandboxContext);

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

        TenantContextHolder.establish(sandboxContext);

        assertThrows(
                IllegalTransactionStateException.class,
                () -> databaseName(operationalJdbc)
        );
    }

    @Test
    void rejectsOrganizationSwitchDuringSandboxTransaction() {

        TenantContextHolder.establish(sandboxContext);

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

                TenantContextHolder.establish(
                        sandboxContext
                );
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

            TenantContextHolder.establish(
                    sandboxContext
            );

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

        TenantContextHolder.establish(sandboxContext);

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

                TenantContextHolder.establish(
                        sandboxContext
                );
            }
        });
    }

    // ========================================================
    // Transaction completion and recovery
    // ========================================================

    @Test
    void permitsOrganizationTransactionAfterSandboxCommit() {

        TenantContextHolder.establish(sandboxContext);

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

        TenantContextHolder.establish(sandboxContext);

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

        TenantContextHolder.establish(sandboxContext);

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

        TenantContextHolder.establish(sandboxContext);

        transaction().executeWithoutResult(outer -> {

            operationalJdbc.execute(
                    "CREATE TEMP TABLE sandbox_commit_probe "
                            + "(value INTEGER) ON COMMIT DROP"
            );

            TransactionTemplate nested = transaction();

            nested.setPropagationBehavior(
                    TransactionDefinition.PROPAGATION_NESTED
            );

            nested.executeWithoutResult(inner -> {

                operationalJdbc.update(
                        "INSERT INTO sandbox_commit_probe VALUES (?)",
                        100
                );
            });

            assertEquals(
                    100,
                    operationalJdbc.queryForObject(
                            "SELECT value FROM sandbox_commit_probe",
                            Integer.class
                    )
            );

            assertEquals(
                    SANDBOX_DATABASE,
                    databaseName(operationalJdbc)
            );
        });

        assertOrganizationRecovery();
    }

    @Test
    void sandboxNestedRollbackRevertsTransactionalWrite() {

        TenantContextHolder.establish(sandboxContext);

        transaction().executeWithoutResult(outer -> {

            operationalJdbc.execute(
                    "CREATE TEMP TABLE sandbox_rollback_probe "
                            + "(value INTEGER) ON COMMIT DROP"
            );

            operationalJdbc.update(
                    "INSERT INTO sandbox_rollback_probe VALUES (?)",
                    100
            );

            TransactionTemplate nested = transaction();

            nested.setPropagationBehavior(
                    TransactionDefinition.PROPAGATION_NESTED
            );

            nested.executeWithoutResult(inner -> {

                assertTrue(inner.hasSavepoint());

                operationalJdbc.update(
                        "UPDATE sandbox_rollback_probe SET value = ?",
                        200
                );

                assertEquals(
                        200,
                        operationalJdbc.queryForObject(
                                "SELECT value FROM sandbox_rollback_probe",
                                Integer.class
                        )
                );

                inner.setRollbackOnly();
            });

            assertEquals(
                    100,
                    operationalJdbc.queryForObject(
                            "SELECT value FROM sandbox_rollback_probe",
                            Integer.class
                    )
            );
        });

        assertOrganizationRecovery();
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