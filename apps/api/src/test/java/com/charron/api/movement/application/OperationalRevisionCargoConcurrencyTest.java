package com.charron.api.movement.application;

import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementEquipmentRole;

import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.loading.application.LoadingPlanCargoService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class OperationalRevisionCargoConcurrencyTest {

    private UUID organizationId;


    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementEquipmentAssignmentService assignmentService;

    @Autowired
    private LoadingPlanService loadingPlanService;

    @Autowired
    private LoadingPlanCargoService loadingPlanCargoService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Movement movement;

    private UUID equipmentId;
    private UUID cargoSpaceId;
    private UUID loadingPlanId;
    private UUID cargoId;

    // ========================================================
    // Test fixture
    // ========================================================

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

        movement = createMovement();

        equipmentId = UUID.randomUUID();
        cargoSpaceId = UUID.randomUUID();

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
                        "Cargo Concurrency Trailer",
                        "TRAILER"
                )
        );

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment_cargo_spaces (
                            id,
                            equipment_id,
                            name,
                            space_type,
                            usable_length_mm,
                            usable_width_mm,
                            usable_height_mm
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                        cargoSpaceId,
                        equipmentId,
                        "Main Cargo Space",
                        "ENCLOSED",
                        16000L,
                        2500L,
                        2700L
                )
        );

        loadingPlanId = createLoadingPlan(
                movement.id()
        );

        cargoId = registerCargo(
                "Original Catalog Cargo"
        );
    }

    private Movement createMovement() {

        Movement created = Movement.plan(
                "TEST-CARGO-CONCURRENT-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, created);

        return created;
    }

    private UUID createLoadingPlan(UUID movementId) {

        assignmentService.assign(
                organizationId,
                movementId,
                equipmentId,
                MovementEquipmentRole.CARGO_CARRIER
        );

        return loadingPlanService.create(
                organizationId,
                movementId,
                equipmentId,
                cargoSpaceId
        ).id();
    }

    private UUID registerCargo(String name) {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO cargo (
                            organization_id,
                            id,
                            name,
                            weight_grams,
                            length_mm,
                            width_mm,
                            height_mm
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                        organizationId,
                        id,
                        name,
                        100000L,
                        1000L,
                        800L,
                        600L
                )
        );

        return id;
    }

    // ========================================================
    // Transaction management
    // ========================================================

    private TransactionTemplate transaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        transaction.setTimeout(30);

        return transaction;
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(
                    latch.await(15, TimeUnit.SECONDS),
                    "Timed out waiting for concurrent cargo operation"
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
                "Cargo modification neither completed "
                        + "nor encountered database lock contention"
        );
    }

    private boolean containsSqlState(
            Throwable throwable,
            String expectedSqlState
    ) {

        Throwable current = throwable;

        while (current != null) {

            if (current instanceof SQLException sqlException) {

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

    private void shutdown(ExecutorService executor)
            throws InterruptedException {

        executor.shutdownNow();

        assertTrue(
                executor.awaitTermination(
                        30,
                        TimeUnit.SECONDS
                ),
                "Concurrent cargo test workers failed to terminate"
        );
    }

    // ========================================================
    // Operational helpers
    // ========================================================

    private long currentOperationalRevision() {

        return currentOperationalRevision(
                movement.id()
        );
    }

    private long currentOperationalRevision(
            UUID selectedMovementId
    ) {

        return jdbcTemplate.queryForObject(
                """
                SELECT operational_revision
                FROM movements
                WHERE id = ?
                """,
                Long.class,
                selectedMovementId
        );
    }

    private void assignCargo() {

        assignCargo(
                loadingPlanId,
                cargoId
        );
    }

    private void assignCargo(
            UUID selectedPlanId,
            UUID selectedCargoId
    ) {

        loadingPlanCargoService.addCargo(
                organizationId,
                selectedPlanId,
                selectedCargoId,
                1
        );
    }

    private void modifyCargo() {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE cargo
                        SET name = ?,
                            weight_grams = ?,
                            updated_at = CURRENT_TIMESTAMP
                        WHERE id = ?
                        """,
                        "Modified Catalog Cargo",
                        150000L,
                        cargoId
                )
        );
    }

    private long cargoAssignmentCount(
            UUID selectedCargoId
    ) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loading_plan_cargo
                WHERE loading_plan_id = ?
                  AND cargo_id = ?
                """,
                Long.class,
                loadingPlanId,
                selectedCargoId
        );
    }

    private String cargoName() {

        return jdbcTemplate.queryForObject(
                """
                SELECT name
                FROM cargo
                WHERE id = ?
                """,
                String.class,
                cargoId
        );
    }

    private long cargoWeight() {

        return jdbcTemplate.queryForObject(
                """
                SELECT weight_grams
                FROM cargo
                WHERE id = ?
                """,
                Long.class,
                cargoId
        );
    }

    // ========================================================
    // Test 1: Sequential cargo modification
    // ========================================================

    @Test
    void sequentialCargoModificationIncrementsMovementRevision() {

        long initialRevision =
                currentOperationalRevision();

        assignCargo();

        assertEquals(
                initialRevision + 1,
                currentOperationalRevision()
        );

        modifyCargo();

        assertEquals(
                initialRevision + 2,
                currentOperationalRevision()
        );

        assertEquals(
                150000L,
                cargoWeight()
        );
    }

    // ========================================================
    // Test 2: Assignment before catalog modification
    // ========================================================

    @Test
    void concurrentCargoModificationDoesNotMissNewAssignment()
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

            Future<?> assignment = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                assignCargo();

                                assignmentInserted.countDown();

                                await(releaseAssignment);
                            })
            );

            await(assignmentInserted);

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            assertEquals(
                    0L,
                    cargoAssignmentCount(cargoId)
            );

            Future<?> modification = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                catalogBackend.complete(
                                        jdbcTemplate.queryForObject(
                                                "SELECT pg_backend_pid()",
                                                Integer.class
                                        )
                                );

                                modifyCargo();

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

            assertTrue(
                    catalogBlocked,
                    "Cargo catalog modification must wait "
                            + "for the active cargo assignment"
            );

            releaseAssignment.countDown();

            assignment.get(
                    30,
                    TimeUnit.SECONDS
            );

            long assignedRevision =
                    currentOperationalRevision();

            assertEquals(
                    initialRevision + 1,
                    assignedRevision
            );

            await(modificationExecuted);

            releaseModification.countDown();

            modification.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    assignedRevision + 1,
                    currentOperationalRevision(),
                    "Concurrent cargo modification must "
                            + "increment the newly associated "
                            + "movement revision"
            );

            assertEquals(
                    1L,
                    cargoAssignmentCount(cargoId)
            );

            assertEquals(
                    "Modified Catalog Cargo",
                    cargoName()
            );

            assertEquals(
                    150000L,
                    cargoWeight()
            );

        } finally {

            releaseAssignment.countDown();

            releaseModification.countDown();

            shutdown(executor);
        }
    }

    // ========================================================
    // Test 3: Catalog modification before assignment
    // ========================================================

    @Test
    void cargoAssignmentFailsSafelyDuringCatalogModification()
            throws Exception {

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

                                modifyCargo();

                                catalogModified.countDown();

                                await(releaseCatalog);
                            })
            );

            await(catalogModified);

            Future<?> assignment = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status ->
                                    assignCargo()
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
                    "Cargo assignment must fail safely "
                            + "with resource lock contention"
            );

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            assertEquals(
                    0L,
                    cargoAssignmentCount(cargoId)
            );

            releaseCatalog.countDown();

            catalog.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            // Retry after the catalog transaction commits.

            assignCargo();

            assertEquals(
                    1L,
                    cargoAssignmentCount(cargoId)
            );

            assertEquals(
                    initialRevision + 1,
                    currentOperationalRevision()
            );

            assertEquals(
                    150000L,
                    cargoWeight()
            );

        } finally {

            releaseCatalog.countDown();

            shutdown(executor);
        }
    }

    // ========================================================
    // Test 4: Catalog transaction rollback
    // ========================================================

    @Test
    void rolledBackCargoModificationPreservesMovementRevision()
            throws Exception {

        assignCargo();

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

                                modifyCargo();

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

            assertEquals(
                    assignedRevision,
                    currentOperationalRevision()
            );

            assertEquals(
                    "Original Catalog Cargo",
                    cargoName()
            );

            assertEquals(
                    100000L,
                    cargoWeight()
            );

            releaseCatalog.countDown();

            catalog.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    assignedRevision,
                    currentOperationalRevision()
            );

            assertEquals(
                    "Original Catalog Cargo",
                    cargoName()
            );

            assertEquals(
                    100000L,
                    cargoWeight()
            );

            // Confirm that the advisory lock was released.

            modifyCargo();

            assertEquals(
                    assignedRevision + 1,
                    currentOperationalRevision()
            );

            assertEquals(
                    150000L,
                    cargoWeight()
            );

        } finally {

            releaseCatalog.countDown();

            shutdown(executor);
        }
    }

    // ========================================================
    // Test 5: Independent cargo concurrency
    // ========================================================

    @Test
    void unrelatedCargoRemainsIndependentlyAssignable()
            throws Exception {

        UUID unrelatedCargoId =
                registerCargo(
                        "Independent Catalog Cargo"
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

                                modifyCargo();

                                catalogModified.countDown();

                                await(releaseCatalog);
                            })
            );

            await(catalogModified);

            Future<?> independentAssignment =
                    executor.submit(
                            () -> assignCargo(
                                    loadingPlanId,
                                    unrelatedCargoId
                            )
                    );

            independentAssignment.get(
                    5,
                    TimeUnit.SECONDS
            );

            assertFalse(catalog.isDone());

            assertEquals(
                    1L,
                    cargoAssignmentCount(
                            unrelatedCargoId
                    )
            );

            assertEquals(
                    initialRevision + 1,
                    currentOperationalRevision()
            );

            releaseCatalog.countDown();

            catalog.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    initialRevision + 1,
                    currentOperationalRevision()
            );

            assertEquals(
                    0L,
                    cargoAssignmentCount(cargoId)
            );

        } finally {

            releaseCatalog.countDown();

            shutdown(executor);
        }
    }

    // ========================================================
    // Test 6: Cargo shared across multiple movements
    // ========================================================

    @Test
    void sharedCargoModificationInvalidatesAllAffectedMovements() {

        Movement secondMovement =
                createMovement();

        Movement unrelatedMovement =
                createMovement();

        UUID secondLoadingPlanId =
                createLoadingPlan(
                        secondMovement.id()
                );

        UUID unrelatedLoadingPlanId =
                createLoadingPlan(
                        unrelatedMovement.id()
                );

        UUID unrelatedCargoId =
                registerCargo(
                        "Unrelated Movement Cargo"
                );

        assignCargo();

        assignCargo(
                secondLoadingPlanId,
                cargoId
        );

        assignCargo(
                unrelatedLoadingPlanId,
                unrelatedCargoId
        );

        long firstRevision =
                currentOperationalRevision();

        long secondRevision =
                currentOperationalRevision(
                        secondMovement.id()
                );

        long unrelatedRevision =
                currentOperationalRevision(
                        unrelatedMovement.id()
                );

        modifyCargo();

        assertEquals(
                firstRevision + 1,
                currentOperationalRevision()
        );

        assertEquals(
                secondRevision + 1,
                currentOperationalRevision(
                        secondMovement.id()
                )
        );

        assertEquals(
                unrelatedRevision,
                currentOperationalRevision(
                        unrelatedMovement.id()
                ),
                "Movements without the affected cargo "
                        + "must not receive revision increments"
        );
    }
}
