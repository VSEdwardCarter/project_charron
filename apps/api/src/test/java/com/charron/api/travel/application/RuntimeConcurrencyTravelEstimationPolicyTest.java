package com.charron.api.travel.application;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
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
class RuntimeConcurrencyTravelEstimationPolicyTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private TravelEstimationPolicyRepository repository;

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

        var source = new DriverManagerDataSource();

        source.setUrl(

                "jdbc:postgresql://127.0.0.1:5435/"
                        + "charron_test_concurrency"
        );

        source.setUsername("charron_test");

        source.setPassword("charron_test_only");

        adminJdbcTemplate =
                new JdbcTemplate(source);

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

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (

                adminJdbcTemplate == null

                        || organizationId == null

        ) {

            return;
        }

        adminJdbcTemplate.update("""
                DELETE FROM public.travel_estimation_policies
                WHERE organization_id = ?
                """,

                organizationId
        );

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

        adminJdbcTemplate.update("""
                DELETE FROM public.organizations
                WHERE id = ?
                """,
                organizationId
        );
    }

    // ========================================================
    // Competing initial creations and modifications
    // ========================================================

    @ParameterizedTest(
            name = "Expected revision {0}; rollback first={1}"
    )
    @CsvSource({
            "0, false",
            "0, true",
            "1, false",
            "1, true"
    })
    void enforcesConcurrentPolicyRevisionControl(

            long expectedRevision,

            boolean rollbackFirst

    ) throws Exception {

        if (expectedRevision == 1L) {

            var initial = inTenantTransaction(() ->

                    repository.save(

                            organizationId,

                            policy(8.0),

                            0L

                    ).orElseThrow()
            );

            assertEquals(
                    1L,
                    initial.policyRevision()
            );
        }

        var second = executeCompetingSaves(

                expectedRevision,

                rollbackFirst
        );

        double expectedSpeed =
                rollbackFirst ? 12.0 : 10.0;

        long resultingRevision =
                expectedRevision + 1L;

        if (rollbackFirst) {

            var saved = second.orElseThrow();

            assertEquals(

                    resultingRevision,

                    saved.policyRevision()
            );

            assertEquals(

                    policy(expectedSpeed),

                    saved.policy()
            );

        } else {

            assertTrue(

                    second.isEmpty(),

                    "A competing save with a stale revision "
                            + "must not overwrite the first save"
            );
        }

        var current = inTenantTransaction(() ->

                repository.findByOrganizationId(
                        organizationId
                ).orElseThrow()
        );

        assertEquals(

                resultingRevision,

                current.policyRevision()
        );

        assertEquals(

                policy(expectedSpeed),

                current.policy()
        );
    }

    // ========================================================
    // Concurrent transaction execution
    // ========================================================

    private Optional<TravelEstimationPolicySnapshot>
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

                                var saved = repository.save(

                                        organizationId,

                                        policy(10.0),

                                        expectedRevision

                                ).orElseThrow();

                                assertEquals(

                                        expectedRevision + 1L,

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

            Future<Optional<TravelEstimationPolicySnapshot>>
                    second = executor.submit(

                    () -> inTenantTransaction(() -> {

                        secondBackend.complete(
                                backendPid()
                        );

                        return repository.save(

                                organizationId,

                                policy(12.0),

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

                    "Competing save must await "
                            + "the PostgreSQL lock"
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
    // PostgreSQL lock verification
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

                "Expected PostgreSQL travel estimation "
                        + "policy lock contention was not observed"
        );
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(

                    latch.await(
                            20,
                            TimeUnit.SECONDS
                    ),

                    "Concurrent travel policy operation timed out"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(

                    "Concurrent travel policy operation interrupted",

                    exception
            );
        }
    }

    // ========================================================
    // Fixtures and transaction helpers
    // ========================================================

    private TravelEstimationPolicy policy(

            double minimumSpeed

    ) {

        return new TravelEstimationPolicy(

                organizationId,

                Optional.of(

                        new TravelEstimationPolicy.Parameters(

                                minimumSpeed,

                                20.0,

                                1.1,

                                1.6
                        )
                )
        );
    }

    private TransactionTemplate transaction() {

        var template = new TransactionTemplate(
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