package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.SandboxWorkspaceTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test",
        "sandbox-test"
})
class RuntimeSandboxWorkspaceConcurrencyTest {

    private static final String DATABASE =
            "charron_test_sandbox";

    private static final String DATABASE_URL =
            "jdbc:postgresql://127.0.0.1:5435/" + DATABASE;

    private static final String RUNTIME_USER =
            "charron_test_sandbox_runtime";

    private static final String ISSUER_USER =
            "charron_test_sandbox_issuer";

    private static final String LIFECYCLE_USER =
            "charron_test_sandbox_lifecycle";

    @Autowired
    @Qualifier("operationalJdbcTemplate")
    private JdbcTemplate operationalJdbc;

    @Autowired
    @Qualifier("transactionManager")
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbc;
    private JdbcTemplate lifecycleJdbc;

    private TransactionTemplate lifecycleTransaction;

    private SandboxWorkspaceTestFixture workspace;

    private TenantContext sandboxContext;

    @BeforeEach
    void setUp() {

        assertTrue(TenantContextHolder.current().isEmpty());

        adminJdbc = new JdbcTemplate(
                dataSource(
                        "charron_test",
                        "charron_test_only"
                )
        );

        assertConnection(adminJdbc, "charron_test");

        var lifecycleDataSource = dataSource(
                LIFECYCLE_USER,
                "charron_test_sandbox_lifecycle_only"
        );

        lifecycleJdbc = new JdbcTemplate(
                lifecycleDataSource
        );

        assertConnection(lifecycleJdbc, LIFECYCLE_USER);

        lifecycleTransaction = transaction(
                new DataSourceTransactionManager(
                        lifecycleDataSource
                )
        );

        workspace = SandboxWorkspaceTestFixture.provisionAuthorized();

        sandboxContext = workspace.context();
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (workspace != null) {

            workspace.close();
        }
    }

    // ========================================================
    // Operational admission before termination
    // ========================================================

    @Test
    void terminationWaitsForOperationalCommit()
            throws Exception {

        verifyOperationalTransactionBeforeTermination(false);
    }

    @Test
    void terminationWaitsForOperationalRollback()
            throws Exception {

        verifyOperationalTransactionBeforeTermination(true);
    }

    private void verifyOperationalTransactionBeforeTermination(
            boolean rollback
    ) throws Exception {

        UUID cargoId = UUID.randomUUID();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> operationalBackend =
                new CompletableFuture<>();

        CountDownLatch releaseOperation =
                new CountDownLatch(1);

        try {

            Future<?> operation = executor.submit(() -> {

                TenantContextHolder.establish(sandboxContext, workspace.authorization());

                try {

                    transaction(transactionManager)
                            .executeWithoutResult(status -> {

                                assertConnection(
                                        operationalJdbc,
                                        RUNTIME_USER
                                );

                                insertCargo(cargoId);

                                assertEquals(
                                        1,
                                        visibleCargoCount(cargoId)
                                );

                                operationalBackend.complete(
                                        backendPid(operationalJdbc)
                                );

                                await(releaseOperation);

                                // Termination must not remove cargo
                                // while this transaction remains active.

                                assertEquals(
                                        1,
                                        visibleCargoCount(cargoId)
                                );

                                if (rollback) {

                                    status.setRollbackOnly();
                                }
                            });

                } finally {

                    TenantContextHolder.clear();
                }
            });

            int operationalPid = operationalBackend.get(
                    10,
                    TimeUnit.SECONDS
            );

            Future<Boolean> termination =
                    executor.submit(() ->

                            lifecycleTransaction.execute(
                                    status -> terminateWorkspace()
                            )
                    );

            awaitDatabaseLock(
                    operationalPid,
                    LIFECYCLE_USER
            );

            assertFalse(termination.isDone());

            assertEquals(1, workspaceCount());

            releaseOperation.countDown();

            operation.get(30, TimeUnit.SECONDS);

            assertEquals(
                    Boolean.TRUE,
                    termination.get(30, TimeUnit.SECONDS)
            );

            assertWorkspaceRemoved();

            assertAdmissionDenied();

        } finally {

            releaseOperation.countDown();

            shutdown(executor);
        }
    }

    // ========================================================
    // Termination before operational admission
    // ========================================================

    @Test
    void authorizationIssuanceWaitsForTerminationAndThenRejects()
            throws Exception {

        UUID cargoId = UUID.randomUUID();

        TenantContextHolder.establish(sandboxContext, workspace.authorization());

        try {

            transaction(transactionManager)
                    .executeWithoutResult(status -> {

                        insertCargo(cargoId);

                        assertEquals(
                                1,
                                visibleCargoCount(cargoId)
                        );
                    });

        } finally {

            TenantContextHolder.clear();
        }

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> terminationBackend =
                new CompletableFuture<>();

        CountDownLatch releaseTermination =
                new CountDownLatch(1);

        try {

            Future<Boolean> termination =
                    executor.submit(() ->

                            lifecycleTransaction.execute(status -> {

                                assertTrue(terminateWorkspace());

                                terminationBackend.complete(
                                        backendPid(lifecycleJdbc)
                                );

                                await(releaseTermination);

                                return true;
                            })
                    );

            int terminationPid = terminationBackend.get(
                    10,
                    TimeUnit.SECONDS
            );

            Future<?> operation = executor.submit(() -> {

                TenantContextHolder.establish(sandboxContext, workspace.authorization());

                try {

                    transaction(transactionManager)
                            .executeWithoutResult(status ->

                                    fail(
                                            "Terminated workspace "
                                                    + "must not be admitted"
                                    )
                            );

                } finally {

                    TenantContextHolder.clear();
                }
            });

            awaitDatabaseLock(
                    terminationPid,
                    ISSUER_USER
            );

            assertFalse(operation.isDone());

            releaseTermination.countDown();

            assertEquals(
                    Boolean.TRUE,
                    termination.get(30, TimeUnit.SECONDS)
            );

            ExecutionException failure = assertThrows(
                    ExecutionException.class,
                    () -> operation.get(
                            30,
                            TimeUnit.SECONDS
                    )
            );

            assertInstanceOf(
                    CannotCreateTransactionException.class,
                    failure.getCause()
            );

            assertSqlState("42501", failure);

            assertWorkspaceRemoved();

            assertAdmissionDenied();

        } finally {

            releaseTermination.countDown();

            shutdown(executor);
        }
    }

    // ========================================================
    // Workspace and operational data
    // ========================================================

    private void insertCargo(UUID cargoId) {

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
                        "Concurrent Workspace Cargo",
                        sandboxContext.organizationId()
                )
        );
    }

    private int visibleCargoCount(UUID cargoId) {

        return operationalJdbc.queryForObject("""
                SELECT COUNT(*)::integer
                FROM public.cargo
                WHERE id = ?
                """,
                Integer.class,
                cargoId
        );
    }

    private boolean terminateWorkspace() {

        return Boolean.TRUE.equals(
                lifecycleJdbc.queryForObject("""
                        SELECT public.terminate_sandbox_workspace(
                            CAST(? AS UUID),
                            CAST(? AS UUID)
                        )
                        """,
                        Boolean.class,
                        workspace.sessionId(),
                        workspace.organizationId()
                )
        );
    }

    private int workspaceCount() {

        return adminJdbc.queryForObject("""
                SELECT COUNT(*)::integer
                FROM public.sandbox_workspaces
                WHERE session_id = ?
                """,
                Integer.class,
                workspace.sessionId()
        );
    }

    private void assertWorkspaceRemoved() {

        assertEquals(0, workspaceCount());

        assertEquals(
                0,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::integer
                        FROM public.cargo
                        WHERE organization_id = ?
                        """,
                        Integer.class,
                        workspace.organizationId()
                )
        );

        assertEquals(
                0,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::integer
                        FROM public.users
                        WHERE id = ?
                        """,
                        Integer.class,
                        workspace.userId()
                )
        );

        assertEquals(
                0,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::integer
                        FROM public.organizations
                        WHERE id = ?
                        """,
                        Integer.class,
                        workspace.organizationId()
                )
        );

        assertEquals(
                0,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::integer
                        FROM public.organization_memberships
                        WHERE id = ?
                        """,
                        Integer.class,
                        workspace.membershipId()
                )
        );

        assertEquals(
                1,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::integer
                        FROM public.sandbox_workspace_tombstones
                        WHERE session_id = ?
                        """,
                        Integer.class,
                        workspace.sessionId()
                )
        );
    }

    private void assertAdmissionDenied() {

        TenantContextHolder.establish(sandboxContext, workspace.authorization());

        try {

            var failure = assertThrows(
                    CannotCreateTransactionException.class,
                    () -> transaction(transactionManager)
                            .executeWithoutResult(status ->

                                    fail(
                                            "Terminated workspace "
                                                    + "must not be admitted"
                                    )
                            )
            );

            assertSqlState("42501", failure);

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // PostgreSQL lock observation
    // ========================================================

    private int backendPid(JdbcTemplate jdbc) {

        return jdbc.queryForObject(
                "SELECT pg_backend_pid()",
                Integer.class
        );
    }

    private void awaitDatabaseLock(
            int blockingPid,
            String blockedUser
    ) throws InterruptedException {

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(10);

        while (System.nanoTime() < deadline) {

            Boolean blocked = adminJdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1
                        FROM pg_stat_activity activity
                        WHERE activity.datname = ?
                          AND activity.usename = ?
                          AND activity.wait_event_type = 'Lock'
                          AND activity.wait_event = 'advisory'
                          AND ? = ANY(
                              pg_blocking_pids(activity.pid)
                          )
                    )
                    """,
                    Boolean.class,
                    DATABASE,
                    blockedUser,
                    blockingPid
            );

            if (Boolean.TRUE.equals(blocked)) {

                return;
            }

            Thread.sleep(25);
        }

        fail("Expected workspace advisory lock contention "
                + "was not observed");
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(
                    latch.await(20, TimeUnit.SECONDS),
                    "Concurrent operation timed out"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Concurrent operation interrupted",
                    exception
            );
        }
    }

    private void shutdown(ExecutorService executor)
            throws InterruptedException {

        executor.shutdown();

        if (!executor.awaitTermination(
                35,
                TimeUnit.SECONDS
        )) {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    ),
                    "Concurrency workers did not terminate"
            );
        }
    }

    // ========================================================
    // Connection and transaction helpers
    // ========================================================

    private DriverManagerDataSource dataSource(
            String username,
            String password
    ) {

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource();

        dataSource.setUrl(
                DATABASE_URL
                        + "?connectTimeout=5&socketTimeout=40"
        );

        dataSource.setUsername(username);
        dataSource.setPassword(password);

        return dataSource;
    }

    private void assertConnection(
            JdbcTemplate jdbc,
            String expectedUser
    ) {

        assertEquals(
                DATABASE,
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                expectedUser,
                jdbc.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );
    }

    private TransactionTemplate transaction(
            PlatformTransactionManager manager
    ) {

        TransactionTemplate template =
                new TransactionTemplate(manager);

        template.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        template.setTimeout(30);

        return template;
    }

    private void assertSqlState(
            String expected,
            Throwable failure
    ) {

        Throwable cause = failure;

        while (cause != null) {

            if (cause instanceof SQLException sqlException) {

                assertEquals(
                        expected,
                        sqlException.getSQLState()
                );

                return;
            }

            cause = cause.getCause();
        }

        fail("Expected PostgreSQL SQLSTATE " + expected, failure);
    }
}