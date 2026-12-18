package com.charron.api.handling.application;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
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

import java.time.Duration;

import java.util.Map;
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
class RuntimeConcurrencyHandlingProfileTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private HandlingProfileRepository handlingProfileRepository;

    private JdbcTemplate adminJdbcTemplate;

    private UUID organizationId;

    private TenantContext tenantContext;

    // ========================================================
    // Test setup
    // ========================================================

    @BeforeEach
    void setUp() {

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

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

        adminDataSource.setUsername(
                "charron_test"
        );

        adminDataSource.setPassword(
                "charron_test_only"
        );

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

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        // Concurrency fixtures remain within the disposable
        // concurrency database until its next lifecycle reset.
    }

    // ========================================================
    // Concurrent initial creation
    // ========================================================

    @Test
    void competingInitialCreationIsRejectedAfterFirstCommits()
            throws Exception {

        var competing = executeCompetingSaves(
                0L,
                false
        );

        assertTrue(competing.isEmpty());

        assertCurrentProfile(
                600,
                900,
                1L
        );
    }

    @Test
    void competingInitialCreationSucceedsAfterFirstRollsBack()
            throws Exception {

        var competing = executeCompetingSaves(
                0L,
                true
        ).orElseThrow();

        assertEquals(
                1L,
                competing.profileRevision()
        );

        assertEquals(

                configuration(1200, 1800),

                competing.configuration()
        );

        assertCurrentProfile(
                1200,
                1800,
                1L
        );
    }

    // ========================================================
    // Concurrent modification
    // ========================================================

    @Test
    void competingModificationIsRejectedAfterFirstCommits()
            throws Exception {

        var original = createInitialProfile();

        var competing = executeCompetingSaves(

                original.profileRevision(),

                false
        );

        assertTrue(competing.isEmpty());

        var current = assertCurrentProfile(
                600,
                900,
                2L
        );

        assertEquals(
                original.profileId(),
                current.profileId()
        );
    }

    @Test
    void competingModificationSucceedsAfterFirstRollsBack()
            throws Exception {

        var original = createInitialProfile();

        var competing = executeCompetingSaves(

                original.profileRevision(),

                true

        ).orElseThrow();

        assertEquals(
                2L,
                competing.profileRevision()
        );

        assertEquals(

                configuration(1200, 1800),

                competing.configuration()
        );

        assertEquals(
                original.profileId(),
                competing.profileId()
        );

        assertCurrentProfile(
                1200,
                1800,
                2L
        );
    }

    // ========================================================
    // Competing profile operations
    // ========================================================

    private Optional<HandlingProfileSnapshot>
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

                                var saved =
                                        handlingProfileRepository.save(

                                                organizationId,

                                                configuration(
                                                        600,
                                                        900
                                                ),

                                                expectedRevision

                                        ).orElseThrow();

                                assertEquals(

                                        expectedRevision + 1,

                                        saved.profileRevision()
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

            Future<Optional<HandlingProfileSnapshot>>
                    second = executor.submit(
                    () -> inTenantTransaction(() -> {

                        secondBackend.complete(
                                backendPid()
                        );

                        return handlingProfileRepository.save(

                                organizationId,

                                configuration(
                                        1200,
                                        1800
                                ),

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

            assertNotEquals(
                    firstPid,
                    secondPid
            );

            awaitDatabaseLock(
                    firstPid,
                    secondPid
            );

            assertFalse(

                    second.isDone(),

                    "Competing profile save must await "
                            + "the database lock"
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
                    adminJdbcTemplate.queryForObject(

                            """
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
                "Expected PostgreSQL handling profile lock "
                        + "contention was not observed"
        );
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(

                    latch.await(
                            20,
                            TimeUnit.SECONDS
                    ),

                    "Concurrent handling profile operation timed out"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(

                    "Concurrent handling profile "
                            + "operation interrupted",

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
    // Profile fixtures
    // ========================================================

    private HandlingProfileConfiguration configuration(

            long minimumSeconds,

            long maximumSeconds

    ) {

        return HandlingProfileConfiguration.organizationDefault(

                organizationId,

                Map.of(

                        Activity.LOADING,

                        new DurationRange(

                                Duration.ofSeconds(
                                        minimumSeconds
                                ),

                                Duration.ofSeconds(
                                        maximumSeconds
                                )
                        )
                )
        );
    }

    private HandlingProfileSnapshot createInitialProfile() {

        return inTenantTransaction(() ->

                handlingProfileRepository.save(

                        organizationId,

                        configuration(300, 600),

                        0L

                ).orElseThrow()
        );
    }

    private HandlingProfileSnapshot assertCurrentProfile(

            long minimumSeconds,

            long maximumSeconds,

            long expectedRevision

    ) {

        var current = inTenantTransaction(() ->

                handlingProfileRepository.findByScope(

                        organizationId,

                        Optional.empty()

                ).orElseThrow()
        );

        assertEquals(

                expectedRevision,

                current.profileRevision()
        );

        assertEquals(

                configuration(
                        minimumSeconds,
                        maximumSeconds
                ),

                current.configuration()
        );

        return current;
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