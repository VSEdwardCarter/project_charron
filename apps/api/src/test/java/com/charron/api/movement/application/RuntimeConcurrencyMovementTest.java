package com.charron.api.movement.application;

import com.charron.api.movement.domain.*;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
class RuntimeConcurrencyMovementTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementManifestRepository manifestRepository;

    @Autowired
    private MovementManifestService manifestService;

    @Autowired
    private ManifestLifecycleService lifecycleService;

    @Autowired
    private ManifestLifecycleEventRepository eventRepository;

    @Autowired
    private MovementQualityVerificationService verificationService;

    @Autowired
    private MovementQualityVerificationRepository verificationRepository;

    @Autowired
    private MovementDispatchAuthorizationService authorizationService;

    @Autowired
    private MovementDispatchAuthorizationRepository authorizationRepository;

    private JdbcTemplate adminJdbcTemplate;

    private UUID organizationId;

    private TenantContext tenantContext;

    // ========================================================
    // Disposable database fixture
    // ========================================================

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

        organizationId =
                OrganizationTestFixture.create(adminJdbcTemplate);

        tenantContext = new TenantContext(
                UUID.randomUUID(),
                organizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );

        // No row-level cleanup is performed.
        // The entire disposable database is removed
        // after the concurrency suite finishes.
    }

    // ========================================================
    // Manifest issuance concurrency
    // ========================================================

    @Test
    void databaseRejectsConcurrentDuplicateIssuance()
            throws Exception {

        Movement movement = createMovement();

        MovementManifest manifest =
                generateReviewedManifest(movement.id());

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeConcurrentOperations(
                        () -> directIssue(manifest.id()),
                        () -> directIssue(manifest.id()),
                        false
                )
        );

        assertLifecycleConstraintViolation(failure);

        assertEquals(
                ManifestStatus.ISSUED,
                manifestStatus(manifest.id())
        );

        assertEquals(2, lifecycleEventCount(manifest.id()));

        assertEquals(1L, issuedManifestCount(movement.id()));
    }

    @Test
    void databaseRejectsConcurrentCompetingManifestIssuance()
            throws Exception {

        Movement movement = createMovement();

        MovementManifest older =
                generateReviewedManifest(movement.id());

        MovementManifest newer =
                generateReviewedManifest(movement.id());

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeConcurrentOperations(
                        () -> directIssue(older.id()),
                        () -> directIssue(newer.id()),
                        false
                )
        );

        assertLifecycleConstraintViolation(failure);

        assertEquals(
                ManifestStatus.ISSUED,
                manifestStatus(older.id())
        );

        assertEquals(
                ManifestStatus.REVIEWED,
                manifestStatus(newer.id())
        );

        assertEquals(1L, issuedManifestCount(movement.id()));
    }

    @Test
    void independentMovementsCanBeIssuedConcurrently()
            throws Exception {

        Movement firstMovement = createMovement();
        Movement secondMovement = createMovement();

        MovementManifest firstManifest =
                generateReviewedManifest(firstMovement.id());

        MovementManifest secondManifest =
                generateReviewedManifest(secondMovement.id());

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch firstReady =
                new CountDownLatch(1);

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        try {

            Future<?> first = executor.submit(
                    () -> inTenantTransaction(() -> {

                        directIssue(firstManifest.id());

                        firstReady.countDown();

                        await(releaseFirst);

                        return null;
                    })
            );

            await(firstReady);

            Future<?> second = executor.submit(
                    () -> inTenantTransaction(() -> {

                        directIssue(secondManifest.id());

                        return null;
                    })
            );

            // Second movement must complete while
            // the first movement transaction remains open.

            second.get(10, TimeUnit.SECONDS);

            assertFalse(first.isDone());

            releaseFirst.countDown();

            first.get(30, TimeUnit.SECONDS);

            assertEquals(
                    ManifestStatus.ISSUED,
                    manifestStatus(firstManifest.id())
            );

            assertEquals(
                    ManifestStatus.ISSUED,
                    manifestStatus(secondManifest.id())
            );

        } finally {

            releaseFirst.countDown();

            shutdown(executor);
        }
    }

    // ========================================================
    // Operational changes before issuance
    // ========================================================

    @Test
    void rejectsIssuanceAfterConcurrentModificationCommits()
            throws Exception {

        Movement movement = createMovement();

        MovementManifest manifest =
                generateReviewedManifest(movement.id());

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeConcurrentOperations(
                        () -> changeDestination(
                                movement.id(),
                                "Houston, TX"
                        ),
                        () -> issue(manifest.id()),
                        false
                )
        );

        assertInstanceOf(
                ManifestFreshnessConflictException.class,
                failure.getCause()
        );

        assertEquals(
                ManifestStatus.REVIEWED,
                manifestStatus(manifest.id())
        );

        assertEquals(1, lifecycleEventCount(manifest.id()));

        assertTrue(
                inTenantTransaction(() ->
                        manifestService.assessFreshness(
                                organizationId,
                                manifest.id()
                        ).isStale()
                )
        );
    }

    @Test
    void permitsIssuanceAfterConcurrentModificationRollsBack()
            throws Exception {

        Movement movement = createMovement();

        MovementManifest manifest =
                generateReviewedManifest(movement.id());

        long originalRevision =
                currentRevision(movement.id());

        executeConcurrentOperations(
                () -> changeDestination(
                        movement.id(),
                        "Houston, TX"
                ),
                () -> issue(manifest.id()),
                true
        );

        assertEquals(
                ManifestStatus.ISSUED,
                manifestStatus(manifest.id())
        );

        assertEquals(2, lifecycleEventCount(manifest.id()));

        assertEquals(
                originalRevision,
                currentRevision(movement.id())
        );
    }

    // ========================================================
    // Operational changes before quality verification
    // ========================================================

    @Test
    void rejectsVerificationAfterConcurrentModificationCommits()
            throws Exception {

        Movement movement = createMovement();

        MovementManifest manifest =
                generateIssuedManifest(movement.id());

        long originalRevision =
                currentRevision(movement.id());

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeConcurrentOperations(
                        () -> changeDestination(
                                movement.id(),
                                "Houston, TX"
                        ),
                        () -> completeVerification(
                                movement.id(),
                                manifest.id(),
                                originalRevision
                        ),
                        false
                )
        );

        var conflict = assertInstanceOf(
                QualityVerificationRevisionConflictException.class,
                failure.getCause()
        );

        assertEquals(
                originalRevision,
                conflict.getExpectedRevision()
        );

        assertEquals(
                originalRevision + 1,
                conflict.getCurrentRevision()
        );

        assertFalse(
                inTenantTransaction(() ->
                        verificationRepository.existsByManifestId(
                                organizationId,
                                manifest.id()
                        )
                )
        );
    }

    @Test
    void permitsVerificationAfterConcurrentModificationRollsBack()
            throws Exception {

        Movement movement = createMovement();

        MovementManifest manifest =
                generateIssuedManifest(movement.id());

        long originalRevision =
                currentRevision(movement.id());

        executeConcurrentOperations(
                () -> changeDestination(
                        movement.id(),
                        "Houston, TX"
                ),
                () -> completeVerification(
                        movement.id(),
                        manifest.id(),
                        originalRevision
                ),
                true
        );

        assertEquals(
                originalRevision,
                currentRevision(movement.id())
        );

        assertTrue(
                inTenantTransaction(() ->
                        verificationRepository
                                .existsForCurrentOperationalRevision(
                                        organizationId,
                                        manifest.id()
                                )
                )
        );
    }

    // ========================================================
    // Operational changes before dispatch authorization
    // ========================================================

    @Test
    void rejectsAuthorizationAfterConcurrentModificationCommits()
            throws Exception {

        Movement movement = createMovement();

        MovementManifest manifest =
                generateIssuedManifest(movement.id());

        long originalRevision =
                currentRevision(movement.id());

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeConcurrentOperations(
                        () -> changeDestination(
                                movement.id(),
                                "Houston, TX"
                        ),
                        () -> authorizationService.authorize(
                                organizationId,
                                movement.id(),
                                manifest.id(),
                                tenantContext.userId(),
                                originalRevision,
                                "Concurrent authorization review"
                        ),
                        false
                )
        );

        var conflict = assertInstanceOf(
                DispatchAuthorizationConflictException.class,
                failure.getCause()
        );

        assertEquals(
                "OPERATIONAL_REVISION_CHANGED",
                conflict.getCode()
        );

        assertEquals(
                originalRevision + 1,
                currentRevision(movement.id())
        );

        assertTrue(
                inTenantTransaction(() ->
                        authorizationRepository.findByMovementId(
                                organizationId,
                                movement.id()
                        ).isEmpty()
                )
        );
    }

    // ========================================================
    // Revision consistency
    // ========================================================

    @Test
    void concurrentOperationalChangesDoNotLoseRevisionIncrements()
            throws Exception {

        Movement movement = createMovement();

        long originalRevision =
                currentRevision(movement.id());

        executeConcurrentOperations(
                () -> changeDestination(
                        movement.id(),
                        "Houston, TX"
                ),
                () -> changeDestination(
                        movement.id(),
                        "Austin, TX"
                ),
                false
        );

        assertEquals(
                originalRevision + 2,
                currentRevision(movement.id())
        );

        assertEquals(
                "Austin, TX",
                inTenantTransaction(() ->
                        movementRepository.findById(
                                organizationId,
                                movement.id()
                        ).orElseThrow().destination()
                )
        );
    }

    // ========================================================
    // Fixture helpers
    // ========================================================

    private Movement createMovement() {

        return inTenantTransaction(() -> {

            Movement movement = Movement.plan(
                    "TEST-RUNTIME-CONCURRENT-" + UUID.randomUUID(),
                    "Denver, CO",
                    "Dallas, TX",
                    Instant.parse("2027-01-01T08:00:00Z"),
                    Instant.parse("2027-01-02T08:00:00Z")
            );

            movementRepository.save(
                    organizationId,
                    movement
            );

            return movement;
        });
    }

    private MovementManifest generateReviewedManifest(
            UUID movementId
    ) {

        return inTenantTransaction(() -> {

            MovementManifest manifest =
                    manifestService.generateAndPersist(
                            organizationId,
                            movementId
                    );

            lifecycleService.review(
                    organizationId,
                    manifest.id(),
                    tenantContext.userId(),
                    "Restricted concurrency review"
            );

            return manifest;
        });
    }

    private MovementManifest generateIssuedManifest(
            UUID movementId
    ) {

        MovementManifest manifest =
                generateReviewedManifest(movementId);

        inTenantTransaction(() -> {

            issue(manifest.id());

            return null;
        });

        return manifest;
    }

    private void issue(UUID manifestId) {

        lifecycleService.issue(
                organizationId,
                manifestId,
                tenantContext.userId(),
                "Restricted concurrency issuance"
        );
    }

    private void directIssue(UUID manifestId) {

        eventRepository.save(
                organizationId,
                new ManifestLifecycleEvent(
                        UUID.randomUUID(),
                        manifestId,
                        ManifestStatus.REVIEWED,
                        ManifestStatus.ISSUED,
                        tenantContext.userId(),
                        Instant.now().truncatedTo(
                                ChronoUnit.MICROS
                        ),
                        "Direct concurrent database issuance"
                )
        );
    }

    private void completeVerification(
            UUID movementId,
            UUID manifestId,
            long expectedRevision
    ) {

        verificationService.complete(
                organizationId,
                movementId,
                manifestId,
                tenantContext.userId(),
                expectedRevision,
                true, true, true,
                true, true, true,
                "Restricted concurrency verification"
        );
    }

    private void changeDestination(
            UUID movementId,
            String destination
    ) {

        assertEquals(
                1,
                jdbcTemplate.update("""
                        UPDATE movements
                        SET destination = ?,
                            updated_at = GREATEST(
                                clock_timestamp(),
                                created_at,
                                updated_at
                            )
                        WHERE id = ?
                        """,
                        destination,
                        movementId
                )
        );
    }

    private long currentRevision(UUID movementId) {

        return inTenantTransaction(() ->
                movementRepository.findOperationalRevision(
                        organizationId,
                        movementId
                ).orElseThrow()
        );
    }

    private ManifestStatus manifestStatus(UUID manifestId) {

        return inTenantTransaction(() ->
                lifecycleService.getLifecycle(
                        organizationId,
                        manifestId
                ).status()
        );
    }

    private int lifecycleEventCount(UUID manifestId) {

        return inTenantTransaction(() ->
                eventRepository.findByManifestId(
                        organizationId,
                        manifestId
                ).size()
        );
    }

    private long issuedManifestCount(UUID movementId) {

        return inTenantTransaction(() ->
                manifestRepository.findByMovementId(
                                organizationId,
                                movementId
                        )
                        .stream()
                        .filter(manifest ->
                                lifecycleService.getLifecycle(
                                        organizationId,
                                        manifest.id()
                                ).isIssued()
                        )
                        .count()
        );
    }

    // ========================================================
    // Constraint validation
    // ========================================================

    private void assertLifecycleConstraintViolation(
            ExecutionException failure
    ) {

        var conflict = assertInstanceOf(
                DataIntegrityViolationException.class,
                failure.getCause()
        );

        Throwable cause = conflict;

        while (cause != null) {

            if (cause instanceof java.sql.SQLException sql) {

                assertEquals("23514", sql.getSQLState());

                return;
            }

            cause = cause.getCause();
        }

        fail("Expected database constraint violation", conflict);
    }

    // ========================================================
    // Concurrent execution
    // ========================================================

    private void executeConcurrentOperations(
            Runnable firstOperation,
            Runnable secondOperation,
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

                TenantContextHolder.establish(tenantContext);

                try {

                    transaction().executeWithoutResult(status -> {

                        firstBackend.complete(backendPid());

                        firstOperation.run();

                        firstReady.countDown();

                        await(releaseFirst);

                        if (rollbackFirst) {
                            status.setRollbackOnly();
                        }
                    });

                } finally {

                    TenantContextHolder.clear();
                }
            });

            await(firstReady);

            Future<?> second = executor.submit(
                    () -> inTenantTransaction(() -> {

                        secondBackend.complete(backendPid());

                        secondOperation.run();

                        return null;
                    })
            );

            int firstPid =
                    firstBackend.get(10, TimeUnit.SECONDS);

            int secondPid =
                    secondBackend.get(10, TimeUnit.SECONDS);

            assertNotEquals(firstPid, secondPid);

            awaitDatabaseLock(firstPid, secondPid);

            assertFalse(second.isDone());

            releaseFirst.countDown();

            first.get(30, TimeUnit.SECONDS);

            second.get(30, TimeUnit.SECONDS);

        } finally {

            releaseFirst.countDown();

            shutdown(executor);
        }
    }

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

        fail("Expected PostgreSQL lock contention was not observed");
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
    // Transaction isolation
    // ========================================================

    private TransactionTemplate transaction() {

        TransactionTemplate template =
                new TransactionTemplate(transactionManager);

        template.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        template.setTimeout(30);

        return template;
    }

    private <T> T inTenantTransaction(Supplier<T> operation) {

        TenantContextHolder.establish(tenantContext);

        try {

            return transaction().execute(status ->
                    operation.get()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }
}