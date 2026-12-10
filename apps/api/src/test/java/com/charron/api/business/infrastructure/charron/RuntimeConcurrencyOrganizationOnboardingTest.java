package com.charron.api.business.infrastructure.charron;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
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
        "concurrency-test"
})
class RuntimeConcurrencyOrganizationOnboardingTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbcTemplate;

    private UUID userId;

    private UUID authorizationId;

    private String firstOrganizationName;

    private String secondOrganizationName;

    // ========================================================
    // Disposable database fixtures
    // ========================================================

    @BeforeEach
    void setUp() {

        assertEquals(
                "charron_test_concurrency",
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

        DriverManagerDataSource adminDataSource =
                new DriverManagerDataSource();

        adminDataSource.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/"
                        + "charron_test_concurrency"
        );

        adminDataSource.setUsername("charron_test");
        adminDataSource.setPassword("charron_test_only");

        adminJdbcTemplate = new JdbcTemplate(adminDataSource);

        assertEquals(
                "charron_test_concurrency",
                adminJdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test",
                adminJdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        userId = UUID.randomUUID();

        authorizationId = UUID.randomUUID();

        firstOrganizationName =
                "Concurrent First " + UUID.randomUUID();

        secondOrganizationName =
                "Concurrent Second " + UUID.randomUUID();

        adminJdbcTemplate.update("""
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
                "Concurrency Test User"
        );

        adminJdbcTemplate.update("""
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

        // The entire disposable database is removed
        // after the concurrency suite finishes.
    }

    // ========================================================
    // Concurrent authorization consumption
    // ========================================================

    @Test
    void preventsConcurrentAuthorizationReuse()
            throws Exception {

        executeConcurrentCreation(false);

        assertEquals(
                1,
                organizationCount(firstOrganizationName)
        );

        assertEquals(
                0,
                organizationCount(secondOrganizationName)
        );

        assertEquals(1, membershipCount());

        assertAuthorizationConsumedBy(
                firstOrganizationName
        );
    }

    @Test
    void permitsCreationAfterConcurrentRollback()
            throws Exception {

        executeConcurrentCreation(true);

        assertEquals(
                0,
                organizationCount(firstOrganizationName)
        );

        assertEquals(
                1,
                organizationCount(secondOrganizationName)
        );

        assertEquals(1, membershipCount());

        assertAuthorizationConsumedBy(
                secondOrganizationName
        );
    }

    // ========================================================
    // Concurrent execution
    // ========================================================

    private void executeConcurrentCreation(
            boolean rollbackFirst
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch firstReady =
                new CountDownLatch(1);

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        CompletableFuture<Integer> firstBackend =
                new CompletableFuture<>();

        CompletableFuture<Integer> secondBackend =
                new CompletableFuture<>();

        try {

            Future<?> first = executor.submit(() -> {

                transaction().executeWithoutResult(status -> {

                    firstBackend.complete(backendPid());

                    createOrganization(
                            firstOrganizationName
                    );

                    firstReady.countDown();

                    await(releaseFirst);

                    if (rollbackFirst) {

                        status.setRollbackOnly();
                    }
                });
            });

            await(firstReady);

            Future<UUID> second = executor.submit(() ->

                    transaction().execute(status -> {

                        secondBackend.complete(
                                backendPid()
                        );

                        return createOrganization(
                                secondOrganizationName
                        );
                    })
            );

            int firstPid =
                    firstBackend.get(
                            10,
                            TimeUnit.SECONDS
                    );

            int secondPid =
                    secondBackend.get(
                            10,
                            TimeUnit.SECONDS
                    );

            assertNotEquals(firstPid, secondPid);

            awaitDatabaseLock(firstPid, secondPid);

            assertFalse(second.isDone());

            releaseFirst.countDown();

            first.get(30, TimeUnit.SECONDS);

            if (rollbackFirst) {

                assertNotNull(
                        second.get(30, TimeUnit.SECONDS)
                );

            } else {

                ExecutionException failure =
                        assertThrows(
                                ExecutionException.class,
                                () -> second.get(
                                        30,
                                        TimeUnit.SECONDS
                                )
                        );

                assertAuthorizationDenied(failure);
            }

        } finally {

            releaseFirst.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Concurrency workers failed to terminate"
            );
        }
    }

    // ========================================================
    // Database operations
    // ========================================================

    private UUID createOrganization(String name) {

        return jdbcTemplate.queryForObject("""
                SELECT public.create_organization(
                    ?,
                    ?,
                    jsonb_build_object(
                        'legalName', CAST(? AS TEXT),
                        'businessStructure', 'LLC',
                        'countryCode', 'US'
                    ),
                    '[]'::JSONB
                )
                """,
                UUID.class,
                userId,
                name,
                name
        );
    }

    private int organizationCount(String name) {

        return adminJdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM public.organizations
                WHERE name = ?
                """,
                Integer.class,
                name
        );
    }

    private int membershipCount() {

        return adminJdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM public.organization_memberships
                WHERE user_id = ?
                  AND role = 'OWNER'
                  AND status = 'ACTIVE'
                """,
                Integer.class,
                userId
        );
    }

    private void assertAuthorizationConsumedBy(
            String organizationName
    ) {

        Boolean consumed = adminJdbcTemplate.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM
                        public.organization_creation_authorizations a
                    JOIN public.organizations o
                      ON o.id = a.organization_id
                    WHERE a.id = ?
                      AND a.user_id = ?
                      AND a.consumed_at IS NOT NULL
                      AND a.revoked_at IS NULL
                      AND o.name = ?
                )
                """,
                Boolean.class,
                authorizationId,
                userId,
                organizationName
        );

        assertTrue(Boolean.TRUE.equals(consumed));

        assertFalse(
                Boolean.TRUE.equals(
                        jdbcTemplate.queryForObject("""
                                SELECT
                                    public.can_create_organization(?)
                                """,
                                Boolean.class,
                                userId
                        )
                )
        );
    }

    // ========================================================
    // Lock observation
    // ========================================================

    private int backendPid() {

        return jdbcTemplate.queryForObject(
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

            Boolean blocked =
                    adminJdbcTemplate.queryForObject("""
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
                "Expected PostgreSQL authorization "
                        + "lock contention was not observed"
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
    // Authorization failure validation
    // ========================================================

    private void assertAuthorizationDenied(
            ExecutionException failure
    ) {

        DataAccessException exception =
                assertInstanceOf(
                        DataAccessException.class,
                        failure.getCause()
                );

        Throwable cause = exception;

        while (cause != null) {

            if (cause instanceof SQLException sqlException) {

                assertEquals(
                        "42501",
                        sqlException.getSQLState()
                );

                assertTrue(
                        sqlException.getMessage().contains(
                                "Organization creation authorization"
                        )
                );

                return;
            }

            cause = cause.getCause();
        }

        fail(
                "Expected database authorization violation",
                exception
        );
    }

    // ========================================================
    // Transaction isolation
    // ========================================================

    private TransactionTemplate transaction() {

        TransactionTemplate template =
                new TransactionTemplate(
                        transactionManager
                );

        template.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        template.setTimeout(30);

        return template;
    }
}