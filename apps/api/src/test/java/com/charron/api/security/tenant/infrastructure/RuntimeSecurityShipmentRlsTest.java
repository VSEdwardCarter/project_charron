package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;
import com.charron.api.shipment.application.ShipmentRepository;
import com.charron.api.shipment.application.ShipmentGeographicRepository;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryPopulation;
import com.charron.api.shipment.application.ShipmentService;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test"
})
class RuntimeSecurityShipmentRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ShipmentRepository shipmentRepository;

    @Autowired
    private ShipmentService shipmentService;

    @Autowired
    private ShipmentGeographicRepository geographicRepository;

    private JdbcTemplate adminJdbc;

    private UUID organizationA;
    private UUID organizationB;

    private UUID originA;
    private UUID destinationA;
    private UUID originB;
    private UUID destinationB;

    private UUID cargoA;
    private UUID cargoB;

    private UUID shipmentA;
    private UUID shipmentB;

    private UUID lineA;
    private UUID lineB;

    private TenantContext contextA;
    private TenantContext contextB;

    @BeforeEach
    void setUp() {

        assertTrue(TenantContextHolder.current().isEmpty());

        assertEquals(
                "charron_test_runtime",
                jdbcTemplate.queryForObject(
                        "SELECT current_user", String.class
                )
        );

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()", String.class
                )
        );

        DriverManagerDataSource source =
                new DriverManagerDataSource();

        source.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/charron_test"
        );

        source.setUsername("charron_test");
        source.setPassword("charron_test_only");

        adminJdbc = new JdbcTemplate(source);

        assertEquals(
                "charron_test",
                adminJdbc.queryForObject(
                        "SELECT current_database()", String.class
                )
        );

        assertEquals(
                "charron_test",
                adminJdbc.queryForObject(
                        "SELECT current_user", String.class
                )
        );

        organizationA =
                OrganizationTestFixture.create(adminJdbc);

        organizationB =
                OrganizationTestFixture.create(adminJdbc);

        contextA = createContext(organizationA);
        contextB = createContext(organizationB);

        originA = createLocation(organizationA);
        destinationA = createLocation(organizationA);

        originB = createLocation(organizationB);
        destinationB = createLocation(organizationB);

        cargoA = createCargo(organizationA);
        cargoB = createCargo(organizationB);

        shipmentA = UUID.randomUUID();
        shipmentB = UUID.randomUUID();

        lineA = UUID.randomUUID();
        lineB = UUID.randomUUID();

        assertEquals(
                1,
                insertShipment(
                        adminJdbc,
                        shipmentA,
                        organizationA,
                        originA,
                        destinationA
                )
        );

        assertEquals(
                1,
                insertShipment(
                        adminJdbc,
                        shipmentB,
                        organizationB,
                        originB,
                        destinationB
                )
        );

        assertEquals(
                1,
                insertLine(
                        adminJdbc,
                        lineA,
                        organizationA,
                        shipmentA,
                        cargoA,
                        4
                )
        );

        assertEquals(
                1,
                insertLine(
                        adminJdbc,
                        lineB,
                        organizationB,
                        shipmentB,
                        cargoB,
                        6
                )
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbc == null) {
            return;
        }

        try {

            if (organizationA != null) {
                OrganizationTestFixture.deleteOperationalFixtures(
                        adminJdbc,
                        organizationA
                );
            }

        } finally {

            if (organizationB != null) {
                OrganizationTestFixture.deleteOperationalFixtures(
                        adminJdbc,
                        organizationB
                );
            }
        }
    }

    // ========================================================
    // Valid shipment composition
    // ========================================================

    @Test
    void sameOrganizationCanCreateShipmentAndCargo() {

        UUID shipmentId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();

        inTenant(contextA, () -> {

            assertEquals(
                    1,
                    insertShipment(
                            jdbcTemplate,
                            shipmentId,
                            organizationA,
                            originA,
                            destinationA
                    )
            );

            assertEquals(
                    1,
                    insertLine(
                            jdbcTemplate,
                            lineId,
                            organizationA,
                            shipmentId,
                            cargoA,
                            5
                    )
            );

            return null;
        });

        assertEquals(
                1,
                count(adminJdbc, "shipments", shipmentId)
        );

        assertEquals(
                1,
                count(adminJdbc, "shipment_cargo", lineId)
        );
    }

    // ========================================================
    // Tenant read isolation
    // ========================================================

    @Test
    void organizationsSeeOnlyTheirOwnShipmentsAndCargo() {

        inTenant(contextA, () -> {

            assertEquals(1, count(jdbcTemplate, "shipments", shipmentA));
            assertEquals(0, count(jdbcTemplate, "shipments", shipmentB));

            assertEquals(1, count(jdbcTemplate, "shipment_cargo", lineA));
            assertEquals(0, count(jdbcTemplate, "shipment_cargo", lineB));

            return null;
        });

        inTenant(contextB, () -> {

            assertEquals(0, count(jdbcTemplate, "shipments", shipmentA));
            assertEquals(1, count(jdbcTemplate, "shipments", shipmentB));

            assertEquals(0, count(jdbcTemplate, "shipment_cargo", lineA));
            assertEquals(1, count(jdbcTemplate, "shipment_cargo", lineB));

            return null;
        });
    }

    @Test
    void missingContextCannotReadShipmentsOrCargo() {

        inTransaction(() -> {

            assertEquals(
                    0,
                    count(jdbcTemplate, "shipments", shipmentA)
            );

            assertEquals(
                    0,
                    count(jdbcTemplate, "shipment_cargo", lineA)
            );

            return null;
        });
    }

    // ========================================================
    // Tenant write isolation
    // ========================================================

    @Test
    void crossOrganizationShipmentInsertIsRejected() {

        UUID id = UUID.randomUUID();

        assertSqlState("42501", () ->
                inTenant(contextA, () ->
                        insertShipment(
                                jdbcTemplate,
                                id,
                                organizationB,
                                originB,
                                destinationB
                        )
                )
        );

        assertEquals(0, count(adminJdbc, "shipments", id));
    }

    @Test
    void crossOrganizationCargoLineInsertIsRejected() {

        assertSqlState("42501", () ->
                inTenant(contextA, () ->
                        insertLine(
                                jdbcTemplate,
                                UUID.randomUUID(),
                                organizationB,
                                shipmentB,
                                cargoB,
                                2
                        )
                )
        );
    }

    @Test
    void missingContextRejectsShipmentInsert() {

        assertSqlState("42501", () ->
                inTransaction(() ->
                        insertShipment(
                                jdbcTemplate,
                                UUID.randomUUID(),
                                organizationA,
                                originA,
                                destinationA
                        )
                )
        );
    }

    @Test
    void crossOrganizationUpdatesAndDeletesAffectNoRows() {

        inTenant(contextA, () -> {

            assertEquals(
                    0,
                    jdbcTemplate.update("""
                            UPDATE public.shipments
                            SET status = 'CANCELLED'
                            WHERE id = ?
                            """, shipmentB)
            );

            assertEquals(
                    0,
                    jdbcTemplate.update("""
                            UPDATE public.shipment_cargo
                            SET quantity = 100
                            WHERE id = ?
                            """, lineB)
            );

            assertEquals(
                    0,
                    jdbcTemplate.update("""
                            DELETE FROM public.shipment_cargo
                            WHERE id = ?
                            """, lineB)
            );

            assertEquals(
                    0,
                    jdbcTemplate.update("""
                            DELETE FROM public.shipments
                            WHERE id = ?
                            """, shipmentB)
            );

            return null;
        });

        assertEquals(
                1,
                count(adminJdbc, "shipments", shipmentB)
        );

        assertEquals(
                1,
                count(adminJdbc, "shipment_cargo", lineB)
        );
    }

    // ========================================================
    // Organization-consistent foreign keys
    // ========================================================

    @Test
    void crossOrganizationOriginIsRejected() {

        assertSqlState("23503", () ->
                inTenant(contextA, () ->
                        insertShipment(
                                jdbcTemplate,
                                UUID.randomUUID(),
                                organizationA,
                                originB,
                                destinationA
                        )
                )
        );
    }

    @Test
    void crossOrganizationDestinationIsRejected() {

        assertSqlState("23503", () ->
                inTenant(contextA, () ->
                        insertShipment(
                                jdbcTemplate,
                                UUID.randomUUID(),
                                organizationA,
                                originA,
                                destinationB
                        )
                )
        );
    }

    @Test
    void crossOrganizationCargoIsRejected() {

        assertSqlState("23503", () ->
                inTenant(contextA, () ->
                        insertLine(
                                jdbcTemplate,
                                UUID.randomUUID(),
                                organizationA,
                                shipmentA,
                                cargoB,
                                2
                        )
                )
        );
    }

    @Test
    void crossOrganizationShipmentParentIsRejected() {

        assertSqlState("23503", () ->
                inTenant(contextA, () ->
                        insertLine(
                                jdbcTemplate,
                                UUID.randomUUID(),
                                organizationA,
                                shipmentB,
                                cargoA,
                                2
                        )
                )
        );
    }

    // ========================================================
    // Business constraints
    // ========================================================

    @Test
    void identicalOriginAndDestinationAreRejected() {

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        insertShipment(
                                jdbcTemplate,
                                UUID.randomUUID(),
                                organizationA,
                                originA,
                                originA
                        )
                )
        );
    }

    @Test
    void invalidDeliveryWindowIsRejected() {

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.shipments
                                SET delivery_window_end =
                                    delivery_window_start
                                WHERE id = ?
                                """, shipmentA)
                )
        );
    }

    @Test
    void pickupAfterDeliveryDeadlineIsRejected() {

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.shipments
                                SET available_for_pickup_at =
                                    delivery_window_end
                                        + INTERVAL '1 hour'
                                WHERE id = ?
                                """, shipmentA)
                )
        );
    }

    @Test
    void nonpositiveCargoQuantitiesAreRejected() {

        for (int quantity : new int[]{0, -1}) {

            assertSqlState("23514", () ->
                    inTenant(contextA, () ->
                            jdbcTemplate.update("""
                                    UPDATE public.shipment_cargo
                                    SET quantity = ?
                                    WHERE id = ?
                                    """, quantity, lineA)
                    )
            );
        }
    }

    @Test
    void duplicateCargoTypeWithinShipmentIsRejected() {

        assertSqlState("23505", () ->
                inTenant(contextA, () ->
                        insertLine(
                                jdbcTemplate,
                                UUID.randomUUID(),
                                organizationA,
                                shipmentA,
                                cargoA,
                                2
                        )
                )
        );
    }

    @Test
    void unsupportedShipmentStatusIsRejected() {

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.shipments
                                SET status = 'UNSUPPORTED'
                                WHERE id = ?
                                """, shipmentA)
                )
        );
    }

    @Test
    void shipmentOwnershipCannotBeReassigned() {

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.shipments
                                SET organization_id = ?
                                WHERE id = ?
                                """, organizationB, shipmentA)
                )
        );
    }

    @Test
    void shipmentCargoOwnershipCannotBeReassigned() {

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.shipment_cargo
                                SET organization_id = ?
                                WHERE id = ?
                                """, organizationB, lineA)
                )
        );
    }

    // ========================================================
    // Valid updates and deletion
    // ========================================================

    @Test
    void organizationCanUpdateOwnShipmentAndQuantity() {

        inTenant(contextA, () -> {

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipments
                            SET status = 'CANCELLED'
                            WHERE id = ?
                            """, shipmentA)
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipment_cargo
                            SET quantity = 8
                            WHERE id = ?
                            """, lineA)
            );

            return null;
        });

        assertEquals(
                "CANCELLED",
                adminJdbc.queryForObject("""
                        SELECT status
                        FROM public.shipments
                        WHERE id = ?
                        """, String.class, shipmentA)
        );

        assertEquals(
                8,
                adminJdbc.queryForObject("""
                        SELECT quantity
                        FROM public.shipment_cargo
                        WHERE id = ?
                        """, Integer.class, lineA)
        );
    }

    @Test
    void deletingShipmentRemovesLinesButPreservesCargoCatalog() {

        assertEquals(
                1,
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                DELETE FROM public.shipments
                                WHERE id = ?
                                """, shipmentA)
                )
        );

        assertEquals(0, count(adminJdbc, "shipments", shipmentA));
        assertEquals(0, count(adminJdbc, "shipment_cargo", lineA));

        assertEquals(1, count(adminJdbc, "cargo", cargoA));
        assertEquals(1, count(adminJdbc, "shipments", shipmentB));
        assertEquals(1, count(adminJdbc, "shipment_cargo", lineB));
    }

    // ========================================================
    // Shipment repository retrieval
    // ========================================================

    @Test
    void repositoryReconstructsCompleteShipmentAggregate() {

        UUID additionalCargoId = createCargo(organizationA);
        UUID additionalLineId = UUID.randomUUID();

        assertEquals(
                1,
                insertLine(
                        adminJdbc,
                        additionalLineId,
                        organizationA,
                        shipmentA,
                        additionalCargoId,
                        12
                )
        );

        inTenant(contextA, () -> {

            var shipment = shipmentRepository.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            assertEquals(shipmentA, shipment.id());

            assertEquals(
                    organizationA,
                    shipment.organizationId()
            );

            assertEquals(
                    "SHIP-" + shipmentA,
                    shipment.reference()
            );

            assertEquals(
                    originA,
                    shipment.originLocationId()
            );

            assertEquals(
                    destinationA,
                    shipment.destinationLocationId()
            );

            assertEquals(
                    ShipmentStatus.PENDING,
                    shipment.status()
            );

            assertEquals(2, shipment.cargo().size());

            assertTrue(
                    shipment.cargo()
                            .stream()
                            .anyMatch(line ->
                                    line.id().equals(lineA)
                                            && line.cargoId().equals(cargoA)
                                            && line.quantity() == 4
                            )
            );

            assertTrue(
                    shipment.cargo()
                            .stream()
                            .anyMatch(line ->
                                    line.id().equals(additionalLineId)
                                            && line.cargoId().equals(
                                                    additionalCargoId
                                            )
                                            && line.quantity() == 12
                            )
            );

            assertNotNull(
                    shipment.availableForPickupAt()
            );

            assertNotNull(
                    shipment.deliveryWindowStart()
            );

            assertNotNull(
                    shipment.deliveryWindowEnd()
            );

            assertNotNull(shipment.createdAt());
            assertNotNull(shipment.updatedAt());

            return null;
        });
    }

    @Test
    void repositoryEnforcesTenantIsolation() {

        inTenant(contextA, () -> {

            assertTrue(
                    shipmentRepository.findById(
                            organizationA,
                            shipmentA
                    ).isPresent()
            );

            assertTrue(
                    shipmentRepository.findById(
                            organizationA,
                            shipmentB
                    ).isEmpty()
            );

            assertTrue(
                    shipmentRepository.findById(
                            organizationB,
                            shipmentB
                    ).isEmpty()
            );

            var page = shipmentRepository.findPage(
                    organizationA,
                    Optional.empty(),
                    Optional.empty(),
                    100,
                    0
            );

            assertEquals(1, page.size());
            assertEquals(shipmentA, page.getFirst().id());

            assertTrue(
                    shipmentRepository.findPage(
                            organizationB,
                            Optional.empty(),
                            Optional.empty(),
                            100,
                            0
                    ).isEmpty()
            );

            return null;
        });

        inTenant(contextB, () -> {

            assertTrue(
                    shipmentRepository.findById(
                            organizationB,
                            shipmentB
                    ).isPresent()
            );

            assertTrue(
                    shipmentRepository.findById(
                            organizationA,
                            shipmentA
                    ).isEmpty()
            );

            return null;
        });

        inTransaction(() -> {

            assertTrue(
                    shipmentRepository.findById(
                            organizationA,
                            shipmentA
                    ).isEmpty()
            );

            assertTrue(
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.empty(),
                            100,
                            0
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void repositoryPaginatesShipmentsWithoutTruncatingCargo() {

        UUID additionalCargoId = createCargo(organizationA);
        UUID additionalLineId = UUID.randomUUID();
        UUID emptyShipmentId = UUID.randomUUID();

        assertEquals(
                1,
                insertLine(
                        adminJdbc,
                        additionalLineId,
                        organizationA,
                        shipmentA,
                        additionalCargoId,
                        12
                )
        );

        assertEquals(
                1,
                insertShipment(
                        adminJdbc,
                        emptyShipmentId,
                        organizationA,
                        originA,
                        destinationA
                )
        );

        // Establish deterministic pagination ordering.

        assertEquals(
                1,
                adminJdbc.update("""
                        UPDATE public.shipments
                        SET created_at =
                            TIMESTAMPTZ '2027-01-02 12:00:00+00',
                            updated_at =
                            TIMESTAMPTZ '2027-01-02 12:00:00+00'
                        WHERE id = ?
                        """, shipmentA)
        );

        assertEquals(
                1,
                adminJdbc.update("""
                        UPDATE public.shipments
                        SET created_at =
                            TIMESTAMPTZ '2027-01-01 12:00:00+00',
                            updated_at =
                            TIMESTAMPTZ '2027-01-01 12:00:00+00'
                        WHERE id = ?
                        """, emptyShipmentId)
        );

        inTenant(contextA, () -> {

            var firstPage = shipmentRepository.findPage(
                    organizationA,
                    Optional.empty(),
                    Optional.empty(),
                    1,
                    0
            );

            assertEquals(1, firstPage.size());

            assertEquals(
                    shipmentA,
                    firstPage.getFirst().id()
            );

            assertEquals(
                    2,
                    firstPage.getFirst().cargo().size()
            );

            var secondPage = shipmentRepository.findPage(
                    organizationA,
                    Optional.empty(),
                    Optional.empty(),
                    1,
                    1
            );

            assertEquals(1, secondPage.size());

            assertEquals(
                    emptyShipmentId,
                    secondPage.getFirst().id()
            );

            assertTrue(
                    secondPage.getFirst().cargo().isEmpty()
            );

            assertTrue(
                    shipmentRepository.findById(
                            organizationA,
                            emptyShipmentId
                    ).orElseThrow().cargo().isEmpty()
            );

            var thirdPage = shipmentRepository.findPage(
                    organizationA,
                    Optional.empty(),
                    Optional.empty(),
                    1,
                    2
            );

            assertTrue(thirdPage.isEmpty());

            return null;
        });
    }

    @Test
    void repositoryFiltersShipmentsByStatus() {

        UUID cancelledShipmentId = UUID.randomUUID();

        assertEquals(
                1,
                insertShipment(
                        adminJdbc,
                        cancelledShipmentId,
                        organizationA,
                        originA,
                        destinationA
                )
        );

        assertEquals(
                1,
                adminJdbc.update("""
                        UPDATE public.shipments
                        SET status = 'CANCELLED'
                        WHERE id = ?
                        """, cancelledShipmentId)
        );

        inTenant(contextA, () -> {

            var pending = shipmentRepository.findPage(
                    organizationA,
                    Optional.of(ShipmentStatus.PENDING),
                    Optional.empty(),
                    100,
                    0
            );

            assertEquals(1, pending.size());
            assertEquals(shipmentA, pending.getFirst().id());

            var cancelled = shipmentRepository.findPage(
                    organizationA,
                    Optional.of(ShipmentStatus.CANCELLED),
                    Optional.empty(),
                    100,
                    0
            );

            assertEquals(1, cancelled.size());

            assertEquals(
                    cancelledShipmentId,
                    cancelled.getFirst().id()
            );

            assertEquals(
                    ShipmentStatus.CANCELLED,
                    cancelled.getFirst().status()
            );

            var unfiltered = shipmentRepository.findPage(
                    organizationA,
                    Optional.empty(),
                    Optional.empty(),
                    100,
                    0
            );

            assertEquals(2, unfiltered.size());

            return null;
        });
    }

    @Test
    void repositoryRejectsInvalidPagination() {

        for (int limit : new int[]{-1, 0, 101}) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.empty(),
                            limit,
                            0
                    )
            );
        }

        assertThrows(
                IllegalArgumentException.class,
                () -> shipmentRepository.findPage(
                        organizationA,
                        Optional.empty(),
                        Optional.empty(),
                        100,
                        -1
                )
        );
    }

    // ========================================================
    // Transactional shipment persistence
    // ========================================================

    @Test
    void repositoryPersistsCompleteShipmentAggregate() {

        UUID additionalCargoId = createCargo(organizationA);

        ShipmentCargo first = new ShipmentCargo(
                UUID.randomUUID(),
                cargoA,
                10
        );

        ShipmentCargo second = new ShipmentCargo(
                UUID.randomUUID(),
                additionalCargoId,
                20
        );

        Shipment shipment = newShipment(
                organizationA,
                originA,
                destinationA,
                List.of(first, second)
        );

        inTenant(contextA, () -> {

            shipmentRepository.insert(
                    organizationA,
                    shipment
            );

            return null;
        });

        assertEquals(
                1,
                count(adminJdbc, "shipments", shipment.id())
        );

        assertEquals(
                1,
                count(adminJdbc, "shipment_cargo", first.id())
        );

        assertEquals(
                1,
                count(adminJdbc, "shipment_cargo", second.id())
        );

        inTenant(contextA, () -> {

            Shipment persisted =
                    shipmentRepository.findById(
                            organizationA,
                            shipment.id()
                    ).orElseThrow();

            assertEquals(shipment.id(), persisted.id());

            assertEquals(
                    shipment.organizationId(),
                    persisted.organizationId()
            );

            assertEquals(
                    shipment.reference(),
                    persisted.reference()
            );

            assertEquals(
                    shipment.originLocationId(),
                    persisted.originLocationId()
            );

            assertEquals(
                    shipment.destinationLocationId(),
                    persisted.destinationLocationId()
            );

            assertEquals(
                    shipment.availableForPickupAt(),
                    persisted.availableForPickupAt()
            );

            assertEquals(
                    shipment.deliveryWindowStart(),
                    persisted.deliveryWindowStart()
            );

            assertEquals(
                    shipment.deliveryWindowEnd(),
                    persisted.deliveryWindowEnd()
            );

            assertEquals(
                    shipment.status(),
                    persisted.status()
            );

            assertEquals(
                    shipment.createdAt(),
                    persisted.createdAt()
            );

            assertEquals(
                    shipment.updatedAt(),
                    persisted.updatedAt()
            );

            assertEquals(2, persisted.cargo().size());

            assertEquals(2L, persisted.demandRevision());

            assertEquals(
                    Set.of(first, second),
                    Set.copyOf(persisted.cargo())
            );

            return null;
        });
    }

    @Test
    void repositoryRollsBackWhenLaterCargoInsertionFails() {

        ShipmentCargo validLine = new ShipmentCargo(
                UUID.randomUUID(),
                cargoA,
                10
        );

        ShipmentCargo foreignLine = new ShipmentCargo(
                UUID.randomUUID(),
                cargoB,
                20
        );

        Shipment shipment = newShipment(
                organizationA,
                originA,
                destinationA,
                List.of(validLine, foreignLine)
        );

        assertSqlState("23503", () ->
                inTenant(contextA, () -> {

                    shipmentRepository.insert(
                            organizationA,
                            shipment
                    );

                    return null;
                })
        );

        assertEquals(
                0,
                count(adminJdbc, "shipments", shipment.id())
        );

        assertEquals(
                0,
                count(
                        adminJdbc,
                        "shipment_cargo",
                        validLine.id()
                )
        );

        assertEquals(
                0,
                count(
                        adminJdbc,
                        "shipment_cargo",
                        foreignLine.id()
                )
        );
    }

    @Test
    void repositoryParticipatesInCallerTransaction() {

        ShipmentCargo line = new ShipmentCargo(
                UUID.randomUUID(),
                cargoA,
                10
        );

        Shipment shipment = newShipment(
                organizationA,
                originA,
                destinationA,
                List.of(line)
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> inTenant(contextA, () -> {

                    shipmentRepository.insert(
                            organizationA,
                            shipment
                    );

                    assertTrue(
                            shipmentRepository.findById(
                                    organizationA,
                                    shipment.id()
                            ).isPresent()
                    );

                    throw new IllegalStateException(
                            "Intentional caller rollback"
                    );
                })
        );

        assertEquals(
                "Intentional caller rollback",
                exception.getMessage()
        );

        assertEquals(
                0,
                count(adminJdbc, "shipments", shipment.id())
        );

        assertEquals(
                0,
                count(adminJdbc, "shipment_cargo", line.id())
        );
    }

    @Test
    void repositoryRejectsInsertionWithoutTransaction() {

        ShipmentCargo line = new ShipmentCargo(
                UUID.randomUUID(),
                cargoA,
                10
        );

        Shipment shipment = newShipment(
                organizationA,
                originA,
                destinationA,
                List.of(line)
        );

        TenantContextHolder.establish(contextA);

        try {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> shipmentRepository.insert(
                            organizationA,
                            shipment
                    )
            );

        } finally {

            TenantContextHolder.clear();
        }

        assertEquals(
                0,
                count(adminJdbc, "shipments", shipment.id())
        );

        assertEquals(
                0,
                count(adminJdbc, "shipment_cargo", line.id())
        );
    }

    @Test
    void repositoryRejectsCrossOrganizationShipmentCreation() {

        ShipmentCargo line = new ShipmentCargo(
                UUID.randomUUID(),
                cargoB,
                10
        );

        Shipment shipment = newShipment(
                organizationB,
                originB,
                destinationB,
                List.of(line)
        );

        assertSqlState("42501", () ->
                inTenant(contextA, () -> {

                    shipmentRepository.insert(
                            organizationB,
                            shipment
                    );

                    return null;
                })
        );

        assertEquals(
                0,
                count(adminJdbc, "shipments", shipment.id())
        );

        assertEquals(
                0,
                count(adminJdbc, "shipment_cargo", line.id())
        );
    }

    @Test
    void repositoryRejectsMismatchedShipmentOwnership() {

        ShipmentCargo line = new ShipmentCargo(
                UUID.randomUUID(),
                cargoA,
                10
        );

        Shipment shipment = newShipment(
                organizationA,
                originA,
                destinationA,
                List.of(line)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> inTenant(contextA, () -> {

                    shipmentRepository.insert(
                            organizationB,
                            shipment
                    );

                    return null;
                })
        );

        assertEquals(
                0,
                count(adminJdbc, "shipments", shipment.id())
        );

        assertEquals(
                0,
                count(adminJdbc, "shipment_cargo", line.id())
        );
    }

    // ========================================================
    // Shipment aggregate fixture
    // ========================================================

    private Shipment newShipment(
            UUID organizationId,
            UUID originId,
            UUID destinationId,
            List<ShipmentCargo> cargo
    ) {

        UUID id = UUID.randomUUID();

        Instant createdAt =
                Instant.parse("2027-01-01T12:00:00Z");

        return new Shipment(

                id,
                organizationId,
                "SHIP-" + id,

                originId,
                destinationId,

                Instant.parse("2027-01-04T08:00:00Z"),
                Instant.parse("2027-01-05T08:00:00Z"),
                Instant.parse("2027-01-05T17:00:00Z"),

                ShipmentStatus.PENDING,

                0L,

                cargo,

                createdAt,
                createdAt
        );
    }

    // ========================================================
    // Shipment application service
    // ========================================================

    @Test
    void serviceCreatesPendingShipmentWithGeneratedIdentities() {

        String reference = "SERVICE-" + UUID.randomUUID();

        Shipment shipment;

        TenantContextHolder.establish(contextA);

        try {

            shipment = createThroughService(
                    reference,
                    List.of(
                            new ShipmentService.RequestedCargo(
                                    cargoA,
                                    25
                            )
                    )
            );

            assertNotNull(shipment.id());

            assertEquals(
                    organizationA,
                    shipment.organizationId()
            );

            assertEquals(reference, shipment.reference());

            assertEquals(
                    ShipmentStatus.PENDING,
                    shipment.status()
            );

            assertEquals(
                    originA,
                    shipment.originLocationId()
            );

            assertEquals(
                    destinationA,
                    shipment.destinationLocationId()
            );

            assertEquals(1, shipment.cargo().size());

            assertEquals(1L, shipment.demandRevision());

            ShipmentCargo line =
                    shipment.cargo().getFirst();

            assertNotNull(line.id());
            assertEquals(cargoA, line.cargoId());
            assertEquals(25, line.quantity());

            assertNotNull(shipment.createdAt());

            assertEquals(
                    shipment.createdAt(),
                    shipment.updatedAt()
            );

            assertEquals(
                    shipment,
                    shipmentService.findById(
                            organizationA,
                            shipment.id()
                    ).orElseThrow()
            );

            assertTrue(
                    shipmentService.findPage(
                            organizationA,
                            Optional.of(ShipmentStatus.PENDING),
                            Optional.empty(),
                            100,
                            0
                    ).stream().anyMatch(
                            item -> item.id().equals(
                                    shipment.id()
                            )
                    )
            );

        } finally {

            TenantContextHolder.clear();
        }

        assertEquals(
                1,
                count(adminJdbc, "shipments", shipment.id())
        );

        assertEquals(
                1,
                count(
                        adminJdbc,
                        "shipment_cargo",
                        shipment.cargo().getFirst().id()
                )
        );
    }

    @Test
    void serviceRejectsEmptyAndDuplicateCargoComposition() {

        String emptyReference =
                "EMPTY-" + UUID.randomUUID();

        String duplicateReference =
                "DUPLICATE-" + UUID.randomUUID();

        TenantContextHolder.establish(contextA);

        try {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> createThroughService(
                            emptyReference,
                            List.of()
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> createThroughService(
                            duplicateReference,
                            List.of(
                                    new ShipmentService.RequestedCargo(
                                            cargoA,
                                            10
                                    ),
                                    new ShipmentService.RequestedCargo(
                                            cargoA,
                                            20
                                    )
                            )
                    )
            );

        } finally {

            TenantContextHolder.clear();
        }

        assertEquals(
                0,
                countShipmentsByReference(
                        organizationA,
                        emptyReference
                )
        );

        assertEquals(
                0,
                countShipmentsByReference(
                        organizationA,
                        duplicateReference
                )
        );
    }

    @Test
    void serviceRollsBackCrossOrganizationCargoCreation() {

        String reference =
                "FOREIGN-CARGO-" + UUID.randomUUID();

        TenantContextHolder.establish(contextA);

        try {

            assertSqlState("23503", () ->
                    createThroughService(
                            reference,
                            List.of(
                                    new ShipmentService.RequestedCargo(
                                            cargoA,
                                            10
                                    ),
                                    new ShipmentService.RequestedCargo(
                                            cargoB,
                                            20
                                    )
                            )
                    )
            );

        } finally {

            TenantContextHolder.clear();
        }

        assertEquals(
                0,
                countShipmentsByReference(
                        organizationA,
                        reference
                )
        );
    }

    @Test
    void serviceRetrievalPreservesTenantIsolation() {

        TenantContextHolder.establish(contextA);

        try {

            assertTrue(
                    shipmentService.findById(
                            organizationA,
                            shipmentA
                    ).isPresent()
            );

            assertTrue(
                    shipmentService.findById(
                            organizationB,
                            shipmentB
                    ).isEmpty()
            );

            assertTrue(
                    shipmentService.findPage(
                            organizationB,
                            Optional.empty(),
                            Optional.empty(),
                            100,
                            0
                    ).isEmpty()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // Application service fixtures
    // ========================================================

    private Shipment createThroughService(
            String reference,
            List<ShipmentService.RequestedCargo> cargo
    ) {

        return shipmentService.create(

                organizationA,
                reference,

                originA,
                destinationA,

                Instant.parse("2027-01-04T08:00:00Z"),
                Instant.parse("2027-01-05T08:00:00Z"),
                Instant.parse("2027-01-05T17:00:00Z"),

                cargo
        );
    }

    private int countShipmentsByReference(
            UUID organizationId,
            String reference
    ) {

        return adminJdbc.queryForObject("""
                SELECT COUNT(*)
                FROM public.shipments
                WHERE organization_id = ?
                  AND reference = ?
                """,

                Integer.class,
                organizationId,
                reference
        );
    }

    // ========================================================
    // Shipment demand revision tracking
    // ========================================================

    @Test
    void shipmentHeaderChangesIncrementDemandRevision() {

        inTenant(contextA, () -> {

            long initial = demandRevision(
                    organizationA,
                    shipmentA
            );

            assertEquals(1L, initial);

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipments
                            SET reference = ?
                            WHERE id = ?
                            """,
                            "REVISED-" + shipmentA,
                            shipmentA
                    )
            );

            assertEquals(
                    initial + 1,
                    demandRevision(organizationA, shipmentA)
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipments
                            SET delivery_window_end =
                                delivery_window_end
                                    + INTERVAL '1 hour'
                            WHERE id = ?
                            """, shipmentA)
            );

            assertEquals(
                    initial + 2,
                    demandRevision(organizationA, shipmentA)
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipments
                            SET status = 'CANCELLED'
                            WHERE id = ?
                            """, shipmentA)
            );

            assertEquals(
                    initial + 3,
                    demandRevision(organizationA, shipmentA)
            );

            return null;
        });
    }

    @Test
    void cargoCompositionChangesIncrementDemandRevision() {

        UUID additionalCargoId = createCargo(organizationA);
        UUID additionalLineId = UUID.randomUUID();

        inTenant(contextA, () -> {

            long initial = demandRevision(
                    organizationA,
                    shipmentA
            );

            assertEquals(
                    1,
                    insertLine(
                            jdbcTemplate,
                            additionalLineId,
                            organizationA,
                            shipmentA,
                            additionalCargoId,
                            10
                    )
            );

            assertEquals(
                    initial + 1,
                    demandRevision(organizationA, shipmentA)
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipment_cargo
                            SET quantity = 20
                            WHERE id = ?
                            """, additionalLineId)
            );

            assertEquals(
                    initial + 2,
                    demandRevision(organizationA, shipmentA)
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            DELETE FROM public.shipment_cargo
                            WHERE id = ?
                            """, additionalLineId)
            );

            assertEquals(
                    initial + 3,
                    demandRevision(organizationA, shipmentA)
            );

            return null;
        });
    }

    @Test
    void noOpAndMetadataUpdatesPreserveDemandRevision() {

        inTenant(contextA, () -> {

            long initial = demandRevision(
                    organizationA,
                    shipmentA
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipments
                            SET reference = reference
                            WHERE id = ?
                            """, shipmentA)
            );

            assertEquals(
                    initial,
                    demandRevision(organizationA, shipmentA)
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipment_cargo
                            SET quantity = quantity
                            WHERE id = ?
                            """, lineA)
            );

            assertEquals(
                    initial,
                    demandRevision(organizationA, shipmentA)
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipments
                            SET updated_at =
                                updated_at + INTERVAL '1 second'
                            WHERE id = ?
                            """, shipmentA)
            );

            assertEquals(
                    initial,
                    demandRevision(organizationA, shipmentA)
            );

            return null;
        });
    }

    @Test
    void sharedCargoCatalogChangesPreserveDemandRevision() {

        inTenant(contextA, () -> {

            long initial = demandRevision(
                    organizationA,
                    shipmentA
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.cargo
                            SET name = ?
                            WHERE id = ?
                            """,
                            "Revised Cargo " + cargoA,
                            cargoA
                    )
            );

            assertEquals(
                    initial,
                    demandRevision(organizationA, shipmentA)
            );

            return null;
        });
    }

    @Test
    void cargoReassignmentIncrementsBothShipmentRevisions() {

        UUID targetShipmentId = UUID.randomUUID();

        assertEquals(
                1,
                insertShipment(
                        adminJdbc,
                        targetShipmentId,
                        organizationA,
                        originA,
                        destinationA
                )
        );

        inTenant(contextA, () -> {

            long sourceRevision = demandRevision(
                    organizationA,
                    shipmentA
            );

            long targetRevision = demandRevision(
                    organizationA,
                    targetShipmentId
            );

            assertEquals(0L, targetRevision);

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipment_cargo
                            SET shipment_id = ?
                            WHERE id = ?
                            """,
                            targetShipmentId,
                            lineA
                    )
            );

            assertEquals(
                    sourceRevision + 1,
                    demandRevision(
                            organizationA,
                            shipmentA
                    )
            );

            assertEquals(
                    targetRevision + 1,
                    demandRevision(
                            organizationA,
                            targetShipmentId
                    )
            );

            assertTrue(
                    shipmentRepository.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow().cargo().isEmpty()
            );

            var target = shipmentRepository.findById(
                    organizationA,
                    targetShipmentId
            ).orElseThrow();

            assertEquals(1, target.cargo().size());
            assertEquals(lineA, target.cargo().getFirst().id());

            return null;
        });
    }

    @Test
    void invalidDemandRevisionTransitionsAreRejected() {

        long initial = inTenant(
                contextA,
                () -> demandRevision(
                        organizationA,
                        shipmentA
                )
        );

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.shipments
                                SET demand_revision =
                                    demand_revision - 1
                                WHERE id = ?
                                """, shipmentA)
                )
        );

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.shipments
                                SET demand_revision =
                                    demand_revision + 2
                                WHERE id = ?
                                """, shipmentA)
                )
        );

        assertEquals(
                initial,
                inTenant(
                        contextA,
                        () -> demandRevision(
                                organizationA,
                                shipmentA
                        )
                )
        );
    }

    @Test
    void rollbackPreservesOriginalDemandRevision() {

        long initial = inTenant(
                contextA,
                () -> demandRevision(
                        organizationA,
                        shipmentA
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> inTenant(contextA, () -> {

                    assertEquals(
                            1,
                            jdbcTemplate.update("""
                                    UPDATE public.shipment_cargo
                                    SET quantity = 100
                                    WHERE id = ?
                                    """, lineA)
                    );

                    assertEquals(
                            initial + 1,
                            demandRevision(
                                    organizationA,
                                    shipmentA
                            )
                    );

                    throw new IllegalStateException(
                            "Intentional revision rollback"
                    );
                })
        );

        inTenant(contextA, () -> {

            var shipment = shipmentRepository.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            assertEquals(
                    initial,
                    shipment.demandRevision()
            );

            assertEquals(
                    4,
                    shipment.cargo().getFirst().quantity()
            );

            return null;
        });
    }

    private long demandRevision(
            UUID organizationId,
            UUID shipmentId
    ) {

        return shipmentRepository.findById(
                organizationId,
                shipmentId
        ).orElseThrow().demandRevision();
    }

    // ========================================================
    // Shipment cancellation
    // ========================================================

    @Test
    void serviceCancelsShipmentAndPreservesTransportationDemand() {

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            Shipment cancelled = shipmentService.cancel(
                    organizationA,
                    shipmentA,
                    before.demandRevision()
            );

            assertEquals(
                    ShipmentStatus.CANCELLED,
                    cancelled.status()
            );

            assertEquals(
                    before.demandRevision() + 1,
                    cancelled.demandRevision()
            );

            assertEquals(before.id(), cancelled.id());

            assertEquals(
                    before.organizationId(),
                    cancelled.organizationId()
            );

            assertEquals(
                    before.reference(),
                    cancelled.reference()
            );

            assertEquals(
                    before.originLocationId(),
                    cancelled.originLocationId()
            );

            assertEquals(
                    before.destinationLocationId(),
                    cancelled.destinationLocationId()
            );

            assertEquals(
                    before.availableForPickupAt(),
                    cancelled.availableForPickupAt()
            );

            assertEquals(
                    before.deliveryWindowStart(),
                    cancelled.deliveryWindowStart()
            );

            assertEquals(
                    before.deliveryWindowEnd(),
                    cancelled.deliveryWindowEnd()
            );

            assertEquals(
                    before.cargo(),
                    cancelled.cargo()
            );

            assertEquals(
                    before.createdAt(),
                    cancelled.createdAt()
            );

            assertFalse(
                    cancelled.updatedAt().isBefore(
                            before.updatedAt()
                    )
            );

            assertTrue(
                    shipmentService.findPage(
                            organizationA,
                            Optional.of(ShipmentStatus.PENDING),
                            Optional.empty(),
                            100,
                            0
                    ).isEmpty()
            );

            var cancelledShipments =
                    shipmentService.findPage(
                            organizationA,
                            Optional.of(ShipmentStatus.CANCELLED),
                            Optional.empty(),
                            100,
                            0
                    );

            assertEquals(1, cancelledShipments.size());

            assertEquals(
                    cancelled,
                    cancelledShipments.getFirst()
            );

        } finally {

            TenantContextHolder.clear();
        }

        assertEquals(
                1,
                count(adminJdbc, "shipments", shipmentA)
        );

        assertEquals(
                1,
                count(adminJdbc, "shipment_cargo", lineA)
        );
    }

    @Test
    void serviceRejectsCancellationBasedOnStaleDemandRevision() {

        long originalRevision = inTenant(
                contextA,
                () -> demandRevision(
                        organizationA,
                        shipmentA
                )
        );

        inTenant(contextA, () -> {

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipment_cargo
                            SET quantity = 12
                            WHERE id = ?
                            """, lineA)
            );

            return null;
        });

        TenantContextHolder.establish(contextA);

        try {

            assertThrows(
                    OptimisticLockingFailureException.class,
                    () -> shipmentService.cancel(
                            organizationA,
                            shipmentA,
                            originalRevision
                    )
            );

            Shipment current = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            assertEquals(
                    ShipmentStatus.PENDING,
                    current.status()
            );

            assertEquals(
                    originalRevision + 1,
                    current.demandRevision()
            );

            assertEquals(
                    12,
                    current.cargo().getFirst().quantity()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    @Test
    void serviceRejectsRepeatedShipmentCancellation() {

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            Shipment cancelled = shipmentService.cancel(
                    organizationA,
                    shipmentA,
                    before.demandRevision()
            );

            assertThrows(
                    IllegalStateException.class,
                    () -> shipmentService.cancel(
                            organizationA,
                            shipmentA,
                            cancelled.demandRevision()
                    )
            );

            assertThrows(
                    OptimisticLockingFailureException.class,
                    () -> shipmentService.cancel(
                            organizationA,
                            shipmentA,
                            before.demandRevision()
                    )
            );

            assertEquals(
                    cancelled,
                    shipmentService.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    @Test
    void serviceRejectsCrossOrganizationCancellation() {

        long foreignRevision = inTenant(
                contextB,
                () -> demandRevision(
                        organizationB,
                        shipmentB
                )
        );

        TenantContextHolder.establish(contextA);

        try {

            assertThrows(
                    NoSuchElementException.class,
                    () -> shipmentService.cancel(
                            organizationB,
                            shipmentB,
                            foreignRevision
                    )
            );

            assertThrows(
                    NoSuchElementException.class,
                    () -> shipmentService.cancel(
                            organizationA,
                            shipmentB,
                            foreignRevision
                    )
            );

        } finally {

            TenantContextHolder.clear();
        }

        inTenant(contextB, () -> {

            Shipment current = shipmentRepository.findById(
                    organizationB,
                    shipmentB
            ).orElseThrow();

            assertEquals(
                    ShipmentStatus.PENDING,
                    current.status()
            );

            assertEquals(
                    foreignRevision,
                    current.demandRevision()
            );

            return null;
        });
    }

    @Test
    void serviceRejectsNegativeExpectedCancellationRevision() {

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            assertThrows(
                    IllegalArgumentException.class,
                    () -> shipmentService.cancel(
                            organizationA,
                            shipmentA,
                            -1L
                    )
            );

            assertEquals(
                    before,
                    shipmentService.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // Shipment aggregate modification
    // ========================================================

    @Test
    void serviceReconcilesCargoAndPreservesExistingLineIdentities() {

        UUID unchangedCargo = createCargo(organizationA);
        UUID removedCargo = createCargo(organizationA);
        UUID addedCargo = createCargo(organizationA);

        UUID unchangedLine = UUID.randomUUID();
        UUID removedLine = UUID.randomUUID();

        UUID newDestination = createLocation(organizationA);

        assertEquals(
                1,
                insertLine(
                        adminJdbc,
                        unchangedLine,
                        organizationA,
                        shipmentA,
                        unchangedCargo,
                        10
                )
        );

        assertEquals(
                1,
                insertLine(
                        adminJdbc,
                        removedLine,
                        organizationA,
                        shipmentA,
                        removedCargo,
                        5
                )
        );

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            String newReference =
                    "MODIFIED-" + shipmentA;

            Instant newDeadline =
                    before.deliveryWindowEnd().plusSeconds(3600);

            Shipment modified = shipmentService.modify(

                    organizationA,
                    shipmentA,
                    before.demandRevision(),

                    newReference,

                    before.originLocationId(),
                    newDestination,

                    before.availableForPickupAt(),
                    before.deliveryWindowStart(),
                    newDeadline,

                    List.of(
                            new ShipmentService.RequestedCargo(
                                    cargoA, 120
                            ),
                            new ShipmentService.RequestedCargo(
                                    unchangedCargo, 10
                            ),
                            new ShipmentService.RequestedCargo(
                                    addedCargo, 25
                            )
                    )
            );

            assertEquals(before.id(), modified.id());

            assertEquals(
                    before.createdAt(),
                    modified.createdAt()
            );

            assertEquals(
                    ShipmentStatus.PENDING,
                    modified.status()
            );

            assertEquals(newReference, modified.reference());

            assertEquals(
                    newDestination,
                    modified.destinationLocationId()
            );

            assertEquals(
                    newDeadline,
                    modified.deliveryWindowEnd()
            );

            assertEquals(3, modified.cargo().size());

            ShipmentCargo changed =
                    findCargoLine(modified, cargoA);

            assertEquals(lineA, changed.id());
            assertEquals(120, changed.quantity());

            ShipmentCargo unchanged =
                    findCargoLine(modified, unchangedCargo);

            assertEquals(unchangedLine, unchanged.id());
            assertEquals(10, unchanged.quantity());

            ShipmentCargo added =
                    findCargoLine(modified, addedCargo);

            assertEquals(25, added.quantity());
            assertNotEquals(removedLine, added.id());

            assertTrue(
                    modified.cargo().stream().noneMatch(
                            line -> line.cargoId().equals(
                                    removedCargo
                            )
                    )
            );

            // One header change, one deletion,
            // one quantity change and one insertion.

            assertEquals(
                    before.demandRevision() + 4,
                    modified.demandRevision()
            );

            assertEquals(
                    modified,
                    shipmentService.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow()
            );

        } finally {

            TenantContextHolder.clear();
        }

        assertEquals(
                0,
                count(adminJdbc, "shipment_cargo", removedLine)
        );

        assertEquals(
                1,
                count(adminJdbc, "cargo", removedCargo)
        );
    }

    @Test
    void servicePreservesRevisionAndTimestampForNoOpModification() {

        UUID additionalCargo = createCargo(organizationA);

        assertEquals(
                1,
                insertLine(
                        adminJdbc,
                        UUID.randomUUID(),
                        organizationA,
                        shipmentA,
                        additionalCargo,
                        10
                )
        );

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            List<ShipmentService.RequestedCargo> reordered =
                    before.cargo()
                            .reversed()
                            .stream()
                            .map(line ->
                                    new ShipmentService.RequestedCargo(
                                            line.cargoId(),
                                            line.quantity()
                                    )
                            )
                            .toList();

            Shipment result = modifyThroughService(
                    before,
                    before.demandRevision(),
                    before.reference(),
                    reordered
            );

            assertEquals(before, result);

            assertEquals(
                    before,
                    shipmentService.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    @Test
    void serviceRejectsStaleShipmentModification() {

        Shipment original = inTenant(
                contextA,
                () -> shipmentRepository.findById(
                        organizationA,
                        shipmentA
                ).orElseThrow()
        );

        inTenant(contextA, () -> {

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.shipment_cargo
                            SET quantity = 50
                            WHERE id = ?
                            """, lineA)
            );

            return null;
        });

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            assertThrows(
                    OptimisticLockingFailureException.class,
                    () -> modifyThroughService(

                            original,
                            original.demandRevision(),
                            "STALE-" + shipmentA,

                            List.of(
                                    new ShipmentService.RequestedCargo(
                                            cargoA, 100
                                    )
                            )
                    )
            );

            assertEquals(
                    before,
                    shipmentService.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    @Test
    void serviceRollsBackEntireModificationAfterCargoFailure() {

        UUID removableCargo = createCargo(organizationA);
        UUID removableLine = UUID.randomUUID();

        assertEquals(
                1,
                insertLine(
                        adminJdbc,
                        removableLine,
                        organizationA,
                        shipmentA,
                        removableCargo,
                        10
                )
        );

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            assertSqlState("23503", () ->
                    modifyThroughService(

                            before,
                            before.demandRevision(),
                            "ROLLBACK-" + shipmentA,

                            List.of(
                                    new ShipmentService.RequestedCargo(
                                            cargoA, 100
                                    ),
                                    new ShipmentService.RequestedCargo(
                                            cargoB, 20
                                    )
                            )
                    )
            );

            Shipment after = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            // Header changes, cargo deletion, quantity changes
            // and revision increments must all be rolled back.

            assertEquals(before, after);

            assertEquals(
                    removableLine,
                    findCargoLine(
                            after,
                            removableCargo
                    ).id()
            );

            assertEquals(
                    4,
                    findCargoLine(after, cargoA).quantity()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    @Test
    void serviceRejectsModificationOfCancelledShipment() {

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            Shipment cancelled = shipmentService.cancel(
                    organizationA,
                    shipmentA,
                    before.demandRevision()
            );

            assertThrows(
                    IllegalStateException.class,
                    () -> modifyThroughService(

                            cancelled,
                            cancelled.demandRevision(),
                            "INVALID-" + shipmentA,

                            List.of(
                                    new ShipmentService.RequestedCargo(
                                            cargoA, 50
                                    )
                            )
                    )
            );

            assertEquals(
                    cancelled,
                    shipmentService.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    @Test
    void serviceRejectsInvalidModificationComposition() {

        TenantContextHolder.establish(contextA);

        try {

            Shipment before = shipmentService.findById(
                    organizationA,
                    shipmentA
            ).orElseThrow();

            assertThrows(
                    IllegalArgumentException.class,
                    () -> modifyThroughService(
                            before,
                            before.demandRevision(),
                            before.reference(),
                            List.of()
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> modifyThroughService(
                            before,
                            before.demandRevision(),
                            before.reference(),
                            List.of(
                                    new ShipmentService.RequestedCargo(
                                            cargoA, 10
                                    ),
                                    new ShipmentService.RequestedCargo(
                                            cargoA, 20
                                    )
                            )
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> modifyThroughService(
                            before,
                            -1L,
                            before.reference(),
                            List.of(
                                    new ShipmentService.RequestedCargo(
                                            cargoA, 10
                                    )
                            )
                    )
            );

            assertEquals(
                    before,
                    shipmentService.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    @Test
    void serviceRejectsCrossOrganizationShipmentModification() {

        Shipment foreign = inTenant(
                contextB,
                () -> shipmentRepository.findById(
                        organizationB,
                        shipmentB
                ).orElseThrow()
        );

        TenantContextHolder.establish(contextA);

        try {

            assertThrows(
                    NoSuchElementException.class,
                    () -> modifyThroughService(

                            foreign,
                            foreign.demandRevision(),
                            "FOREIGN-" + shipmentB,

                            List.of(
                                    new ShipmentService.RequestedCargo(
                                            cargoB, 100
                                    )
                            )
                    )
            );

        } finally {

            TenantContextHolder.clear();
        }

        assertEquals(
                foreign,
                inTenant(
                        contextB,
                        () -> shipmentRepository.findById(
                                organizationB,
                                shipmentB
                        ).orElseThrow()
                )
        );
    }

    // ========================================================
    // Shipment modification fixtures
    // ========================================================

    private Shipment modifyThroughService(
            Shipment original,
            long expectedRevision,
            String reference,
            List<ShipmentService.RequestedCargo> cargo
    ) {

        return shipmentService.modify(

                original.organizationId(),
                original.id(),
                expectedRevision,

                reference,

                original.originLocationId(),
                original.destinationLocationId(),

                original.availableForPickupAt(),
                original.deliveryWindowStart(),
                original.deliveryWindowEnd(),

                cargo
        );
    }

    private ShipmentCargo findCargoLine(
            Shipment shipment,
            UUID cargoId
    ) {

        return shipment.cargo()
                .stream()
                .filter(line ->
                        line.cargoId().equals(cargoId)
                )
                .findFirst()
                .orElseThrow();
    }

    // ========================================================
    // Fixture helpers
    // ========================================================

    // ========================================================
    // Shipment reference filtering
    // ========================================================

    @Test
    void referenceFilterPreservesTenantIsolationAndCargoComposition() {

        assertEquals(
                1,
                adminJdbc.update("""
                        UPDATE public.shipments
                        SET reference = ?
                        WHERE id = ?
                          AND organization_id = ?
                        """,
                        "SEARCH-Alpha_%001",
                        shipmentA,
                        organizationA
                )
        );

        assertEquals(
                1,
                adminJdbc.update("""
                        UPDATE public.shipments
                        SET reference = ?
                        WHERE id = ?
                          AND organization_id = ?
                        """,
                        "SEARCH-Alpha-002",
                        shipmentB,
                        organizationB
                )
        );

        inTenant(contextA, () -> {

            // Case-insensitive partial reference matching.

            var matches = shipmentService.findPage(
                    organizationA,
                    Optional.of(ShipmentStatus.PENDING),
                    Optional.of("search-alpha"),
                    100,
                    0L
            );

            assertEquals(1, matches.size());

            Shipment match = matches.getFirst();

            assertEquals(shipmentA, match.id());

            assertEquals(
                    "SEARCH-Alpha_%001",
                    match.reference()
            );

            assertEquals(1, match.cargo().size());
            assertEquals(4, match.cargo().getFirst().quantity());

            // Wildcard characters are treated literally.

            for (String reference : List.of("_", "%", "_%")) {

                var literalMatches = shipmentRepository.findPage(
                        organizationA,
                        Optional.empty(),
                        Optional.of(reference),
                        100,
                        0L
                );

                assertEquals(1, literalMatches.size());

                assertEquals(
                        shipmentA,
                        literalMatches.getFirst().id()
                );
            }

            assertTrue(
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.of("Alpha_001"),
                            100,
                            0L
                    ).isEmpty()
            );

            assertTrue(
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.of("SEARCH-Alpha-002"),
                            100,
                            0L
                    ).isEmpty()
            );

            // Reference matching cannot bypass organizational RLS.

            assertTrue(
                    shipmentRepository.findPage(
                            organizationB,
                            Optional.empty(),
                            Optional.of("search-alpha"),
                            100,
                            0L
                    ).isEmpty()
            );

            // Status and reference filters apply together.

            assertTrue(
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.of(ShipmentStatus.CANCELLED),
                            Optional.of("search-alpha"),
                            100,
                            0L
                    ).isEmpty()
            );

            // Filtering precedes pagination.

            assertEquals(
                    1,
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.of("search-alpha"),
                            1,
                            0L
                    ).size()
            );

            assertTrue(
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.of("search-alpha"),
                            1,
                            1L
                    ).isEmpty()
            );

            // Surrounding whitespace is normalized.

            assertEquals(
                    shipmentA,
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.of("  search-alpha  "),
                            100,
                            0L
                    ).getFirst().id()
            );

            // An empty filter behaves like no reference filter.

            assertEquals(
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.empty(),
                            100,
                            0L
                    ),
                    shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.of("   "),
                            100,
                            0L
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> shipmentRepository.findPage(
                            organizationA,
                            Optional.empty(),
                            Optional.of("A".repeat(101)),
                            100,
                            0L
                    )
            );

            return null;
        });
    }

    // ========================================================
    // Geographic shipment projection
    // ========================================================

    @Test
    void geographicRepositoryReturnsShipmentEndpointSnapshot() {

        adminJdbc.update("""
                UPDATE public.operational_locations
                SET latitude = 40.25,
                    longitude = -105.50
                WHERE id = ?
                """,
                destinationA
        );

        inTenant(contextA, () -> {

            PendingShipmentGeographicSnapshot snapshot =
                    geographicRepository.findPendingById(
                            organizationA,
                            shipmentA
                    ).orElseThrow();

            Shipment shipment =
                    shipmentRepository.findById(
                            organizationA,
                            shipmentA
                    ).orElseThrow();

            assertEquals(
                    organizationA,
                    snapshot.organizationId()
            );

            assertEquals(
                    shipmentA,
                    snapshot.shipmentId()
            );

            assertEquals(
                    shipment.reference(),
                    snapshot.reference()
            );

            assertEquals(
                    shipment.demandRevision(),
                    snapshot.demandRevision()
            );

            assertEquals(
                    originA,
                    snapshot.origin().locationId()
            );

            assertEquals(
                    destinationA,
                    snapshot.destination().locationId()
            );

            assertEquals(
                    39.75,
                    snapshot.origin().coordinates().latitude()
            );

            assertEquals(
                    -104.95,
                    snapshot.origin().coordinates().longitude()
            );

            assertEquals(
                    40.25,
                    snapshot.destination().coordinates().latitude()
            );

            assertEquals(
                    -105.50,
                    snapshot.destination().coordinates().longitude()
            );

            assertNotNull(
                    snapshot.origin().locationUpdatedAt()
            );

            assertNotNull(
                    snapshot.destination().locationUpdatedAt()
            );

            assertEquals(
                    shipment.availableForPickupAt(),
                    snapshot.availableForPickupAt()
            );

            assertEquals(
                    shipment.deliveryWindowStart(),
                    snapshot.deliveryWindowStart()
            );

            assertEquals(
                    shipment.deliveryWindowEnd(),
                    snapshot.deliveryWindowEnd()
            );

            return null;
        });
    }

    @Test
    void geographicRepositoryExcludesOtherOrganizations() {

        inTenant(contextA, () -> {

            assertTrue(
                    geographicRepository.findPendingById(
                            organizationB,
                            shipmentB
                    ).isEmpty()
            );

            assertTrue(
                    geographicRepository.findPendingById(
                            organizationA,
                            shipmentB
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void geographicRepositoryExcludesCancelledShipments() {

        adminJdbc.update("""
                UPDATE public.shipments
                SET status = 'CANCELLED'
                WHERE id = ?
                """,
                shipmentA
        );

        inTenant(contextA, () -> {

            assertTrue(
                    geographicRepository.findPendingById(
                            organizationA,
                            shipmentA
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void geographicRepositorySelectsOverlappingPendingCandidates() {

        Instant windowStart =
                Instant.parse("2027-01-05T08:00:00Z");

        Instant windowEnd =
                Instant.parse("2027-01-05T17:00:00Z");

        setGeographicDeliveryWindow(
                shipmentA,
                "2027-01-05T08:00:00Z",
                "2027-01-05T17:00:00Z",
                "PENDING"
        );

        setGeographicDeliveryWindow(
                shipmentB,
                "2027-01-05T08:00:00Z",
                "2027-01-05T17:00:00Z",
                "PENDING"
        );

        UUID overlappingEarlier =
                createGeographicCandidate(
                        "2027-01-05T07:00:00Z",
                        "2027-01-05T09:00:00Z",
                        "PENDING"
                );

        UUID withinWindow =
                createGeographicCandidate(
                        "2027-01-05T10:00:00Z",
                        "2027-01-05T12:00:00Z",
                        "PENDING"
                );

        UUID overlappingLater =
                createGeographicCandidate(
                        "2027-01-05T16:00:00Z",
                        "2027-01-05T18:00:00Z",
                        "PENDING"
                );

        createGeographicCandidate(
                "2027-01-05T06:00:00Z",
                "2027-01-05T08:00:00Z",
                "PENDING"
        );

        createGeographicCandidate(
                "2027-01-05T17:00:00Z",
                "2027-01-05T19:00:00Z",
                "PENDING"
        );

        createGeographicCandidate(
                "2027-01-05T09:00:00Z",
                "2027-01-05T11:00:00Z",
                "CANCELLED"
        );

        inTenant(contextA, () -> {

            List<PendingShipmentGeographicSnapshot> candidates =
                    geographicRepository.findPendingCandidates(
                            organizationA,
                            shipmentA,
                            windowStart,
                            windowEnd,
                            100
                    );

            assertEquals(
                    List.of(
                            overlappingEarlier,
                            withinWindow,
                            overlappingLater
                    ),
                    candidates.stream()
                            .map(
                                    PendingShipmentGeographicSnapshot::shipmentId
                            )
                            .toList()
            );

            assertTrue(
                    candidates.stream().allMatch(candidate ->
                            organizationA.equals(
                                    candidate.organizationId()
                            )
                    )
            );

            List<PendingShipmentGeographicSnapshot> limited =
                    geographicRepository.findPendingCandidates(
                            organizationA,
                            shipmentA,
                            windowStart,
                            windowEnd,
                            2
                    );

            assertEquals(
                    List.of(
                            overlappingEarlier,
                            withinWindow
                    ),
                    limited.stream()
                            .map(
                                    PendingShipmentGeographicSnapshot::shipmentId
                            )
                            .toList()
            );

            return null;
        });
    }

    @Test
    void geographicRepositoryRejectsInvalidQueryBounds() {

        Instant start =
                Instant.parse("2027-01-05T08:00:00Z");

        Instant end =
                Instant.parse("2027-01-05T17:00:00Z");

        inTenant(contextA, () -> {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> geographicRepository.findPendingCandidates(
                            organizationA,
                            shipmentA,
                            end,
                            start,
                            100
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> geographicRepository.findPendingCandidates(
                            organizationA,
                            shipmentA,
                            start,
                            end,
                            0
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> geographicRepository.findPendingCandidates(
                            organizationA,
                            shipmentA,
                            start,
                            end,
                            ShipmentGeographicRepository.MAX_QUERY_ROWS + 1
                    )
            );

            return null;
        });
    }

    // ========================================================
    // Consistent geographic discovery population
    // ========================================================

    @Test
    void discoveryPopulationReturnsReferenceAndCandidates() {

        Instant start =
                Instant.parse("2027-01-05T08:00:00Z");

        Instant end =
                Instant.parse("2027-01-05T17:00:00Z");

        setGeographicDeliveryWindow(
                shipmentA,
                "2027-01-05T08:00:00Z",
                "2027-01-05T17:00:00Z",
                "PENDING"
        );

        setGeographicDeliveryWindow(
                shipmentB,
                "2027-01-05T08:00:00Z",
                "2027-01-05T17:00:00Z",
                "PENDING"
        );

        UUID firstCandidate =
                createGeographicCandidate(
                        "2027-01-05T08:00:00Z",
                        "2027-01-05T10:00:00Z",
                        "PENDING"
                );

        UUID secondCandidate =
                createGeographicCandidate(
                        "2027-01-05T09:00:00Z",
                        "2027-01-05T11:00:00Z",
                        "PENDING"
                );

        createGeographicCandidate(
                "2027-01-05T09:00:00Z",
                "2027-01-05T11:00:00Z",
                "CANCELLED"
        );

        createGeographicCandidate(
                "2027-01-05T17:00:00Z",
                "2027-01-05T19:00:00Z",
                "PENDING"
        );

        inTenant(contextA, () -> {

            ShipmentGeographicDiscoveryPopulation population =
                    geographicRepository.findDiscoveryPopulation(
                            organizationA,
                            shipmentA,
                            start,
                            end,
                            100
                    ).orElseThrow();

            assertEquals(
                    shipmentA,
                    population.referenceShipment().shipmentId()
            );

            assertEquals(
                    organizationA,
                    population.referenceShipment().organizationId()
            );

            assertEquals(
                    0L,
                    population.policySnapshot().policyRevision()
            );

            assertFalse(
                    population.policySnapshot().isPersisted()
            );

            assertEquals(
                    List.of(
                            firstCandidate,
                            secondCandidate
                    ),
                    population.candidates().stream()
                            .map(
                                    PendingShipmentGeographicSnapshot::shipmentId
                            )
                            .toList()
            );

            ShipmentGeographicDiscoveryPopulation limited =
                    geographicRepository.findDiscoveryPopulation(
                            organizationA,
                            shipmentA,
                            start,
                            end,
                            1
                    ).orElseThrow();

            assertEquals(
                    shipmentA,
                    limited.referenceShipment().shipmentId()
            );

            assertEquals(
                    List.of(firstCandidate),
                    limited.candidates().stream()
                            .map(
                                    PendingShipmentGeographicSnapshot::shipmentId
                            )
                            .toList()
            );

            return null;
        });
    }

    @Test
    void discoveryPopulationReturnsPersistedPolicy() {

        Instant start =
                Instant.parse("2027-01-05T08:00:00Z");

        Instant end =
                Instant.parse("2027-01-05T17:00:00Z");

        assertEquals(
                1,
                adminJdbc.update("""
                        INSERT INTO public.geographic_compatibility_policies (
                            organization_id,
                            maximum_additional_distance_meters,
                            maximum_relative_distance_increase_fraction,
                            maximum_empty_transfer_distance_meters
                        )
                        VALUES (?, 5000, 0.15, 0)
                        """,
                        organizationA
                )
        );

        try {

            createGeographicCandidate(
                    "2027-01-05T08:00:00Z",
                    "2027-01-05T10:00:00Z",
                    "PENDING"
            );

            inTenant(contextA, () -> {

                ShipmentGeographicDiscoveryPopulation population =
                        geographicRepository.findDiscoveryPopulation(
                                organizationA,
                                shipmentA,
                                start,
                                end,
                                100
                        ).orElseThrow();

                var snapshot =
                        population.policySnapshot();

                assertEquals(
                        1L,
                        snapshot.policyRevision()
                );

                assertTrue(snapshot.isPersisted());

                assertEquals(
                        organizationA,
                        snapshot.policy().organizationId()
                );

                assertEquals(
                        5000.0,
                        snapshot.policy()
                                .maximumAdditionalDistanceMeters()
                                .orElseThrow()
                );

                assertEquals(
                        0.15,
                        snapshot.policy()
                                .maximumRelativeDistanceIncreaseFraction()
                                .orElseThrow()
                );

                assertTrue(
                        snapshot.policy()
                                .minimumConsolidationDistanceReductionMeters()
                                .isEmpty()
                );

                assertEquals(
                        0.0,
                        snapshot.policy()
                                .maximumEmptyTransferDistanceMeters()
                                .orElseThrow()
                );

                assertEquals(
                        1,
                        population.candidates().size()
                );

                return null;
            });

        } finally {

            adminJdbc.update("""
                    DELETE FROM public.geographic_compatibility_policies
                    WHERE organization_id = ?
                    """,
                    organizationA
            );
        }
    }

    @Test
    void discoveryPopulationPreservesReferenceWithoutCandidates() {

        Instant start =
                Instant.parse("2027-01-05T08:00:00Z");

        Instant end =
                Instant.parse("2027-01-05T17:00:00Z");

        inTenant(contextA, () -> {

            ShipmentGeographicDiscoveryPopulation population =
                    geographicRepository.findDiscoveryPopulation(
                            organizationA,
                            shipmentA,
                            start,
                            end,
                            100
                    ).orElseThrow();

            assertEquals(
                    shipmentA,
                    population.referenceShipment().shipmentId()
            );

            assertTrue(
                    population.candidates().isEmpty()
            );

            return null;
        });
    }

    @Test
    void discoveryPopulationRequiresExistingPendingReference() {

        Instant start =
                Instant.parse("2027-01-05T08:00:00Z");

        Instant end =
                Instant.parse("2027-01-05T17:00:00Z");

        createGeographicCandidate(
                "2027-01-05T08:00:00Z",
                "2027-01-05T10:00:00Z",
                "PENDING"
        );

        inTenant(contextA, () -> {

            assertTrue(
                    geographicRepository.findDiscoveryPopulation(
                            organizationA,
                            UUID.randomUUID(),
                            start,
                            end,
                            100
                    ).isEmpty()
            );

            assertTrue(
                    geographicRepository.findDiscoveryPopulation(
                            organizationA,
                            shipmentB,
                            start,
                            end,
                            100
                    ).isEmpty()
            );

            assertTrue(
                    geographicRepository.findDiscoveryPopulation(
                            organizationB,
                            shipmentB,
                            start,
                            end,
                            100
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void discoveryPopulationRejectsCancelledReference() {

        adminJdbc.update("""
                UPDATE public.shipments
                SET status = 'CANCELLED'
                WHERE id = ?
                """,
                shipmentA
        );

        Instant start =
                Instant.parse("2027-01-05T08:00:00Z");

        Instant end =
                Instant.parse("2027-01-05T17:00:00Z");

        inTenant(contextA, () -> {

            assertTrue(
                    geographicRepository.findDiscoveryPopulation(
                            organizationA,
                            shipmentA,
                            start,
                            end,
                            100
                    ).isEmpty()
            );

            return null;
        });
    }

    private UUID createGeographicCandidate(
            String windowStart,
            String windowEnd,
            String shipmentStatus
    ) {

        UUID shipmentId = UUID.randomUUID();

        assertEquals(
                1,
                insertShipment(
                        adminJdbc,
                        shipmentId,
                        organizationA,
                        originA,
                        destinationA
                )
        );

        setGeographicDeliveryWindow(
                shipmentId,
                windowStart,
                windowEnd,
                shipmentStatus
        );

        return shipmentId;
    }

    private void setGeographicDeliveryWindow(
            UUID shipmentId,
            String windowStart,
            String windowEnd,
            String shipmentStatus
    ) {

        assertEquals(
                1,
                adminJdbc.update("""
                        UPDATE public.shipments
                        SET available_for_pickup_at =
                                CAST(? AS timestamptz) - INTERVAL '1 day',
                            delivery_window_start =
                                CAST(? AS timestamptz),
                            delivery_window_end =
                                CAST(? AS timestamptz),
                            status = ?
                        WHERE id = ?
                        """,
                        windowStart,
                        windowStart,
                        windowEnd,
                        shipmentStatus,
                        shipmentId
                )
        );
    }

    private UUID createLocation(UUID organizationId) {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                adminJdbc.update("""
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
                            'WAREHOUSE', 'US',
                            39.75, -104.95, 'SYNTHETIC'
                        )
                        """,
                        id,
                        organizationId,
                        "Shipment Test Location " + id
                )
        );

        return id;
    }

    private UUID createCargo(UUID organizationId) {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                adminJdbc.update("""
                        INSERT INTO public.cargo (
                            id,
                            organization_id,
                            name
                        )
                        VALUES (?, ?, ?)
                        """,
                        id,
                        organizationId,
                        "Shipment Test Cargo " + id
                )
        );

        return id;
    }

    private int insertShipment(
            JdbcTemplate template,
            UUID id,
            UUID organizationId,
            UUID originId,
            UUID destinationId
    ) {

        return template.update("""
                INSERT INTO public.shipments (
                    id,
                    organization_id,
                    reference,
                    origin_location_id,
                    destination_location_id,
                    available_for_pickup_at,
                    delivery_window_start,
                    delivery_window_end
                )
                VALUES (
                    ?, ?, ?, ?, ?,
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP + INTERVAL '1 day',
                    CURRENT_TIMESTAMP + INTERVAL '2 days'
                )
                """,
                id,
                organizationId,
                "SHIP-" + id,
                originId,
                destinationId
        );
    }

    private int insertLine(
            JdbcTemplate template,
            UUID id,
            UUID organizationId,
            UUID shipmentId,
            UUID cargoId,
            int quantity
    ) {

        return template.update("""
                INSERT INTO public.shipment_cargo (
                    id,
                    organization_id,
                    shipment_id,
                    cargo_id,
                    quantity
                )
                VALUES (?, ?, ?, ?, ?)
                """,
                id,
                organizationId,
                shipmentId,
                cargoId,
                quantity
        );
    }

    private int count(
            JdbcTemplate template,
            String table,
            UUID id
    ) {

        if (!Set.of(
                "shipments",
                "shipment_cargo",
                "cargo"
        ).contains(table)) {

            throw new IllegalArgumentException(
                    "Unsupported test table: " + table
            );
        }

        return template.queryForObject(
                "SELECT COUNT(*) FROM public."
                        + table + " WHERE id = ?",
                Integer.class,
                id
        );
    }

    // ========================================================
    // Tenant transaction helpers
    // ========================================================

    private TenantContext createContext(UUID organizationId) {

        return new TenantContext(
                UUID.randomUUID(),
                organizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );
    }

    private <T> T inTenant(
            TenantContext context,
            Supplier<T> operation
    ) {

        TenantContextHolder.establish(context);

        try {
            return inTransaction(operation);
        } finally {
            TenantContextHolder.clear();
        }
    }

    private <T> T inTransaction(Supplier<T> operation) {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        return transaction.execute(status -> operation.get());
    }

    private void assertSqlState(
            String expectedState,
            Runnable operation
    ) {

        DataAccessException exception = assertThrows(
                DataAccessException.class,
                operation::run
        );

        Throwable cause = exception;

        while (cause != null) {

            if (cause instanceof SQLException sqlException) {

                assertEquals(
                        expectedState,
                        sqlException.getSQLState(),
                        sqlException.getMessage()
                );

                return;
            }

            cause = cause.getCause();
        }

        fail("Expected underlying SQLException", exception);
    }
}