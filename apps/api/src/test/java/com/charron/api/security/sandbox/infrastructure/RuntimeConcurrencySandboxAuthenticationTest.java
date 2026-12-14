package com.charron.api.security.sandbox.infrastructure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test",
        "concurrency-test"
})
class RuntimeConcurrencySandboxAuthenticationTest {

    private static final String DATABASE =
            "charron_test_concurrency";

    private static final String DATABASE_URL =
            "jdbc:postgresql://127.0.0.1:5435/" + DATABASE;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private JdbcTemplate admin;
    private JdbcTemplate runtime;
    private JdbcTemplate lifecycle;

    private TransactionTemplate runtimeTransaction;
    private TransactionTemplate lifecycleTransaction;

    private UUID userId;
    private UUID authenticationBinding;

    // ========================================================
    // Disposable database fixtures
    // ========================================================

    @BeforeEach
    void setUp() {

        assertConnection(
                jdbcTemplate,
                "charron_test_runtime"
        );

        admin = new JdbcTemplate(
                dataSource(
                        "charron_test",
                        "charron_test_only"
                )
        );

        assertConnection(admin, "charron_test");

        var runtimeDataSource =
                jdbcTemplate.getDataSource();

        assertNotNull(runtimeDataSource);

        runtime = new JdbcTemplate(runtimeDataSource);

        runtimeTransaction = transaction(
                new DataSourceTransactionManager(
                        runtimeDataSource
                )
        );

        var lifecycleDataSource = dataSource(
                "charron_test_lifecycle",
                "charron_test_lifecycle_only"
        );

        lifecycle = new JdbcTemplate(
                lifecycleDataSource
        );

        lifecycleTransaction = transaction(
                new DataSourceTransactionManager(
                        lifecycleDataSource
                )
        );

        assertConnection(
                runtime,
                "charron_test_runtime"
        );

        assertConnection(
                lifecycle,
                "charron_test_lifecycle"
        );

        userId = UUID.randomUUID();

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
                    ?, ?, ?,
                    'ACTIVE',
                    clock_timestamp(),
                    clock_timestamp()
                )
                """,
                userId,
                userId + "@example.invalid",
                "Sandbox Authentication Test"
        );

        authenticationBinding =
                runtime.queryForObject("""
                        SELECT
                            public.create_authentication_session(?)
                        """,
                        UUID.class,
                        userId
                );

        assertNotNull(authenticationBinding);
    }

    // ========================================================
    // Reservation and invalidation concurrency
    // ========================================================

    @Test
    void reservationBeforeInvalidationTransitionsToTerminating()
            throws Exception {

        UUID sessionId = race(
                runtime,
                runtimeTransaction,
                this::reserve,
                runtime,
                runtimeTransaction,
                this::invalidate
        );

        assertEquals(
                "TERMINATING",
                sandboxStatus(sessionId)
        );

        assertFalse(authenticationValid());

        assertFalse(sandboxResolvable(sessionId));
    }

    @Test
    void invalidationBeforeReservationRejectsReservation()
            throws Exception {

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> race(
                        runtime,
                        runtimeTransaction,
                        this::invalidate,
                        runtime,
                        runtimeTransaction,
                        this::reserve
                )
        );

        assertSqlState(failure, "42501");

        assertFalse(authenticationValid());

        assertEquals(
                0,
                sandboxCount()
        );
    }

    // ========================================================
    // Activation and invalidation concurrency
    // ========================================================

    @Test
    void activationBeforeInvalidationTransitionsToTerminating()
            throws Exception {

        UUID sessionId = reserve();

        Boolean activated = race(
                lifecycle,
                lifecycleTransaction,
                () -> activate(sessionId),
                runtime,
                runtimeTransaction,
                this::invalidate
        );

        assertEquals(Boolean.TRUE, activated);

        assertEquals(
                "TERMINATING",
                sandboxStatus(sessionId)
        );

        assertFalse(sandboxResolvable(sessionId));
    }

    @Test
    void invalidationBeforeActivationRejectsActivation()
            throws Exception {

        UUID sessionId = reserve();

        race(
                runtime,
                runtimeTransaction,
                this::invalidate,
                lifecycle,
                lifecycleTransaction,
                () -> {
                    assertFalse(activate(sessionId));
                    return false;
                }
        );

        assertEquals(
                "TERMINATING",
                sandboxStatus(sessionId)
        );

        assertFalse(sandboxResolvable(sessionId));
    }

    // ========================================================
    // Authentication expiration
    // ========================================================

    @Test
    void expiredAuthenticationCannotBeRenewedOrResolved() {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        assertTrue(sandboxResolvable(sessionId));

        expireAuthenticationFixture();

        assertFalse(authenticationValid());

        assertFalse(
                Boolean.TRUE.equals(
                        runtime.queryForObject("""
                                SELECT
                                    public.touch_authentication_session(
                                        ?, ?
                                    )
                                """,
                                Boolean.class,
                                userId,
                                authenticationBinding
                        )
                )
        );

        assertFalse(sandboxResolvable(sessionId));

        assertFalse(activate(sessionId));

        DataAccessException failure = assertThrows(
                DataAccessException.class,
                this::reserve
        );

        assertSqlState(failure, "42501");
    }

    @Test
    void expirationRecoveryTerminatesAssociatedSandbox() {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        expireAuthenticationFixture();

        Integer expired = lifecycle.queryForObject("""
                SELECT public.expire_sandbox_sessions()
                """,
                Integer.class
        );

        assertNotNull(expired);

        assertTrue(expired >= 1);

        assertEquals(
                "TERMINATING",
                sandboxStatus(sessionId)
        );

        assertEquals(
                "EXPIRED",
                admin.queryForObject("""
                        SELECT invalidation_reason
                        FROM public.authentication_sessions
                        WHERE id = ?
                        """,
                        String.class,
                        authenticationBinding
                )
        );

        assertFalse(authenticationValid());

        assertFalse(sandboxResolvable(sessionId));
    }

    // ========================================================
    // Trusted sandbox entitlement authorization
    // ========================================================

    @Test
    void validAuthenticationReceivesWorkspaceEntitlement() {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        assertEquals(
                Boolean.TRUE,
                lifecycleTransaction.execute(
                        status -> entitlement(sessionId)
                )
        );
    }

    @Test
    void incorrectAuthenticationBindingRejectsEntitlement() {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        assertEquals(
                Boolean.FALSE,
                lifecycleTransaction.execute(
                        status -> entitlement(
                                userId,
                                UUID.randomUUID(),
                                sessionId
                        )
                )
        );
    }

    @Test
    void incorrectWorkspaceRejectsEntitlement() {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        assertEquals(
                Boolean.FALSE,
                lifecycleTransaction.execute(
                        status -> entitlement(UUID.randomUUID())
                )
        );
    }

    @Test
    void provisioningWorkspaceRejectsEntitlement() {

        UUID sessionId = reserve();

        assertEquals(
                Boolean.FALSE,
                lifecycleTransaction.execute(
                        status -> entitlement(sessionId)
                )
        );
    }

    @Test
    void expiredAuthenticationRejectsEntitlement() {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        expireAuthenticationFixture();

        assertEquals(
                Boolean.FALSE,
                lifecycleTransaction.execute(
                        status -> entitlement(sessionId)
                )
        );
    }

    @Test
    void entitlementBeforeInvalidationBlocksInvalidation()
            throws Exception {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        Boolean granted = race(
                lifecycle,
                lifecycleTransaction,
                () -> {
                    assertTrue(entitlement(sessionId));
                    return true;
                },
                runtime,
                runtimeTransaction,
                this::invalidate
        );

        assertEquals(Boolean.TRUE, granted);

        assertFalse(authenticationValid());

        assertEquals(
                "TERMINATING",
                sandboxStatus(sessionId)
        );

        assertEquals(
                Boolean.FALSE,
                lifecycleTransaction.execute(
                        status -> entitlement(sessionId)
                )
        );
    }

    @Test
    void invalidationBeforeEntitlementRejectsEntitlement()
            throws Exception {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        race(
                runtime,
                runtimeTransaction,
                this::invalidate,
                lifecycle,
                lifecycleTransaction,
                () -> {
                    assertFalse(entitlement(sessionId));
                    return false;
                }
        );

        assertFalse(authenticationValid());

        assertEquals(
                "TERMINATING",
                sandboxStatus(sessionId)
        );
    }

    @Test
    void entitlementBeforeTerminationBlocksTermination()
            throws Exception {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        Boolean granted = race(
                lifecycle,
                lifecycleTransaction,
                () -> {
                    assertTrue(entitlement(sessionId));
                    return true;
                },
                runtime,
                runtimeTransaction,
                () -> requestTermination(sessionId)
        );

        assertEquals(Boolean.TRUE, granted);

        assertEquals(
                "TERMINATING",
                sandboxStatus(sessionId)
        );

        assertEquals(
                Boolean.FALSE,
                lifecycleTransaction.execute(
                        status -> entitlement(sessionId)
                )
        );
    }

    @Test
    void terminationBeforeEntitlementRejectsEntitlement()
            throws Exception {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        race(
                runtime,
                runtimeTransaction,
                () -> requestTermination(sessionId),
                lifecycle,
                lifecycleTransaction,
                () -> {
                    assertFalse(entitlement(sessionId));
                    return false;
                }
        );

        assertEquals(
                "TERMINATING",
                sandboxStatus(sessionId)
        );
    }

    @Test
    void runtimeCannotLockSandboxEntitlement() {

        UUID sessionId = reserve();

        assertTrue(activate(sessionId));

        DataAccessException failure = assertThrows(
                DataAccessException.class,
                () -> runtime.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.lock_sandbox_transaction_entitlement(
                            ?, ?, ?
                        )
                        """,
                        Integer.class,
                        userId,
                        authenticationBinding,
                        sessionId
                )
        );

        assertSqlState(failure, "42501");
    }

    // ========================================================
    // Entitlement authorization helpers
    // ========================================================

    private boolean entitlement(UUID sessionId) {

        return entitlement(
                userId,
                authenticationBinding,
                sessionId
        );
    }

    private boolean entitlement(
            UUID authenticatedUserId,
            UUID binding,
            UUID sessionId
    ) {

        var identities = lifecycle.query("""
                SELECT
                    session_id,
                    synthetic_user_id,
                    synthetic_organization_id,
                    synthetic_membership_id,
                    expires_at
                FROM public.lock_sandbox_transaction_entitlement(
                    ?, ?, ?
                )
                """,
                (rs, rowNumber) -> {

                    assertEquals(
                            sessionId,
                            rs.getObject("session_id", UUID.class)
                    );

                    assertNotNull(
                            rs.getObject("synthetic_user_id", UUID.class)
                    );

                    assertNotNull(
                            rs.getObject(
                                    "synthetic_organization_id",
                                    UUID.class
                            )
                    );

                    assertNotNull(
                            rs.getObject(
                                    "synthetic_membership_id",
                                    UUID.class
                            )
                    );

                    assertNotNull(rs.getObject("expires_at"));

                    return rs.getObject("session_id", UUID.class);
                },
                authenticatedUserId,
                binding,
                sessionId
        );

        assertTrue(
                identities.size() <= 1,
                "Entitlement must resolve at most one workspace"
        );

        return !identities.isEmpty();
    }

    private boolean requestTermination(UUID sessionId) {

        Boolean accepted = runtime.queryForObject("""
                SELECT public.request_sandbox_termination(
                    ?, ?, ?
                )
                """,
                Boolean.class,
                userId,
                authenticationBinding,
                sessionId
        );

        assertEquals(Boolean.TRUE, accepted);

        return true;
    }

    // ========================================================
    // Deterministic concurrent execution
    // ========================================================

    private <A, B> A race(
            JdbcTemplate firstJdbc,
            TransactionTemplate firstTransaction,
            Supplier<A> firstOperation,
            JdbcTemplate secondJdbc,
            TransactionTemplate secondTransaction,
            Supplier<B> secondOperation
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> firstBackend =
                new CompletableFuture<>();

        CompletableFuture<Integer> secondBackend =
                new CompletableFuture<>();

        CountDownLatch firstReady =
                new CountDownLatch(1);

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        try {

            Future<A> first = executor.submit(() ->

                    firstTransaction.execute(status -> {

                        firstBackend.complete(
                                backendPid(firstJdbc)
                        );

                        A result = firstOperation.get();

                        firstReady.countDown();

                        await(releaseFirst);

                        return result;
                    })
            );

            await(firstReady);

            Future<B> second = executor.submit(() ->

                    secondTransaction.execute(status -> {

                        secondBackend.complete(
                                backendPid(secondJdbc)
                        );

                        return secondOperation.get();
                    })
            );

            int firstPid = firstBackend.get(
                    10,
                    TimeUnit.SECONDS
            );

            int secondPid = secondBackend.get(
                    10,
                    TimeUnit.SECONDS
            );

            assertNotEquals(firstPid, secondPid);

            awaitDatabaseLock(firstPid, secondPid);

            assertFalse(second.isDone());

            releaseFirst.countDown();

            A firstResult = first.get(
                    30,
                    TimeUnit.SECONDS
            );

            second.get(
                    30,
                    TimeUnit.SECONDS
            );

            return firstResult;

        } finally {

            releaseFirst.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            35,
                            TimeUnit.SECONDS
                    ),
                    "Concurrency workers did not terminate"
            );
        }
    }

    // ========================================================
    // Sandbox and authentication operations
    // ========================================================

    private UUID reserve() {

        UUID sessionId = runtime.queryForObject("""
                SELECT id
                FROM public.reserve_sandbox_session(
                    ?, ?
                )
                """,
                UUID.class,
                userId,
                authenticationBinding
        );

        assertNotNull(sessionId);

        return sessionId;
    }

    private Boolean invalidate() {

        Boolean result = runtime.queryForObject("""
                SELECT
                    public.invalidate_authentication_session(
                        ?, ?, 'LOGOUT'
                    )
                """,
                Boolean.class,
                userId,
                authenticationBinding
        );

        assertEquals(Boolean.TRUE, result);

        return result;
    }

    private boolean activate(UUID sessionId) {

        return Boolean.TRUE.equals(
                lifecycle.queryForObject("""
                        SELECT
                            public.activate_sandbox_session(?)
                        """,
                        Boolean.class,
                        sessionId
                )
        );
    }

    private boolean authenticationValid() {

        return Boolean.TRUE.equals(
                runtime.queryForObject("""
                        SELECT
                            public.validate_authentication_session(
                                ?, ?
                            )
                        """,
                        Boolean.class,
                        userId,
                        authenticationBinding
                )
        );
    }

    private boolean sandboxResolvable(UUID sessionId) {

        return Boolean.TRUE.equals(
                runtime.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM public.resolve_sandbox_session(
                                ?, ?, ?
                            )
                        )
                        """,
                        Boolean.class,
                        userId,
                        authenticationBinding,
                        sessionId
                )
        );
    }

    private String sandboxStatus(UUID sessionId) {

        return admin.queryForObject("""
                SELECT status
                FROM public.sandbox_sessions
                WHERE id = ?
                """,
                String.class,
                sessionId
        );
    }

    private int sandboxCount() {

        return admin.queryForObject("""
                SELECT COUNT(*)
                FROM public.sandbox_sessions
                WHERE user_id = ?
                """,
                Integer.class,
                userId
        );
    }

    // ========================================================
    // Controlled expiration fixture
    //
    // Administrative fixture manipulation is permitted only
    // within the disposable concurrency database.
    // ========================================================

    private void expireAuthenticationFixture() {

        assertConnection(admin, "charron_test");

        var adminDataSource = admin.getDataSource();

        assertNotNull(adminDataSource);

        TransactionTemplate fixtureTransaction =
                transaction(
                        new DataSourceTransactionManager(
                                adminDataSource
                        )
                );

        fixtureTransaction.executeWithoutResult(status -> {

            admin.execute("""
                    ALTER TABLE public.authentication_sessions
                    DISABLE TRIGGER
                        trg_authentication_session_lifecycle
                    """);

            int updated = admin.update("""
                    UPDATE public.authentication_sessions
                    SET authenticated_at =
                            authenticated_at - INTERVAL '31 minutes',
                        last_activity_at =
                            last_activity_at - INTERVAL '31 minutes',
                        expires_at =
                            expires_at - INTERVAL '31 minutes'
                    WHERE id = ?
                      AND invalidated_at IS NULL
                    """,
                    authenticationBinding
            );

            assertEquals(1, updated);

            admin.execute("""
                    ALTER TABLE public.authentication_sessions
                    ENABLE TRIGGER
                        trg_authentication_session_lifecycle
                    """);
        });

        assertFalse(authenticationValid());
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
            int blockedPid
    ) throws InterruptedException {

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(10);

        while (System.nanoTime() < deadline) {

            Boolean blocked = admin.queryForObject("""
                    SELECT ? = ANY(pg_blocking_pids(?))
                    """,
                    Boolean.class,
                    blockingPid,
                    blockedPid
            );

            if (Boolean.TRUE.equals(blocked)) {

                return;
            }

            Thread.sleep(25);
        }

        fail(
                "Expected authentication lock contention "
                        + "was not observed"
        );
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

    // ========================================================
    // Connection and transaction helpers
    // ========================================================

    private DriverManagerDataSource dataSource(
            String username,
            String password
    ) {

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource();

        dataSource.setUrl(DATABASE_URL);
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
            DataSourceTransactionManager manager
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
            Throwable failure,
            String expectedState
    ) {

        Throwable cause = failure;

        while (cause != null) {

            if (cause instanceof SQLException sqlException) {

                assertEquals(
                        expectedState,
                        sqlException.getSQLState()
                );

                return;
            }

            cause = cause.getCause();
        }

        fail(
                "Expected PostgreSQL SQLSTATE "
                        + expectedState,
                failure
        );
    }
}