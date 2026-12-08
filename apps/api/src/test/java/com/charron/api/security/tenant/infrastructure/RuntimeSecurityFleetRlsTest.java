package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.List;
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
class RuntimeSecurityFleetRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbcTemplate;

    private FleetFixture fixtureA;
    private FleetFixture fixtureB;

    private enum FleetTable {

        EQUIPMENT("equipment"),
        CAPABILITIES("equipment_capabilities"),
        CARGO_SPACES("equipment_cargo_spaces"),
        CONFIGURATIONS("equipment_configurations"),
        CONFIGURATION_CAPABILITIES(
                "equipment_configuration_capabilities"
        ),
        MODIFICATIONS("equipment_modifications"),
        SPECIFICATIONS("equipment_specifications"),
        VIN_DECODES("equipment_vin_decodes");

        private final String tableName;

        FleetTable(String tableName) {

            this.tableName = tableName;
        }
    }

    private record FleetFixture(
            UUID organizationId,
            UUID equipmentId,
            UUID configurationId,
            UUID modificationId,
            UUID cargoSpaceId,
            UUID vinDecodeId,
            TenantContext context
    ) {
    }

    // ========================================================
    // Fixture lifecycle
    // ========================================================

    @BeforeEach
    void setUp() {

        assertTrue(TenantContextHolder.current().isEmpty());

        assertEquals(
                "charron_test_runtime",
                jdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        DriverManagerDataSource adminDataSource =
                new DriverManagerDataSource();

        adminDataSource.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/charron_test"
        );

        adminDataSource.setUsername("charron_test");
        adminDataSource.setPassword("charron_test_only");

        adminJdbcTemplate = new JdbcTemplate(adminDataSource);

        assertEquals(
                "charron_test",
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

        fixtureA = createFixture();
        fixtureB = createFixture();

        inTenant(
                fixtureA.context(),
                () -> insertFleet(fixtureA)
        );

        inTenant(
                fixtureB.context(),
                () -> insertFleet(fixtureB)
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbcTemplate == null) {
            return;
        }

        deleteFixture(fixtureA);
        deleteFixture(fixtureB);
    }

    private FleetFixture createFixture() {

        UUID organizationId =
                OrganizationTestFixture.create(
                        adminJdbcTemplate
                );

        TenantContext context = new TenantContext(
                UUID.randomUUID(),
                organizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );

        return new FleetFixture(
                organizationId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                context
        );
    }

    private void deleteFixture(FleetFixture fixture) {

        if (fixture != null) {

            OrganizationTestFixture.deleteOperationalFixtures(
                    adminJdbcTemplate,
                    fixture.organizationId()
            );
        }
    }

    // ========================================================
    // Parameterized fleet visibility tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(FleetTable.class)
    void unfilteredSelectReturnsOnlyCurrentTenant(
            FleetTable table
    ) {

        assertEquals(
                List.of(fixtureA.organizationId()),
                inTenant(
                        fixtureA.context(),
                        () -> visibleOrganizations(
                                table.tableName
                        )
                )
        );

        assertEquals(
                List.of(fixtureB.organizationId()),
                inTenant(
                        fixtureB.context(),
                        () -> visibleOrganizations(
                                table.tableName
                        )
                )
        );
    }

    @ParameterizedTest
    @EnumSource(FleetTable.class)
    void missingContextReturnsNoRows(FleetTable table) {

        assertTrue(
                inTransaction(
                        () -> visibleOrganizations(
                                table.tableName
                        )
                ).isEmpty()
        );
    }

    @ParameterizedTest
    @EnumSource(FleetTable.class)
    void crossTenantUpdateAffectsNoRows(FleetTable table) {

        int updated = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.%s
                        SET organization_id = organization_id
                        WHERE organization_id = ?
                        """.formatted(table.tableName),
                        fixtureB.organizationId()
                )
        );

        assertEquals(0, updated);

        assertEquals(
                1,
                adminCount(
                        table.tableName,
                        fixtureB.organizationId()
                )
        );
    }

    @ParameterizedTest
    @EnumSource(FleetTable.class)
    void crossTenantDeleteAffectsNoRows(FleetTable table) {

        int deleted = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.update(
                        """
                        DELETE FROM public.%s
                        WHERE organization_id = ?
                        """.formatted(table.tableName),
                        fixtureB.organizationId()
                )
        );

        assertEquals(0, deleted);

        assertEquals(
                1,
                adminCount(
                        table.tableName,
                        fixtureB.organizationId()
                )
        );
    }

    @ParameterizedTest
    @EnumSource(FleetTable.class)
    void missingContextPreventsMutations(FleetTable table) {

        int updated = inTransaction(
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.%s
                        SET organization_id = organization_id
                        """.formatted(table.tableName)
                )
        );

        int deleted = inTransaction(
                () -> jdbcTemplate.update(
                        """
                        DELETE FROM public.%s
                        """.formatted(table.tableName)
                )
        );

        assertEquals(0, updated);
        assertEquals(0, deleted);
    }

    @ParameterizedTest
    @EnumSource(FleetTable.class)
    void crossTenantInsertIsRejected(FleetTable table) {

        String expectedState =
                table == FleetTable.EQUIPMENT
                        ? "42501"
                        : "23503";

        assertSqlState(
                expectedState,
                () -> inTenant(
                        fixtureA.context(),
                        () -> insertCrossTenantRecord(
                                table,
                                fixtureB
                        )
                )
        );

        assertEquals(
                1,
                adminCount(
                        table.tableName,
                        fixtureB.organizationId()
                )
        );
    }

    // ========================================================
    // Historical modification event security
    // ========================================================

    @Test
    void modificationEventInheritsTenantOwnership() {

        inRollbackTransaction(
                fixtureA.context(),
                () -> {

                    UUID eventId = UUID.randomUUID();

                    assertEquals(
                            1,
                            insertRecordedEvent(
                                    eventId,
                                    fixtureA.modificationId()
                            )
                    );

                    assertEquals(
                            fixtureA.organizationId(),
                            jdbcTemplate.queryForObject("""
                                    SELECT organization_id
                                    FROM equipment_modification_events
                                    WHERE id = ?
                                    """,
                                    UUID.class,
                                    eventId
                            )
                    );
                }
        );
    }

    @Test
    void modificationEventsAreHiddenFromOtherTenants() {

        inRollbackTransaction(
                fixtureA.context(),
                () -> {

                    UUID eventId = UUID.randomUUID();

                    insertRecordedEvent(
                            eventId,
                            fixtureA.modificationId()
                    );

                    assertEquals(
                            1,
                            countEvent(eventId)
                    );

                    // Deliberately change database context
                    // to exercise the RLS policy directly.

                    setDatabaseOrganization(
                            fixtureB.organizationId()
                    );

                    assertEquals(
                            0,
                            countEvent(eventId)
                    );

                    clearDatabaseOrganization();

                    assertEquals(
                            0,
                            countEvent(eventId)
                    );

                    setDatabaseOrganization(
                            fixtureA.organizationId()
                    );

                    assertEquals(
                            1,
                            countEvent(eventId)
                    );
                }
        );
    }

    @Test
    void crossTenantModificationEventInsertIsRejected() {

        assertSqlState("23503", () ->
                inTenant(
                        fixtureA.context(),
                        () -> jdbcTemplate.update("""
                                INSERT INTO equipment_modification_events (
                                    id,
                                    modification_id,
                                    type,
                                    effective_at,
                                    recorded_at
                                )
                                VALUES (
                                    ?, ?, 'RECORDED',
                                    CURRENT_TIMESTAMP,
                                    CURRENT_TIMESTAMP
                                )
                                """,
                                UUID.randomUUID(),
                                fixtureB.modificationId()
                        )
                )
        );
    }

    @Test
    void runtimeCannotUpdateModificationEvents() {

        assertSqlState("42501", () ->
                inRollbackTransaction(
                        fixtureA.context(),
                        () -> {

                            UUID eventId = UUID.randomUUID();

                            insertRecordedEvent(
                                    eventId,
                                    fixtureA.modificationId()
                            );

                            jdbcTemplate.update("""
                                    UPDATE equipment_modification_events
                                    SET type = 'REMOVED'
                                    WHERE id = ?
                                    """,
                                    eventId
                            );
                        }
                )
        );
    }

    @Test
    void runtimeCannotDeleteModificationEvents() {

        assertSqlState("42501", () ->
                inRollbackTransaction(
                        fixtureA.context(),
                        () -> {

                            UUID eventId = UUID.randomUUID();

                            insertRecordedEvent(
                                    eventId,
                                    fixtureA.modificationId()
                            );

                            jdbcTemplate.update("""
                                    DELETE FROM equipment_modification_events
                                    WHERE id = ?
                                    """,
                                    eventId
                            );
                        }
                )
        );
    }

    @Test
    void modificationRemovalPreservesRecordedHistory() {

        inRollbackTransaction(
                fixtureA.context(),
                () -> {

                    UUID recordedId = UUID.randomUUID();
                    UUID removedId = UUID.randomUUID();

                    insertRecordedEvent(
                            recordedId,
                            fixtureA.modificationId()
                    );

                    assertEquals(
                            1,
                            jdbcTemplate.update("""
                                    INSERT INTO equipment_modification_events (
                                        id,
                                        modification_id,
                                        type,
                                        effective_at,
                                        recorded_at
                                    )
                                    SELECT
                                        ?,
                                        id,
                                        'REMOVED',
                                        effective_at + INTERVAL '1 second',
                                        recorded_at + INTERVAL '1 second'
                                    FROM equipment_modifications
                                    WHERE id = ?
                                    """,
                                    removedId,
                                    fixtureA.modificationId()
                            )
                    );

                    // Execute deferred validation before rollback.

                    jdbcTemplate.execute(
                            "SET CONSTRAINTS ALL IMMEDIATE"
                    );

                    assertEquals(
                            1,
                            countEvent(recordedId)
                    );

                    assertEquals(
                            1,
                            countEvent(removedId)
                    );
                }
        );
    }

    // ========================================================
    // Fleet fixture insertion
    // ========================================================

    private int insertFleet(FleetFixture fixture) {

        int inserted = 0;

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment (
                    id,
                    name,
                    category,
                    organization_id
                )
                VALUES (?, ?, 'TRAILER', ?)
                """,
                fixture.equipmentId(),
                "Test Fleet Equipment",
                fixture.organizationId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment_specifications (
                    equipment_id,
                    length_mm,
                    width_mm,
                    height_mm,
                    weight_specifications_present
                )
                VALUES (?, 12000, 2500, 2700, FALSE)
                """,
                fixture.equipmentId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment_capabilities (
                    equipment_id,
                    capability
                )
                VALUES (?, 'TEST_CAPABILITY')
                """,
                fixture.equipmentId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment_configurations (
                    id,
                    equipment_id,
                    name,
                    active
                )
                VALUES (?, ?, 'Test Configuration', TRUE)
                """,
                fixture.configurationId(),
                fixture.equipmentId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment_configuration_capabilities (
                    configuration_id,
                    capability
                )
                VALUES (?, 'TEST_CAPABILITY')
                """,
                fixture.configurationId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment_cargo_spaces (
                    id,
                    equipment_id,
                    name,
                    space_type,
                    usable_length_mm,
                    usable_width_mm
                )
                VALUES (
                    ?, ?, 'Test Cargo Space',
                    'OPEN_DECK', 12000, 2500
                )
                """,
                fixture.cargoSpaceId(),
                fixture.equipmentId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment_modifications (
                    id,
                    equipment_id,
                    configuration_id,
                    type,
                    description,
                    effective_at,
                    recorded_at
                )
                VALUES (
                    ?, ?, ?, 'OTHER',
                    'Test Modification',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                fixture.modificationId(),
                fixture.equipmentId(),
                fixture.configurationId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment_vin_decodes (
                    id,
                    equipment_id,
                    vin,
                    decoder_source,
                    decoded_vehicle,
                    raw_response
                )
                VALUES (
                    ?, ?, '1M8GDM9AXKP042788',
                    'TEST',
                    '{}'::jsonb,
                    '[]'::jsonb
                )
                """,
                fixture.vinDecodeId(),
                fixture.equipmentId()
        );

        assertEquals(8, inserted);

        return inserted;
    }

    private int insertCrossTenantRecord(
            FleetTable table,
            FleetFixture target
    ) {

        return switch (table) {

            case EQUIPMENT -> jdbcTemplate.update("""
                    INSERT INTO equipment (
                        id, name, category, organization_id
                    )
                    VALUES (?, 'Unauthorized Equipment',
                            'TRAILER', ?)
                    """,
                    UUID.randomUUID(),
                    target.organizationId()
            );

            case CAPABILITIES -> jdbcTemplate.update("""
                    INSERT INTO equipment_capabilities (
                        equipment_id, capability
                    )
                    VALUES (?, 'UNAUTHORIZED')
                    """,
                    target.equipmentId()
            );

            case SPECIFICATIONS -> jdbcTemplate.update("""
                    INSERT INTO equipment_specifications (
                        equipment_id,
                        length_mm,
                        width_mm,
                        height_mm,
                        weight_specifications_present
                    )
                    VALUES (?, 1000, 1000, 1000, FALSE)
                    """,
                    target.equipmentId()
            );

            case CONFIGURATIONS -> jdbcTemplate.update("""
                    INSERT INTO equipment_configurations (
                        id, equipment_id, name, active
                    )
                    VALUES (?, ?, 'Unauthorized', TRUE)
                    """,
                    UUID.randomUUID(),
                    target.equipmentId()
            );

            case CONFIGURATION_CAPABILITIES ->
                    jdbcTemplate.update("""
                            INSERT INTO
                                equipment_configuration_capabilities (
                                    configuration_id,
                                    capability
                                )
                            VALUES (?, 'UNAUTHORIZED')
                            """,
                            target.configurationId()
                    );

            case CARGO_SPACES -> jdbcTemplate.update("""
                    INSERT INTO equipment_cargo_spaces (
                        id,
                        equipment_id,
                        name,
                        space_type,
                        usable_length_mm,
                        usable_width_mm
                    )
                    VALUES (
                        ?, ?, 'Unauthorized',
                        'OPEN_DECK', 1000, 1000
                    )
                    """,
                    UUID.randomUUID(),
                    target.equipmentId()
            );

            case MODIFICATIONS -> jdbcTemplate.update("""
                    INSERT INTO equipment_modifications (
                        id,
                        equipment_id,
                        type,
                        description,
                        effective_at,
                        recorded_at
                    )
                    VALUES (
                        ?, ?, 'OTHER', 'Unauthorized',
                        CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP
                    )
                    """,
                    UUID.randomUUID(),
                    target.equipmentId()
            );

            case VIN_DECODES -> jdbcTemplate.update("""
                    INSERT INTO equipment_vin_decodes (
                        id,
                        equipment_id,
                        vin,
                        decoder_source,
                        decoded_vehicle,
                        raw_response
                    )
                    VALUES (
                        ?, ?, '1M8GDM9AXKP042788',
                        'TEST',
                        '{}'::jsonb,
                        '[]'::jsonb
                    )
                    """,
                    UUID.randomUUID(),
                    target.equipmentId()
            );
        };
    }

    // ========================================================
    // Modification event helpers
    // ========================================================

    private int insertRecordedEvent(
            UUID eventId,
            UUID modificationId
    ) {

        return jdbcTemplate.update("""
                INSERT INTO equipment_modification_events (
                    id,
                    modification_id,
                    type,
                    effective_at,
                    recorded_at
                )
                SELECT
                    ?,
                    id,
                    'RECORDED',
                    effective_at,
                    recorded_at
                FROM equipment_modifications
                WHERE id = ?
                """,
                eventId,
                modificationId
        );
    }

    private int countEvent(UUID eventId) {

        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM equipment_modification_events
                WHERE id = ?
                """,
                Integer.class,
                eventId
        );
    }

    private void setDatabaseOrganization(UUID organizationId) {

        jdbcTemplate.queryForObject("""
                SELECT set_config(
                    'charron.organization_id',
                    ?,
                    true
                )
                """,
                String.class,
                organizationId.toString()
        );
    }

    private void clearDatabaseOrganization() {

        jdbcTemplate.queryForObject("""
                SELECT set_config(
                    'charron.organization_id',
                    '',
                    true
                )
                """,
                String.class
        );
    }

    // ========================================================
    // Database inspection
    // ========================================================

    private List<UUID> visibleOrganizations(String tableName) {

        return jdbcTemplate.queryForList(
                """
                SELECT organization_id
                FROM public.%s
                ORDER BY organization_id
                """.formatted(tableName),
                UUID.class
        );
    }

    private int adminCount(
            String tableName,
            UUID organizationId
    ) {

        return adminJdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.%s
                WHERE organization_id = ?
                """.formatted(tableName),
                Integer.class,
                organizationId
        );
    }

    // ========================================================
    // Transaction helpers
    // ========================================================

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

        TransactionTemplate template =
                new TransactionTemplate(transactionManager);

        return template.execute(
                status -> operation.get()
        );
    }

    private void inRollbackTransaction(
            TenantContext context,
            Runnable operation
    ) {

        TenantContextHolder.establish(context);

        try {

            TransactionTemplate template =
                    new TransactionTemplate(transactionManager);

            template.executeWithoutResult(status -> {

                status.setRollbackOnly();

                operation.run();
            });

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // SQL error validation
    // ========================================================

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