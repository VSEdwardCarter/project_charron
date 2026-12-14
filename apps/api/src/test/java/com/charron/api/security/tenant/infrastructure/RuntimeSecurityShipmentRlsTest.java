package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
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
    // Fixture helpers
    // ========================================================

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