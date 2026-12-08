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
class RuntimeSecurityLoadingRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbcTemplate;

    private LoadingFixture fixtureA;
    private LoadingFixture fixtureB;

    private enum LoadingTable {

        PLAN(
                "loading_plans",
                "updated_at = updated_at + INTERVAL '1 second'"
        ),
        CARGO(
                "loading_plan_cargo",
                "quantity = quantity + 1"
        ),
        ARRANGEMENT(
                "loading_plan_arrangements",
                "format_version = format_version + 1"
        );

        private final String tableName;
        private final String updateExpression;

        LoadingTable(
                String tableName,
                String updateExpression
        ) {

            this.tableName = tableName;
            this.updateExpression = updateExpression;
        }
    }

    private record LoadingFixture(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId,
            UUID cargoSpaceId,
            UUID cargoId,
            UUID loadingPlanId,
            UUID loadingCargoId,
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
                () -> insertLoadingFixture(fixtureA)
        );

        inTenant(
                fixtureB.context(),
                () -> insertLoadingFixture(fixtureB)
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

    private LoadingFixture createFixture() {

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

        return new LoadingFixture(
                organizationId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                context
        );
    }

    private void deleteFixture(LoadingFixture fixture) {

        if (fixture != null) {

            OrganizationTestFixture.deleteOperationalFixtures(
                    adminJdbcTemplate,
                    fixture.organizationId()
            );
        }
    }

    // ========================================================
    // Tenant visibility
    // ========================================================

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void unfilteredSelectReturnsOnlyCurrentTenant(
            LoadingTable table
    ) {

        assertEquals(
                List.of(fixtureA.organizationId()),
                inTenant(
                        fixtureA.context(),
                        () -> visibleOrganizations(table)
                )
        );

        assertEquals(
                List.of(fixtureB.organizationId()),
                inTenant(
                        fixtureB.context(),
                        () -> visibleOrganizations(table)
                )
        );
    }

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void missingContextReturnsNoRows(LoadingTable table) {

        assertTrue(
                inTransaction(
                        () -> visibleOrganizations(table)
                ).isEmpty()
        );
    }

    // ========================================================
    // Unauthorized mutations
    // ========================================================

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void crossTenantUpdateAffectsNoRows(LoadingTable table) {

        long revisionA = movementRevision(fixtureA);
        long revisionB = movementRevision(fixtureB);

        int updated = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.%s
                        SET %s
                        WHERE organization_id = ?
                        """.formatted(
                                table.tableName,
                                table.updateExpression
                        ),
                        fixtureB.organizationId()
                )
        );

        assertEquals(0, updated);

        assertEquals(1, adminCount(table, fixtureB));

        assertEquals(revisionA, movementRevision(fixtureA));
        assertEquals(revisionB, movementRevision(fixtureB));
    }

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void crossTenantDeleteAffectsNoRows(LoadingTable table) {

        long revisionA = movementRevision(fixtureA);
        long revisionB = movementRevision(fixtureB);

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

        assertEquals(1, adminCount(table, fixtureB));

        assertEquals(revisionA, movementRevision(fixtureA));
        assertEquals(revisionB, movementRevision(fixtureB));
    }

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void missingContextPreventsMutations(LoadingTable table) {

        long revisionA = movementRevision(fixtureA);
        long revisionB = movementRevision(fixtureB);

        int updated = inTransaction(
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.%s
                        SET %s
                        """.formatted(
                                table.tableName,
                                table.updateExpression
                        )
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

        assertEquals(1, adminCount(table, fixtureA));
        assertEquals(1, adminCount(table, fixtureB));

        assertEquals(revisionA, movementRevision(fixtureA));
        assertEquals(revisionB, movementRevision(fixtureB));
    }

    // ========================================================
    // INSERT isolation
    // ========================================================

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void crossTenantInsertIsRejected(LoadingTable table) {

        String expectedState =
                table == LoadingTable.ARRANGEMENT
                        ? "23503"
                        : "42501";

        assertSqlState(
                expectedState,
                () -> inTenant(
                        fixtureA.context(),
                        () -> insertAdditionalRecord(
                                table,
                                fixtureB
                        )
                )
        );

        assertEquals(1, adminCount(table, fixtureB));
    }

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void missingContextRejectsInsert(LoadingTable table) {

        String expectedState =
                table == LoadingTable.ARRANGEMENT
                        ? "23503"
                        : "42501";

        assertSqlState(
                expectedState,
                () -> inTransaction(
                        () -> insertAdditionalRecord(
                                table,
                                fixtureA
                        )
                )
        );

        assertEquals(1, adminCount(table, fixtureA));
    }

    // ========================================================
    // Cross-organization relationships
    // ========================================================

    @Test
    void loadingPlanCannotReferenceAnotherTenantMovement() {

        assertSqlState("23503", () ->
                inTenant(
                        fixtureA.context(),
                        () -> insertLoadingPlan(
                                UUID.randomUUID(),
                                fixtureB.movementId(),
                                fixtureA.equipmentId(),
                                fixtureA.cargoSpaceId(),
                                fixtureA.organizationId()
                        )
                )
        );
    }

    @Test
    void loadingPlanCannotReferenceAnotherTenantEquipment() {

        assertSqlState("23503", () ->
                inTenant(
                        fixtureA.context(),
                        () -> insertLoadingPlan(
                                UUID.randomUUID(),
                                fixtureA.movementId(),
                                fixtureB.equipmentId(),
                                fixtureB.cargoSpaceId(),
                                fixtureA.organizationId()
                        )
                )
        );
    }

    @Test
    void loadingPlanCargoCannotReferenceAnotherTenantCargo() {

        assertSqlState("23503", () ->
                inTenant(
                        fixtureA.context(),
                        () -> insertLoadingCargo(
                                UUID.randomUUID(),
                                fixtureA.loadingPlanId(),
                                fixtureB.cargoId(),
                                fixtureA.organizationId()
                        )
                )
        );
    }

    @Test
    void loadingPlanCargoCannotReferenceAnotherTenantPlan() {

        assertSqlState("23503", () ->
                inTenant(
                        fixtureA.context(),
                        () -> insertLoadingCargo(
                                UUID.randomUUID(),
                                fixtureB.loadingPlanId(),
                                fixtureA.cargoId(),
                                fixtureA.organizationId()
                        )
                )
        );
    }

    @Test
    void arrangementInheritsLoadingPlanOwnership() {

        UUID organizationId = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.queryForObject("""
                        SELECT organization_id
                        FROM loading_plan_arrangements
                        WHERE loading_plan_id = ?
                        """,
                        UUID.class,
                        fixtureA.loadingPlanId()
                )
        );

        assertEquals(
                fixtureA.organizationId(),
                organizationId
        );
    }

    // ========================================================
    // Legitimate operational mutations
    // ========================================================

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void sameTenantUpdateIncrementsOnlyOwnMovementRevision(
            LoadingTable table
    ) {

        long revisionA = movementRevision(fixtureA);
        long revisionB = movementRevision(fixtureB);

        int updated = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.%s
                        SET %s
                        """.formatted(
                                table.tableName,
                                table.updateExpression
                        )
                )
        );

        assertEquals(1, updated);

        assertTrue(
                movementRevision(fixtureA) > revisionA
        );

        assertEquals(
                revisionB,
                movementRevision(fixtureB)
        );
    }

    @ParameterizedTest
    @EnumSource(LoadingTable.class)
    void sameTenantDeletePreservesOtherTenant(
            LoadingTable table
    ) {

        long revisionA = movementRevision(fixtureA);
        long revisionB = movementRevision(fixtureB);

        int deleted = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.update(
                        "DELETE FROM public.%s"
                                .formatted(table.tableName)
                )
        );

        assertEquals(1, deleted);

        assertEquals(0, adminCount(table, fixtureA));
        assertEquals(1, adminCount(table, fixtureB));

        assertTrue(
                movementRevision(fixtureA) > revisionA
        );

        assertEquals(
                revisionB,
                movementRevision(fixtureB)
        );
    }

    // ========================================================
    // Cascading deletion
    // ========================================================

    @Test
    void loadingPlanDeletionCascadesOnlyWithinTenant() {

        long revisionA = movementRevision(fixtureA);
        long revisionB = movementRevision(fixtureB);

        int deleted = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.update("""
                        DELETE FROM loading_plans
                        WHERE id = ?
                        """,
                        fixtureA.loadingPlanId()
                )
        );

        assertEquals(1, deleted);

        for (LoadingTable table : LoadingTable.values()) {

            assertEquals(
                    0,
                    adminCount(table, fixtureA)
            );

            assertEquals(
                    1,
                    adminCount(table, fixtureB)
            );
        }

        assertTrue(
                movementRevision(fixtureA) > revisionA
        );

        assertEquals(
                revisionB,
                movementRevision(fixtureB)
        );
    }

    // ========================================================
    // Cross-domain operational revision tracking
    // ========================================================

    @Test
    void cargoCatalogUpdatePropagatesMovementRevision() {

        long revisionA = movementRevision(fixtureA);
        long revisionB = movementRevision(fixtureB);

        int updated = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.update("""
                        UPDATE cargo
                        SET name = 'Updated Cargo'
                        WHERE id = ?
                        """,
                        fixtureA.cargoId()
                )
        );

        assertEquals(1, updated);

        assertTrue(
                movementRevision(fixtureA) > revisionA
        );

        assertEquals(
                revisionB,
                movementRevision(fixtureB)
        );
    }

    @Test
    void equipmentCatalogUpdatePropagatesMovementRevision() {

        long revisionA = movementRevision(fixtureA);
        long revisionB = movementRevision(fixtureB);

        int updated = inTenant(
                fixtureA.context(),
                () -> jdbcTemplate.update("""
                        UPDATE equipment
                        SET name = 'Updated Equipment'
                        WHERE id = ?
                        """,
                        fixtureA.equipmentId()
                )
        );

        assertEquals(1, updated);

        assertTrue(
                movementRevision(fixtureA) > revisionA
        );

        assertEquals(
                revisionB,
                movementRevision(fixtureB)
        );
    }

    // ========================================================
    // Fixture insertion
    // ========================================================

    private int insertLoadingFixture(
            LoadingFixture fixture
    ) {

        int inserted = 0;

        inserted += jdbcTemplate.update("""
                INSERT INTO movements (
                    id,
                    reference,
                    origin,
                    destination,
                    planned_departure,
                    planned_arrival,
                    created_at,
                    updated_at,
                    organization_id
                )
                VALUES (
                    ?, ?,
                    'Test Origin',
                    'Test Destination',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP + INTERVAL '1 day',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP,
                    ?
                )
                """,
                fixture.movementId(),
                "TEST-" + fixture.movementId(),
                fixture.organizationId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO equipment (
                    id,
                    name,
                    category,
                    organization_id
                )
                VALUES (?, 'Test Trailer', 'TRAILER', ?)
                """,
                fixture.equipmentId(),
                fixture.organizationId()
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
                    ?, ?,
                    'Test Cargo Space',
                    'OPEN_DECK',
                    12000,
                    2500
                )
                """,
                fixture.cargoSpaceId(),
                fixture.equipmentId()
        );

        inserted += jdbcTemplate.update("""
                INSERT INTO cargo (
                    id,
                    name,
                    weight_grams,
                    length_mm,
                    width_mm,
                    height_mm,
                    organization_id
                )
                VALUES (
                    ?,
                    'Test Cargo',
                    100000,
                    1000,
                    1000,
                    1000,
                    ?
                )
                """,
                fixture.cargoId(),
                fixture.organizationId()
        );

        inserted += insertLoadingPlan(
                fixture.loadingPlanId(),
                fixture.movementId(),
                fixture.equipmentId(),
                fixture.cargoSpaceId(),
                fixture.organizationId()
        );

        inserted += insertLoadingCargo(
                fixture.loadingCargoId(),
                fixture.loadingPlanId(),
                fixture.cargoId(),
                fixture.organizationId()
        );

        inserted += insertArrangement(
                fixture.loadingPlanId()
        );

        assertEquals(7, inserted);

        return inserted;
    }

    private int insertLoadingPlan(
            UUID loadingPlanId,
            UUID movementId,
            UUID equipmentId,
            UUID cargoSpaceId,
            UUID organizationId
    ) {

        return jdbcTemplate.update("""
                INSERT INTO loading_plans (
                    id,
                    movement_id,
                    equipment_id,
                    cargo_space_id,
                    created_at,
                    updated_at,
                    organization_id
                )
                VALUES (
                    ?, ?, ?, ?,
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP,
                    ?
                )
                """,
                loadingPlanId,
                movementId,
                equipmentId,
                cargoSpaceId,
                organizationId
        );
    }

    private int insertLoadingCargo(
            UUID loadingCargoId,
            UUID loadingPlanId,
            UUID cargoId,
            UUID organizationId
    ) {

        return jdbcTemplate.update("""
                INSERT INTO loading_plan_cargo (
                    id,
                    loading_plan_id,
                    cargo_id,
                    quantity,
                    organization_id
                )
                VALUES (?, ?, ?, 1, ?)
                """,
                loadingCargoId,
                loadingPlanId,
                cargoId,
                organizationId
        );
    }

    private int insertArrangement(UUID loadingPlanId) {

        return jdbcTemplate.update("""
                INSERT INTO loading_plan_arrangements (
                    loading_plan_id,
                    request_snapshot,
                    preview_snapshot,
                    status,
                    generated_at
                )
                VALUES (
                    ?,
                    '{}'::jsonb,
                    '{}'::jsonb,
                    'VALID',
                    CURRENT_TIMESTAMP
                )
                """,
                loadingPlanId
        );
    }

    private int insertAdditionalRecord(
            LoadingTable table,
            LoadingFixture fixture
    ) {

        return switch (table) {

            case PLAN -> insertLoadingPlan(
                    UUID.randomUUID(),
                    fixture.movementId(),
                    fixture.equipmentId(),
                    fixture.cargoSpaceId(),
                    fixture.organizationId()
            );

            case CARGO -> insertLoadingCargo(
                    UUID.randomUUID(),
                    fixture.loadingPlanId(),
                    fixture.cargoId(),
                    fixture.organizationId()
            );

            case ARRANGEMENT -> insertArrangement(
                    fixture.loadingPlanId()
            );
        };
    }

    // ========================================================
    // Database inspection
    // ========================================================

    private List<UUID> visibleOrganizations(
            LoadingTable table
    ) {

        return jdbcTemplate.queryForList(
                """
                SELECT organization_id
                FROM public.%s
                ORDER BY organization_id
                """.formatted(table.tableName),
                UUID.class
        );
    }

    private int adminCount(
            LoadingTable table,
            LoadingFixture fixture
    ) {

        return adminJdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.%s
                WHERE organization_id = ?
                """.formatted(table.tableName),
                Integer.class,
                fixture.organizationId()
        );
    }

    private long movementRevision(
            LoadingFixture fixture
    ) {

        return adminJdbcTemplate.queryForObject("""
                SELECT operational_revision
                FROM movements
                WHERE id = ?
                """,
                Long.class,
                fixture.movementId()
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

    private <T> T inTransaction(
            Supplier<T> operation
    ) {

        TransactionTemplate template =
                new TransactionTemplate(
                        transactionManager
                );

        return template.execute(
                status -> operation.get()
        );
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