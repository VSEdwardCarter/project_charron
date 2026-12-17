package com.charron.api.shipment.application;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentStatus;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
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
class RuntimeConcurrencyShipmentTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ShipmentService shipmentService;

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

        // No row-level cleanup.
        // This fixture follows the existing disposable
        // concurrency database convention.
    }

    // ========================================================
    // Competing shipment cancellations
    // ========================================================

    @Test
    void rejectsCompetingCancellationAfterFirstCommits()
            throws Exception {

        Shipment original = createShipment();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeCompetingCancellations(
                        original,
                        false
                )
        );

        assertInstanceOf(
                OptimisticLockingFailureException.class,
                failure.getCause()
        );

        Shipment current = currentShipment(
                original.id()
        );

        assertCancelledShipment(
                original,
                current
        );
    }

    @Test
    void permitsCompetingCancellationAfterFirstRollsBack()
            throws Exception {

        Shipment original = createShipment();

        Shipment secondResult =
                executeCompetingCancellations(
                        original,
                        true
                );

        assertCancelledShipment(
                original,
                secondResult
        );

        Shipment current = currentShipment(
                original.id()
        );

        assertEquals(secondResult, current);
    }

    // ========================================================
    // Competing shipment modifications
    // ========================================================

    @Test
    void rejectsCompetingModificationAfterFirstCommits()
            throws Exception {

        Shipment original = createShipment();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeCompetingOperations(
                        () -> modifyQuantity(original, 50),
                        () -> modifyQuantity(original, 75),
                        false
                )
        );

        assertInstanceOf(
                OptimisticLockingFailureException.class,
                failure.getCause()
        );

        assertModifiedShipment(
                original,
                currentShipment(original.id()),
                50
        );
    }

    @Test
    void permitsCompetingModificationAfterFirstRollsBack()
            throws Exception {

        Shipment original = createShipment();

        Shipment secondResult =
                executeCompetingOperations(
                        () -> modifyQuantity(original, 50),
                        () -> modifyQuantity(original, 75),
                        true
                );

        assertModifiedShipment(
                original,
                secondResult,
                75
        );

        assertEquals(
                secondResult,
                currentShipment(original.id())
        );
    }

    // ========================================================
    // Competing modification and cancellation
    // ========================================================

    @Test
    void rejectsCancellationAfterConcurrentModificationCommits()
            throws Exception {

        Shipment original = createShipment();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeCompetingOperations(
                        () -> modifyQuantity(original, 50),
                        () -> cancelShipment(original),
                        false
                )
        );

        assertInstanceOf(
                OptimisticLockingFailureException.class,
                failure.getCause()
        );

        assertModifiedShipment(
                original,
                currentShipment(original.id()),
                50
        );
    }

    @Test
    void rejectsModificationAfterConcurrentCancellationCommits()
            throws Exception {

        Shipment original = createShipment();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> executeCompetingOperations(
                        () -> cancelShipment(original),
                        () -> modifyQuantity(original, 75),
                        false
                )
        );

        assertInstanceOf(
                OptimisticLockingFailureException.class,
                failure.getCause()
        );

        assertCancelledShipment(
                original,
                currentShipment(original.id())
        );
    }

    // ========================================================
    // Final aggregate verification
    // ========================================================

    private void assertModifiedShipment(
            Shipment original,
            Shipment current,
            int expectedQuantity
    ) {

        assertEquals(
                ShipmentStatus.PENDING,
                current.status()
        );

        assertEquals(
                original.demandRevision() + 1,
                current.demandRevision()
        );

        assertEquals(original.id(), current.id());

        assertEquals(
                original.organizationId(),
                current.organizationId()
        );

        assertEquals(
                original.reference(),
                current.reference()
        );

        assertEquals(
                original.originLocationId(),
                current.originLocationId()
        );

        assertEquals(
                original.destinationLocationId(),
                current.destinationLocationId()
        );

        assertEquals(
                original.availableForPickupAt(),
                current.availableForPickupAt()
        );

        assertEquals(
                original.deliveryWindowStart(),
                current.deliveryWindowStart()
        );

        assertEquals(
                original.deliveryWindowEnd(),
                current.deliveryWindowEnd()
        );

        assertEquals(1, current.cargo().size());

        assertEquals(
                original.cargo().getFirst().id(),
                current.cargo().getFirst().id()
        );

        assertEquals(
                original.cargo().getFirst().cargoId(),
                current.cargo().getFirst().cargoId()
        );

        assertEquals(
                expectedQuantity,
                current.cargo().getFirst().quantity()
        );

        assertEquals(
                original.createdAt(),
                current.createdAt()
        );

        assertFalse(
                current.updatedAt().isBefore(
                        original.updatedAt()
                )
        );
    }

    private void assertCancelledShipment(
            Shipment original,
            Shipment current
    ) {

        assertEquals(
                ShipmentStatus.CANCELLED,
                current.status()
        );

        assertEquals(
                original.demandRevision() + 1,
                current.demandRevision()
        );

        assertEquals(
                original.id(),
                current.id()
        );

        assertEquals(
                original.organizationId(),
                current.organizationId()
        );

        assertEquals(
                original.reference(),
                current.reference()
        );

        assertEquals(
                original.originLocationId(),
                current.originLocationId()
        );

        assertEquals(
                original.destinationLocationId(),
                current.destinationLocationId()
        );

        assertEquals(
                original.availableForPickupAt(),
                current.availableForPickupAt()
        );

        assertEquals(
                original.deliveryWindowStart(),
                current.deliveryWindowStart()
        );

        assertEquals(
                original.deliveryWindowEnd(),
                current.deliveryWindowEnd()
        );

        assertEquals(
                original.cargo(),
                current.cargo()
        );

        assertEquals(
                original.createdAt(),
                current.createdAt()
        );

        assertFalse(
                current.updatedAt().isBefore(
                        original.updatedAt()
                )
        );
    }

    // ========================================================
    // Concurrent execution
    // ========================================================

    private Shipment executeCompetingCancellations(
            Shipment original,
            boolean rollbackFirst
    ) throws Exception {

        return executeCompetingOperations(

                () -> {

                    Shipment cancelled =
                            cancelShipment(original);

                    assertCancelledShipment(
                            original,
                            cancelled
                    );

                    return cancelled;
                },

                () -> cancelShipment(original),

                rollbackFirst
        );
    }

    private Shipment executeCompetingOperations(
            Supplier<Shipment> firstOperation,
            Supplier<Shipment> secondOperation,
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

                                firstOperation.get();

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

            Future<Shipment> second = executor.submit(
                    () -> inTenantTransaction(() -> {

                        secondBackend.complete(
                                backendPid()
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

            awaitDatabaseLock(
                    firstPid,
                    secondPid
            );

            assertFalse(
                    second.isDone(),
                    "Competing cancellation must await the lock"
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
                "Expected PostgreSQL shipment lock "
                        + "contention was not observed"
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
    // Shipment operations
    // ========================================================

    private Shipment cancelShipment(
            Shipment original
    ) {

        return shipmentService.cancel(
                organizationId,
                original.id(),
                original.demandRevision()
        );
    }

    private Shipment modifyQuantity(
            Shipment original,
            int quantity
    ) {

        UUID cargoId =
                original.cargo().getFirst().cargoId();

        return shipmentService.modify(

                organizationId,
                original.id(),
                original.demandRevision(),

                original.reference(),

                original.originLocationId(),
                original.destinationLocationId(),

                original.availableForPickupAt(),
                original.deliveryWindowStart(),
                original.deliveryWindowEnd(),

                List.of(
                        new ShipmentService.RequestedCargo(
                                cargoId,
                                quantity
                        )
                )
        );
    }

    // ========================================================
    // Shipment fixtures
    // ========================================================

    private Shipment createShipment() {

        UUID originId = createLocation();
        UUID destinationId = createLocation();
        UUID cargoId = createCargo();

        return inTenantTransaction(() ->
                shipmentService.create(

                        organizationId,
                        "CONCURRENT-SHIP-" + UUID.randomUUID(),

                        originId,
                        destinationId,

                        Instant.parse(
                                "2027-01-04T08:00:00Z"
                        ),

                        Instant.parse(
                                "2027-01-05T08:00:00Z"
                        ),

                        Instant.parse(
                                "2027-01-05T17:00:00Z"
                        ),

                        List.of(
                                new ShipmentService.RequestedCargo(
                                        cargoId,
                                        25
                                )
                        )
                )
        );
    }

    private UUID createLocation() {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                adminJdbcTemplate.update("""
                        INSERT INTO public.operational_locations (
                            id,
                            organization_id,
                            name,
                            location_type,
                            country_code,
                            latitude,
                            longitude,
                            coordinate_source
                        )
                        VALUES (
                            ?, ?, ?,
                            'WAREHOUSE',
                            'US',
                            39.75,
                            -104.95,
                            'SYNTHETIC'
                        )
                        """,

                        id,
                        organizationId,
                        "Concurrency Location " + id
                )
        );

        return id;
    }

    private UUID createCargo() {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                adminJdbcTemplate.update("""
                        INSERT INTO public.cargo (
                            id,
                            organization_id,
                            name
                        )
                        VALUES (?, ?, ?)
                        """,

                        id,
                        organizationId,
                        "Concurrency Cargo " + id
                )
        );

        return id;
    }

    private Shipment currentShipment(
            UUID shipmentId
    ) {

        return inTenantTransaction(() ->
                shipmentService.findById(
                        organizationId,
                        shipmentId
                ).orElseThrow()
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