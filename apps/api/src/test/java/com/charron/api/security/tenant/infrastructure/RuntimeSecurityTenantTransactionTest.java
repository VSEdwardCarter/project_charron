package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test"
})
class RuntimeSecurityTenantTransactionTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    @Qualifier("dataSource")
    private HikariDataSource dataSource;

    private TenantContext context;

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

        assertInstanceOf(
                TenantAwareTransactionManager.class,
                transactionManager
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        context = new TenantContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    private void assertConnectionHasNoTenant(
            JdbcTemplate jdbc,
            Integer expectedPid
    ) {

        assertEquals(
                expectedPid,
                jdbc.queryForObject(
                        "SELECT pg_backend_pid()",
                        Integer.class
                )
        );

        for (String setting : Set.of(
                "charron.organization_id",
                "charron.user_id",
                "charron.membership_id"
        )) {

            assertNull(
                    jdbc.queryForObject(
                            """
                            SELECT NULLIF(
                                current_setting(?, true),
                                ''
                            )
                            """,
                            String.class,
                            setting
                    ),
                    "Unexpected retained context: " + setting
            );
        }
    }
    // ========================================================
    // Transaction context propagation
    // ========================================================

    @Test
    void propagatesTenantContextIntoPostgres() {

        TenantContextHolder.establish(context);

        transaction().executeWithoutResult(status -> {

            assertDatabaseContext(context);
        });
    }

    @Test
    void propagatesContextIntoReadOnlyTransaction() {

        TenantContextHolder.establish(context);

        TransactionTemplate transaction = transaction();

        transaction.setReadOnly(true);

        transaction.executeWithoutResult(status -> {

            assertDatabaseContext(context);

            assertEquals(
                    "on",
                    jdbcTemplate.queryForObject(
                            "SHOW transaction_read_only",
                            String.class
                    )
            );
        });
    }

    @Test
    void transactionWithoutTenantHasNoDatabaseContext() {

        transaction().executeWithoutResult(status -> {

            assertNoDatabaseContext();
        });
    }

    // ========================================================
    // Transaction completion
    // ========================================================

    @Test
    void databaseContextExpiresAfterCommit() {

        TenantContextHolder.establish(context);

        transaction().executeWithoutResult(status -> {

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();

        assertEquals(
                context,
                TenantContextHolder.requireContext()
        );
    }

    @Test
    void databaseContextExpiresAfterRollback() {

        TenantContextHolder.establish(context);

        transaction().executeWithoutResult(status -> {

            assertDatabaseContext(context);

            status.setRollbackOnly();
        });

        assertNoDatabaseContext();

        assertEquals(
                context,
                TenantContextHolder.requireContext()
        );
    }

    @Test
    void databaseContextExpiresAfterException() {

        TenantContextHolder.establish(context);

        assertThrows(
                IllegalStateException.class,
                () -> transaction().executeWithoutResult(status -> {

                    assertDatabaseContext(context);

                    throw new IllegalStateException(
                            "Intentional transaction failure"
                    );
                })
        );

        assertNoDatabaseContext();
    }

    // ========================================================
    // Sequential transaction isolation
    // ========================================================

    @Test
    void sequentialTransactionsUseIndependentContexts() {

        TenantContext secondContext = new TenantContext(
                context.userId(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                OrganizationRole.VIEWER,
                Set.of()
        );

        TenantContextHolder.establish(context);

        transaction().executeWithoutResult(status -> {

            assertDatabaseContext(context);
        });

        TenantContextHolder.clear();
        TenantContextHolder.establish(secondContext);

        transaction().executeWithoutResult(status -> {

            assertDatabaseContext(secondContext);
        });

        TenantContextHolder.clear();

        transaction().executeWithoutResult(status -> {

            assertNoDatabaseContext();
        });
    }

    // ========================================================
    // Helpers
    // ========================================================

    private TransactionTemplate transaction() {

        return new TransactionTemplate(
                transactionManager
        );
    }

    private void assertDatabaseContext(
            TenantContext expected
    ) {

        assertEquals(
                expected.organizationId().toString(),
                databaseSetting("charron.organization_id")
        );

        assertEquals(
                expected.userId().toString(),
                databaseSetting("charron.user_id")
        );

        assertEquals(
                expected.membershipId().toString(),
                databaseSetting("charron.membership_id")
        );
    }

    private void assertNoDatabaseContext() {

        assertNull(
                databaseSetting("charron.organization_id")
        );

        assertNull(
                databaseSetting("charron.user_id")
        );

        assertNull(
                databaseSetting("charron.membership_id")
        );
    }

    private String databaseSetting(String name) {

        return jdbcTemplate.queryForObject(
                """
                SELECT NULLIF(
                    current_setting(?, true),
                    ''
                )
                """,
                String.class,
                name
        );
    }

    @Test
    void reusedPhysicalConnectionDoesNotLeakTenantContext() {

        try (HikariDataSource singleConnectionPool =
                     new HikariDataSource()) {

            singleConnectionPool.setJdbcUrl(
                    dataSource.getJdbcUrl()
            );

            singleConnectionPool.setUsername(
                    dataSource.getUsername()
            );

            singleConnectionPool.setPassword(
                    dataSource.getPassword()
            );

            singleConnectionPool.setPoolName(
                    "CHARRON-Tenant-Reuse-Test"
            );

            singleConnectionPool.setMaximumPoolSize(1);
            singleConnectionPool.setMinimumIdle(1);

            JdbcTemplate isolatedJdbc =
                    new JdbcTemplate(singleConnectionPool);

            TransactionTemplate isolatedTransaction =
                    new TransactionTemplate(
                            new TenantAwareTransactionManager(
                                    singleConnectionPool
                            )
                    );

            TenantContext secondContext = new TenantContext(
                    context.userId(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    OrganizationRole.VIEWER,
                    Set.of()
            );

            TenantContextHolder.establish(context);

            Integer firstPid = isolatedTransaction.execute(status -> {

                assertEquals(
                        context.organizationId().toString(),
                        isolatedJdbc.queryForObject(
                                """
                                SELECT current_setting(
                                    'charron.organization_id',
                                    true
                                )
                                """,
                                String.class
                        )
                );

                return isolatedJdbc.queryForObject(
                        "SELECT pg_backend_pid()",
                        Integer.class
                );
            });

            assertNotNull(firstPid);

            assertConnectionHasNoTenant(
                    isolatedJdbc,
                    firstPid
            );

            TenantContextHolder.clear();
            TenantContextHolder.establish(secondContext);

            Integer secondPid = isolatedTransaction.execute(status -> {

                assertEquals(
                        secondContext.organizationId().toString(),
                        isolatedJdbc.queryForObject(
                                """
                                SELECT current_setting(
                                    'charron.organization_id',
                                    true
                                )
                                """,
                                String.class
                        )
                );

                status.setRollbackOnly();

                return isolatedJdbc.queryForObject(
                        "SELECT pg_backend_pid()",
                        Integer.class
                );
            });

            assertEquals(firstPid, secondPid);

            assertConnectionHasNoTenant(
                    isolatedJdbc,
                    firstPid
            );

            TenantContextHolder.clear();

            isolatedTransaction.executeWithoutResult(status -> {

                assertConnectionHasNoTenant(
                        isolatedJdbc,
                        firstPid
                );
            });
        }
    }
    @Test
    void requiredPropagationPreservesExistingContext() {

        TenantContextHolder.establish(context);

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            transaction().executeWithoutResult(innerStatus -> {

                assertFalse(innerStatus.isNewTransaction());

                assertDatabaseContext(context);
            });

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    @Test
    void requiresNewEstablishesIndependentTransactionContext() {

        TenantContextHolder.establish(context);

        TransactionTemplate inner = transaction();

        inner.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            Integer outerPid = jdbcTemplate.queryForObject(
                    "SELECT pg_backend_pid()",
                    Integer.class
            );

            inner.executeWithoutResult(innerStatus -> {

                assertTrue(innerStatus.isNewTransaction());

                assertDatabaseContext(context);

                Integer innerPid = jdbcTemplate.queryForObject(
                        "SELECT pg_backend_pid()",
                        Integer.class
                );

                assertNotEquals(outerPid, innerPid);

                innerStatus.setRollbackOnly();
            });

            assertDatabaseContext(context);

            assertEquals(
                    outerPid,
                    jdbcTemplate.queryForObject(
                            "SELECT pg_backend_pid()",
                            Integer.class
                    )
            );
        });

        assertNoDatabaseContext();
    }

    @Test
    void nestedRollbackPreservesOuterTransactionContext() {

        TenantContextHolder.establish(context);

        TransactionTemplate nested = transaction();

        nested.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NESTED
        );

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            nested.executeWithoutResult(nestedStatus -> {

                assertTrue(nestedStatus.hasSavepoint());

                assertDatabaseContext(context);

                nestedStatus.setRollbackOnly();
            });

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    @Test
    void mandatoryPropagationRequiresExistingTransaction() {

        TenantContextHolder.establish(context);

        TransactionTemplate mandatory = transaction();

        mandatory.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_MANDATORY
        );

        assertThrows(
                IllegalTransactionStateException.class,
                () -> mandatory.executeWithoutResult(status -> {

                    fail("Transaction must not execute");
                })
        );

        transaction().executeWithoutResult(outerStatus -> {

            mandatory.executeWithoutResult(innerStatus -> {

                assertFalse(innerStatus.isNewTransaction());

                assertDatabaseContext(context);
            });

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    @Test
    void suspendedTransactionDoesNotExposeDatabaseContext() {

        TenantContextHolder.establish(context);

        TransactionTemplate suspended = transaction();

        suspended.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        );

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            suspended.executeWithoutResult(innerStatus -> {

                assertFalse(innerStatus.isNewTransaction());

                assertNoDatabaseContext();
            });

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    @Test
    void rejectsOrganizationChangeWithinExistingTransaction() {

        assertContextMismatchRejected(
                new TenantContext(
                        context.userId(),
                        UUID.randomUUID(),
                        context.membershipId(),
                        context.role(),
                        context.permissions()
                )
        );
    }

    @Test
    void rejectsUserChangeWithinExistingTransaction() {

        assertContextMismatchRejected(
                new TenantContext(
                        UUID.randomUUID(),
                        context.organizationId(),
                        context.membershipId(),
                        context.role(),
                        context.permissions()
                )
        );
    }

    @Test
    void rejectsMembershipChangeWithinExistingTransaction() {

        assertContextMismatchRejected(
                new TenantContext(
                        context.userId(),
                        context.organizationId(),
                        UUID.randomUUID(),
                        context.role(),
                        context.permissions()
                )
        );
    }

    @Test
    void rejectsMissingContextWithinTenantTransaction() {

        assertContextMismatchRejected(null);
    }

    @Test
    void rejectsTenantContextWithinContextFreeTransaction() {

        transaction().executeWithoutResult(outerStatus -> {

            assertNoDatabaseContext();

            TenantContextHolder.establish(context);

            try {

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> transaction().executeWithoutResult(
                                innerStatus -> fail(
                                        "Mismatched transaction must not execute"
                                )
                        )
                );

            } finally {

                TenantContextHolder.clear();
            }

            assertNoDatabaseContext();
        });
    }

    @Test
    void rejectsOrganizationChangeThroughRequiresNew() {

        TenantContext secondContext = new TenantContext(
                context.userId(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                context.role(),
                context.permissions()
        );

        TenantContextHolder.establish(context);

        TransactionTemplate requiresNew = transaction();

        requiresNew.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            TenantContextHolder.clear();
            TenantContextHolder.establish(secondContext);

            try {

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> requiresNew.executeWithoutResult(
                                innerStatus -> fail(
                                        "Tenant switching must not execute"
                                )
                        )
                );

            } finally {

                TenantContextHolder.clear();
                TenantContextHolder.establish(context);
            }

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    private void assertContextMismatchRejected(
            TenantContext replacement
    ) {

        TenantContextHolder.establish(context);

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            TenantContextHolder.clear();

            if (replacement != null) {

                TenantContextHolder.establish(replacement);
            }

            try {

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> transaction().executeWithoutResult(
                                innerStatus -> fail(
                                        "Mismatched transaction must not execute"
                                )
                        )
                );

            } finally {

                TenantContextHolder.clear();
                TenantContextHolder.establish(context);
            }

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    @Test
    void rejectsTenantSwitchWhileOuterTransactionIsSuspended() {

        TenantContext secondContext = new TenantContext(
                context.userId(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                context.role(),
                context.permissions()
        );

        TenantContextHolder.establish(context);

        TransactionTemplate suspended = transaction();

        suspended.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        );

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            suspended.executeWithoutResult(suspendedStatus -> {

                assertNoDatabaseContext();

                TenantContextHolder.clear();
                TenantContextHolder.establish(secondContext);

                try {

                    assertThrows(
                            IllegalTransactionStateException.class,
                            () -> transaction().executeWithoutResult(
                                    innerStatus -> {
                                        assertDatabaseContext(secondContext);
                                    }
                            )
                    );

                } finally {

                    TenantContextHolder.clear();
                    TenantContextHolder.establish(context);
                }
            });

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    @Test
    void allowsSameTenantTransactionWhileOuterTransactionIsSuspended() {

        TenantContextHolder.establish(context);

        TransactionTemplate suspended = transaction();

        suspended.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        );

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            suspended.executeWithoutResult(suspendedStatus -> {

                assertNoDatabaseContext();

                transaction().executeWithoutResult(innerStatus -> {

                    assertTrue(innerStatus.isNewTransaction());

                    assertDatabaseContext(context);
                });

                assertNoDatabaseContext();
            });

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    @Test
    void multipleSuspensionLevelsPreserveTenantIdentity() {

        TenantContextHolder.establish(context);

        TransactionTemplate requiresNew = transaction();

        requiresNew.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        TransactionTemplate suspended = transaction();

        suspended.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        );

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            requiresNew.executeWithoutResult(innerStatus -> {

                assertDatabaseContext(context);

                suspended.executeWithoutResult(suspendedStatus -> {

                    assertNoDatabaseContext();

                    transaction().executeWithoutResult(
                            nestedStatus -> {

                                assertDatabaseContext(context);
                            }
                    );

                    assertNoDatabaseContext();
                });

                assertDatabaseContext(context);
            });

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();

        TenantContextHolder.clear();

        transaction().executeWithoutResult(status -> {

            assertNoDatabaseContext();
        });
    }

    @Test
    void suspensionExceptionDoesNotRetainTenantIdentity() {

        TenantContextHolder.establish(context);

        TransactionTemplate suspended = transaction();

        suspended.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        );

        assertThrows(
                IllegalStateException.class,
                () -> transaction().executeWithoutResult(
                        outerStatus -> {

                            assertDatabaseContext(context);

                            suspended.executeWithoutResult(
                                    suspendedStatus -> {

                                        assertNoDatabaseContext();

                                        throw new IllegalStateException(
                                                "Intentional suspension failure"
                                        );
                                    }
                            );
                        }
                )
        );

        assertNoDatabaseContext();

        TenantContextHolder.clear();

        TenantContext secondContext = new TenantContext(
                context.userId(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                OrganizationRole.VIEWER,
                Set.of()
        );

        TenantContextHolder.establish(secondContext);

        transaction().executeWithoutResult(status -> {

            assertDatabaseContext(secondContext);
        });

        assertNoDatabaseContext();
    }

    @Test
    void rejectsSandboxTransactionBeforeRoutingIsEnabled() {

        TenantContextHolder.establish(sandboxContext());

        CannotCreateTransactionException exception = assertThrows(
                CannotCreateTransactionException.class,
                () -> transaction().executeWithoutResult(status ->
                        fail("Sandbox transaction must not execute")
                )
        );

        assertInstanceOf(
                IllegalTransactionStateException.class,
                exception.getCause()
        );

        assertEquals(
                "Sandbox transaction routing is not enabled",
                exception.getCause().getMessage()
        );

        IllegalTransactionStateException accessException =
                assertThrows(
                        IllegalTransactionStateException.class,
                        this::assertNoDatabaseContext
                );

        assertEquals(
                "Persistent database access is prohibited within sandbox context",
                accessException.getMessage()
        );

        TenantContextHolder.clear();

        assertNoDatabaseContext();

        TenantContextHolder.establish(context);

        transaction().executeWithoutResult(status ->
                assertDatabaseContext(context)
        );

        assertNoDatabaseContext();
    }

    @Test
    void rejectsSandboxModeWithinExistingOrganizationTransaction() {

        assertContextMismatchRejected(
                sandboxContext()
        );
    }

    @Test
    void rejectsSandboxModeWhileOrganizationTransactionIsSuspended() {

        TenantContextHolder.establish(context);

        TransactionTemplate suspended = transaction();

        suspended.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        );

        transaction().executeWithoutResult(outerStatus -> {

            assertDatabaseContext(context);

            suspended.executeWithoutResult(suspendedStatus -> {

                assertNoDatabaseContext();

                TenantContextHolder.clear();
                TenantContextHolder.establish(sandboxContext());

                try {

                    assertThrows(
                            IllegalTransactionStateException.class,
                            () -> transaction().executeWithoutResult(
                                    innerStatus -> fail(
                                            "Sandbox transaction must not execute"
                                    )
                            )
                    );

                } finally {

                    TenantContextHolder.clear();
                    TenantContextHolder.establish(context);
                }

                assertNoDatabaseContext();
            });

            assertDatabaseContext(context);
        });

        assertNoDatabaseContext();
    }

    private TenantContext sandboxContext() {

        return new TenantContext(
                context.userId(),
                context.organizationId(),
                context.membershipId(),
                context.role(),
                context.permissions(),
                ExecutionMode.SANDBOX
        );
    }
}