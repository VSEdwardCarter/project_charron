package com.charron.api.shipment.application;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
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
class RuntimeConcurrencyGeographicPolicyTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GeographicCompatibilityPolicyRepository policyRepository;

    private JdbcTemplate adminJdbcTemplate;

    private UUID organizationId;

    private TenantContext tenantContext;

    @BeforeEach
    void setUp() {

        assertTrue(TenantContextHolder.current().isEmpty());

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

        adminJdbcTemplate =
                new JdbcTemplate(adminDataSource);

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

        organizationId =
                OrganizationTestFixture.create(
                        adminJdbcTemplate
                );

        tenantContext = new TenantContext(
                UUID.randomUUID(),
                organizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );
    }

    // ========================================================
    // Concurrent initial policy creation
    // ========================================================

    @Test
    void competingInitialCreationIsRejectedAfterFirstCommits()
            throws Exception {

        assertTrue(
                executeCompetingSaves(
                        0L,
                        false
                ).isEmpty()
        );

        assertCurrentPolicy(1000.0, 1L);
    }

    @Test
    void competingInitialCreationSucceedsAfterFirstRollsBack()
            throws Exception {

        GeographicCompatibilityPolicySnapshot saved =
                executeCompetingSaves(
                        0L,
                        true
                ).orElseThrow();

        assertEquals(1L, saved.policyRevision());

        assertEquals(
                policy(2000.0),
                saved.policy()
        );

        assertCurrentPolicy(2000.0, 1L);
    }

    // ========================================================
    // Concurrent modification
    // ========================================================

    @Test
    void competingModificationIsRejectedAfterFirstCommits()
            throws Exception {

        GeographicCompatibilityPolicySnapshot original =
                createInitialPolicy();

        assertTrue(
                executeCompetingSaves(
                        original.policyRevision(),
                        false
                ).isEmpty()
        );

        assertCurrentPolicy(1000.0, 2L);
    }

    @Test
    void competingModificationSucceedsAfterFirstRollsBack()
            throws Exception {

        GeographicCompatibilityPolicySnapshot original =
                createInitialPolicy();

        GeographicCompatibilityPolicySnapshot saved =
                executeCompetingSaves(
                        original.policyRevision(),
                        true
                ).orElseThrow();

        assertEquals(2L, saved.policyRevision());

        assertEquals(
                policy(2000.0),
                saved.policy()
        );

        assertCurrentPolicy(2000.0, 2L);
    }

    // ========================================================
    // Competing policy operations
    // ========================================================

    private Optional<GeographicCompatibilityPolicySnapshot>
    executeCompetingSaves(
            long expectedRevision,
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

                TenantContextHolder.establish(
                        tenantContext
                );

                try {

                    transaction().executeWithoutResult(
                            status -> {

                                firstBackend.complete(
                                        backendPid()
                                );

                                GeographicCompatibilityPolicySnapshot saved =
                                        policyRepository.save(
                                                organizationId,
                                                policy(1000.0),
                                                expectedRevision
                                        ).orElseThrow();

                                assertEquals(
                                        expectedRevision + 1,
                                        saved.policyRevision()
                                );

                                firstReady.countDown();

                                await(releaseFirst);

                                if (rollbackFirst) {

                                    status.setRollbackOnly();
                                }
                            }
                    );

                } finally {

                    TenantContextHolder.clear();
                }
            });

            await(firstReady);

            Future<Optional<GeographicCompatibilityPolicySnapshot>>
                    second = executor.submit(
                    () -> inTenantTransaction(() -> {

                        secondBackend.complete(
                                backendPid()
                        );

                        return policyRepository.save(
                                organizationId,
                                policy(2000.0),
                                expectedRevision
                        );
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

            awaitDatabaseLock(
                    firstPid,
                    secondPid
            );

            assertFalse(
                    second.isDone(),
                    "Competing policy save must await the database lock"
            );

            releaseFirst.countDown();

            first.get(
                    30,
                    TimeUnit.SECONDS
            );

            return second.get(
                    30,
                    TimeUnit.SECONDS
            );

        } finally {

            releaseFirst.countDown();

            shutdown(executor);
        }
    }

    // ========================================================
    // Database lock verification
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
                "Expected PostgreSQL geographic policy lock "
                        + "contention was not observed"
        );
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(
                    latch.await(20, TimeUnit.SECONDS),
                    "Concurrent policy operation timed out"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Concurrent policy operation interrupted",
                    exception
            );
        }
    }

    private void shutdown(
            ExecutorService executor
    ) throws InterruptedException {

        executor.shutdownNow();

        assertTrue(
                executor.awaitTermination(
                        30,
                        TimeUnit.SECONDS
                ),
                "Concurrency workers failed to terminate"
        );
    }

    // ========================================================
    // Policy fixtures
    // ========================================================

    private GeographicCompatibilityPolicy policy(
            double maximumAdditionalDistance
    ) {

        return new GeographicCompatibilityPolicy(
                organizationId,
                OptionalDouble.of(
                        maximumAdditionalDistance
                ),
                OptionalDouble.empty(),
                OptionalDouble.empty(),
                OptionalDouble.empty()
        );
    }

    private GeographicCompatibilityPolicySnapshot createInitialPolicy() {

        return inTenantTransaction(() ->
                policyRepository.save(
                        organizationId,
                        policy(500.0),
                        0L
                ).orElseThrow()
        );
    }

    private void assertCurrentPolicy(
            double expectedDistance,
            long expectedRevision
    ) {

        GeographicCompatibilityPolicySnapshot current =
                inTenantTransaction(() ->
                        policyRepository.findByOrganizationId(
                                organizationId
                        ).orElseThrow()
                );

        assertEquals(
                expectedRevision,
                current.policyRevision()
        );

        assertEquals(
                policy(expectedDistance),
                current.policy()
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

    private <T> T inTenantTransaction(
            Supplier<T> operation
    ) {

        TenantContextHolder.establish(
                tenantContext
        );

        try {

            return transaction().execute(
                    status -> operation.get()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }
}