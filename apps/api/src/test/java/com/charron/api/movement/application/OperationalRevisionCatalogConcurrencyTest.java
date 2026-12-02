package com.charron.api.movement.application;

import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementEquipmentRole;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class OperationalRevisionCatalogConcurrencyTest {

    private UUID organizationId;


    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementEquipmentAssignmentService assignmentService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Movement movement;

    private UUID equipmentId;

    @BeforeEach
    void setUp() {
        organizationId = OrganizationTestFixture.create(jdbcTemplate);

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        movement = Movement.plan(
                "TEST-CATALOG-CONCURRENT-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        equipmentId = UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment (
                            organization_id,
                            id,
                            name,
                            category
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                        organizationId,
                        equipmentId,
                        "Original Catalog Trailer",
                        "TRAILER"
                )
        );
    }

    private TransactionTemplate transaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        transaction.setTimeout(30);

        return transaction;
    }

    private long currentOperationalRevision() {

        return jdbcTemplate.queryForObject(
                """
                SELECT operational_revision
                FROM movements
                WHERE id = ?
                """,
                Long.class,
                movement.id()
        );
    }

    private void assignEquipment() {

        assignmentService.assign(
                organizationId,
                movement.id(),
                equipmentId,
                MovementEquipmentRole.CARGO_CARRIER
        );
    }

    private void modifyEquipment() {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE equipment
                        SET name = ?
                        WHERE id = ?
                        """,
                        "Modified Catalog Trailer",
                        equipmentId
                )
        );
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(
                    latch.await(15, TimeUnit.SECONDS),
                    "Timed out waiting for concurrent operation"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Concurrent operation interrupted",
                    exception
            );
        }
    }

    private boolean awaitModificationOrDatabaseLock(
            CountDownLatch modificationExecuted,
            int backendPid
    ) throws InterruptedException {

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(10);

        while (System.nanoTime() < deadline) {

            if (modificationExecuted.getCount() == 0) {

                return false;
            }

            Boolean blocked = jdbcTemplate.queryForObject(
                    """
                    SELECT cardinality(
                        pg_blocking_pids(?)
                    ) > 0
                    """,
                    Boolean.class,
                    backendPid
            );

            if (Boolean.TRUE.equals(blocked)) {

                return true;
            }

            Thread.sleep(25);
        }

        throw new AssertionError(
                "Catalog modification neither completed "
                        + "nor encountered database lock contention"
        );
    }

    // ========================================================
    // Sequential control test
    // ========================================================

    @Test
    void sequentialCatalogModificationIncrementsMovementRevision() {

        long initialRevision =
                currentOperationalRevision();

        assignEquipment();

        long assignedRevision =
                currentOperationalRevision();

        assertEquals(
                initialRevision + 1,
                assignedRevision
        );

        modifyEquipment();

        assertEquals(
                assignedRevision + 1,
                currentOperationalRevision()
        );
    }

    // ========================================================
    // Concurrent assignment and catalog modification
    // ========================================================

    @Test
    void concurrentCatalogModificationDoesNotMissNewAssignment()
            throws Exception {

        long initialRevision =
                currentOperationalRevision();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch assignmentInserted =
                new CountDownLatch(1);

        CountDownLatch releaseAssignment =
                new CountDownLatch(1);

        CountDownLatch modificationExecuted =
                new CountDownLatch(1);

        CountDownLatch releaseModification =
                new CountDownLatch(1);

        CompletableFuture<Integer> catalogBackend =
                new CompletableFuture<>();

        try {

            // Transaction A:
            // Create an equipment assignment but do not commit.

            Future<?> assignment = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                assignEquipment();

                                assignmentInserted.countDown();

                                await(releaseAssignment);
                            })
            );

            await(assignmentInserted);

            // Other transactions must not yet see the assignment.

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            // Transaction B:
            // Modify the equipment while Transaction A remains open.

            Future<?> modification = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                catalogBackend.complete(
                                        jdbcTemplate.queryForObject(
                                                "SELECT pg_backend_pid()",
                                                Integer.class
                                        )
                                );

                                modifyEquipment();

                                modificationExecuted.countDown();

                                await(releaseModification);
                            })
            );

            int backendPid = catalogBackend.get(
                    10,
                    TimeUnit.SECONDS
            );

            boolean catalogBlocked =
                    awaitModificationOrDatabaseLock(
                            modificationExecuted,
                            backendPid
                    );

            System.out.println(
                    "Catalog modification blocked by assignment: "
                            + catalogBlocked
            );

            // Commit the equipment assignment first.

            releaseAssignment.countDown();

            assignment.get(
                    30,
                    TimeUnit.SECONDS
            );

            long assignedRevision =
                    currentOperationalRevision();

            assertEquals(
                    initialRevision + 1,
                    assignedRevision,
                    "Equipment assignment must increment "
                            + "the movement revision"
            );

            // Ensure the catalog modification has executed.

            await(modificationExecuted);

            // Commit the catalog modification second.

            releaseModification.countDown();

            modification.get(
                    30,
                    TimeUnit.SECONDS
            );

            long finalRevision =
                    currentOperationalRevision();

            assertEquals(
                    "Modified Catalog Trailer",
                    jdbcTemplate.queryForObject(
                            """
                            SELECT name
                            FROM equipment
                            WHERE id = ?
                            """,
                            String.class,
                            equipmentId
                    )
            );

            assertEquals(
                    1L,
                    jdbcTemplate.queryForObject(
                            """
                            SELECT COUNT(*)
                            FROM movement_equipment_assignments
                            WHERE movement_id = ?
                              AND equipment_id = ?
                            """,
                            Long.class,
                            movement.id(),
                            equipmentId
                    )
            );

            System.out.println(
                    "Initial revision: " + initialRevision
            );

            System.out.println(
                    "Assigned revision: " + assignedRevision
            );

            System.out.println(
                    "Final revision: " + finalRevision
            );

            assertEquals(
                    assignedRevision + 1,
                    finalRevision,
                    "A committed catalog modification must "
                            + "increment the revision of the "
                            + "newly assigned movement"
            );

        } finally {

            releaseAssignment.countDown();

            releaseModification.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Concurrent test workers failed to terminate"
            );
        }
    }

    // ========================================================
// Reverse transaction ordering
// ========================================================

    @Test
    void assignmentFailsSafelyWhileCatalogModificationIsActive()
            throws Exception {

        long initialRevision = currentOperationalRevision();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch catalogModified =
                new CountDownLatch(1);

        CountDownLatch releaseCatalog =
                new CountDownLatch(1);

        try {

            Future<?> catalog = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                modifyEquipment();

                                catalogModified.countDown();

                                await(releaseCatalog);
                            })
            );

            await(catalogModified);

            Future<?> assignment = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status ->
                                    assignEquipment()
                            )
            );

            ExecutionException exception = assertThrows(
                    ExecutionException.class,
                    () -> assignment.get(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertTrue(
                    containsSqlState(
                            exception,
                            "55P03"
                    ),
                    "Assignment must fail with resource lock contention"
            );

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            assertEquals(0L, assignmentCount(equipmentId));

            releaseCatalog.countDown();

            catalog.get(30, TimeUnit.SECONDS);

            // No movement was associated with the equipment
            // when the catalog modification committed.

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            // Retry after the catalog transaction completes.

            assignEquipment();

            assertEquals(1L, assignmentCount(equipmentId));

            assertEquals(
                    initialRevision + 1,
                    currentOperationalRevision()
            );

        } finally {

            releaseCatalog.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }
    }


// ========================================================
// Catalog transaction rollback
// ========================================================

    @Test
    void rolledBackCatalogModificationPreservesRevision()
            throws Exception {

        assignEquipment();

        long assignedRevision =
                currentOperationalRevision();

        ExecutorService executor =
                Executors.newSingleThreadExecutor();

        CountDownLatch catalogModified =
                new CountDownLatch(1);

        CountDownLatch releaseCatalog =
                new CountDownLatch(1);

        try {

            Future<?> catalog = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                modifyEquipment();

                                assertEquals(
                                        assignedRevision + 1,
                                        currentOperationalRevision()
                                );

                                catalogModified.countDown();

                                await(releaseCatalog);

                                status.setRollbackOnly();
                            })
            );

            await(catalogModified);

            // Uncommitted changes must remain invisible.

            assertEquals(
                    assignedRevision,
                    currentOperationalRevision()
            );

            assertEquals(
                    "Original Catalog Trailer",
                    equipmentName(equipmentId)
            );

            releaseCatalog.countDown();

            catalog.get(30, TimeUnit.SECONDS);

            assertEquals(
                    assignedRevision,
                    currentOperationalRevision()
            );

            assertEquals(
                    "Original Catalog Trailer",
                    equipmentName(equipmentId)
            );

            // A successful retry also confirms that the
            // transaction-scoped advisory lock was released.

            modifyEquipment();

            assertEquals(
                    assignedRevision + 1,
                    currentOperationalRevision()
            );

            assertEquals(
                    "Modified Catalog Trailer",
                    equipmentName(equipmentId)
            );

        } finally {

            releaseCatalog.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }
    }


// ========================================================
// Independent resource concurrency
// ========================================================

    @Test
    void unrelatedEquipmentRemainsIndependentlyAssignable()
            throws Exception {

        UUID unrelatedEquipmentId =
                UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment (
                            organization_id,
                            id,
                            name,
                            category
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                        organizationId,
                        unrelatedEquipmentId,
                        "Independent Catalog Trailer",
                        "TRAILER"
                )
        );

        long initialRevision =
                currentOperationalRevision();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch catalogModified =
                new CountDownLatch(1);

        CountDownLatch releaseCatalog =
                new CountDownLatch(1);

        try {

            Future<?> catalog = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                modifyEquipment();

                                catalogModified.countDown();

                                await(releaseCatalog);
                            })
            );

            await(catalogModified);

            Future<?> independentAssignment =
                    executor.submit(
                            () -> assignmentService.assign(
                                    organizationId,
                                    movement.id(),
                                    unrelatedEquipmentId,
                                    MovementEquipmentRole.CARGO_CARRIER
                            )
                    );

            // The unrelated assignment must complete while
            // the first catalog transaction remains open.

            assertNotNull(
                    independentAssignment.get(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertFalse(catalog.isDone());

            assertEquals(
                    1L,
                    assignmentCount(unrelatedEquipmentId)
            );

            assertEquals(
                    initialRevision + 1,
                    currentOperationalRevision()
            );

            releaseCatalog.countDown();

            catalog.get(30, TimeUnit.SECONDS);

            assertEquals(
                    initialRevision + 1,
                    currentOperationalRevision()
            );

            assertEquals(
                    0L,
                    assignmentCount(equipmentId)
            );

        } finally {

            releaseCatalog.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }
    }


// ========================================================
// Additional test helpers
// ========================================================

    private boolean containsSqlState(
            Throwable throwable,
            String expectedSqlState
    ) {

        Throwable current = throwable;

        while (current != null) {

            if (current instanceof java.sql.SQLException sqlException) {

                if (expectedSqlState.equals(
                        sqlException.getSQLState()
                )) {

                    return true;
                }
            }

            current = current.getCause();
        }

        return false;
    }

    private long assignmentCount(UUID selectedEquipmentId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM movement_equipment_assignments
                WHERE movement_id = ?
                  AND equipment_id = ?
                """,
                Long.class,
                movement.id(),
                selectedEquipmentId
        );
    }

    private String equipmentName(UUID selectedEquipmentId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT name
                FROM equipment
                WHERE id = ?
                """,
                String.class,
                selectedEquipmentId
        );
    }

    @Test
    void sharedEquipmentModificationInvalidatesAllAffectedMovements() {

        Movement secondMovement = Movement.plan(
                "TEST-SHARED-EQUIPMENT-" + UUID.randomUUID(),
                "Dallas, TX",
                "Houston, TX",
                Instant.parse("2026-12-03T08:00:00Z"),
                Instant.parse("2026-12-04T08:00:00Z")
        );

        Movement unrelatedMovement = Movement.plan(
                "TEST-UNRELATED-EQUIPMENT-" + UUID.randomUUID(),
                "Denver, CO",
                "Phoenix, AZ",
                Instant.parse("2026-12-03T08:00:00Z"),
                Instant.parse("2026-12-04T08:00:00Z")
        );

        movementRepository.save(organizationId, secondMovement);
        movementRepository.save(organizationId, unrelatedMovement);

        UUID unrelatedEquipmentId = UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment (
                            organization_id,
                            id,
                            name,
                            category
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                        organizationId,
                        unrelatedEquipmentId,
                        "Unrelated Movement Trailer",
                        "TRAILER"
                )
        );

        assignEquipment();

        assignmentService.assign(
                organizationId,
                secondMovement.id(),
                equipmentId,
                MovementEquipmentRole.CARGO_CARRIER
        );

        assignmentService.assign(
                organizationId,
                unrelatedMovement.id(),
                unrelatedEquipmentId,
                MovementEquipmentRole.CARGO_CARRIER
        );

        long firstRevision =
                currentOperationalRevision();

        long secondRevision =
                jdbcTemplate.queryForObject(
                        """
                        SELECT operational_revision
                        FROM movements
                        WHERE id = ?
                        """,
                        Long.class,
                        secondMovement.id()
                );

        long unrelatedRevision =
                jdbcTemplate.queryForObject(
                        """
                        SELECT operational_revision
                        FROM movements
                        WHERE id = ?
                        """,
                        Long.class,
                        unrelatedMovement.id()
                );

        modifyEquipment();

        assertEquals(
                firstRevision + 1,
                currentOperationalRevision()
        );

        assertEquals(
                secondRevision + 1,
                jdbcTemplate.queryForObject(
                        """
                        SELECT operational_revision
                        FROM movements
                        WHERE id = ?
                        """,
                        Long.class,
                        secondMovement.id()
                )
        );

        assertEquals(
                unrelatedRevision,
                jdbcTemplate.queryForObject(
                        """
                        SELECT operational_revision
                        FROM movements
                        WHERE id = ?
                        """,
                        Long.class,
                        unrelatedMovement.id()
                ),
                "Unrelated movements must not receive revision increments"
        );
    }
}
