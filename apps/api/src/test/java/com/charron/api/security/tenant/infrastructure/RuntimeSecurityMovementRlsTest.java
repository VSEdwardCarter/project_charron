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
class RuntimeSecurityMovementRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbcTemplate;

    private MovementFixture fixtureA;
    private MovementFixture fixtureB;

    private enum MutableTable {

        MOVEMENT(
                "movements",
                "destination = 'Updated Destination'"
        ),
        ASSIGNMENT(
                "movement_equipment_assignments",
                "role = 'SUPPORT'"
        );

        private final String tableName;
        private final String updateExpression;

        MutableTable(
                String tableName,
                String updateExpression
        ) {
            this.tableName = tableName;
            this.updateExpression = updateExpression;
        }
    }

    private enum HistoricalTable {

        MANIFEST("movement_manifests"),
        LIFECYCLE("manifest_lifecycle_events"),
        VERIFICATION("movement_quality_verifications"),
        AUTHORIZATION("movement_dispatch_authorizations");

        private final String tableName;

        HistoricalTable(String tableName) {
            this.tableName = tableName;
        }
    }

    private record MovementFixture(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId,
            UUID assignmentId,
            UUID manifestId,
            UUID lifecycleEventId,
            UUID verificationId,
            UUID authorizationId,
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
                () -> insertOperationalFixtures(fixtureA)
        );

        inTenant(
                fixtureB.context(),
                () -> insertOperationalFixtures(fixtureB)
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

    private MovementFixture createFixture() {

        UUID organizationId =
                OrganizationTestFixture.create(adminJdbcTemplate);

        TenantContext context = new TenantContext(
                UUID.randomUUID(),
                organizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );

        return new MovementFixture(
                organizationId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                context
        );
    }

    private void deleteFixture(MovementFixture fixture) {

        if (fixture == null) {
            return;
        }

        for (HistoricalTable table : HistoricalTable.values()) {

            assertEquals(
                    0,
                    adminCount(
                            table.tableName,
                            fixture.organizationId()
                    ),
                    "Unexpected committed history in "
                            + table.tableName
            );
        }

        OrganizationTestFixture.deleteOperationalFixtures(
                adminJdbcTemplate,
                fixture.organizationId()
        );
    }

    // ========================================================
    // Mutable table visibility
    // ========================================================

    @ParameterizedTest
    @EnumSource(MutableTable.class)
    void unfilteredSelectReturnsOnlyCurrentTenant(
            MutableTable table
    ) {

        assertEquals(
                List.of(fixtureA.organizationId()),
                inTenant(
                        fixtureA.context(),
                        () -> visibleOrganizations(table.tableName)
                )
        );

        assertEquals(
                List.of(fixtureB.organizationId()),
                inTenant(
                        fixtureB.context(),
                        () -> visibleOrganizations(table.tableName)
                )
        );
    }

    @ParameterizedTest
    @EnumSource(MutableTable.class)
    void missingContextReturnsNoMutableRows(
            MutableTable table
    ) {

        assertTrue(
                inTransaction(
                        () -> visibleOrganizations(table.tableName)
                ).isEmpty()
        );
    }

    // ========================================================
    // Unauthorized mutations
    // ========================================================

    @ParameterizedTest
    @EnumSource(MutableTable.class)
    void crossTenantUpdateAffectsNoRows(
            MutableTable table
    ) {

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
        assertEquals(revisionA, movementRevision(fixtureA));
        assertEquals(revisionB, movementRevision(fixtureB));
    }

    @ParameterizedTest
    @EnumSource(MutableTable.class)
    void crossTenantDeleteAffectsNoRows(
            MutableTable table
    ) {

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
    @EnumSource(MutableTable.class)
    void missingContextPreventsMutableOperations(
            MutableTable table
    ) {

        assertEquals(
                0,
                inTransaction(
                        () -> jdbcTemplate.update(
                                """
                                UPDATE public.%s
                                SET %s
                                """.formatted(
                                        table.tableName,
                                        table.updateExpression
                                )
                        )
                )
        );

        assertEquals(
                0,
                inTransaction(
                        () -> jdbcTemplate.update(
                                "DELETE FROM public.%s"
                                        .formatted(table.tableName)
                        )
                )
        );

        assertEquals(
                1,
                adminCount(
                        table.tableName,
                        fixtureA.organizationId()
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
    // Mutable table insertion security
    // ========================================================

    @ParameterizedTest
    @EnumSource(MutableTable.class)
    void crossTenantInsertIsRejected(
            MutableTable table
    ) {

        assertSqlState("42501", () ->
                inTenant(
                        fixtureA.context(),
                        () -> insertAdditionalRecord(
                                table,
                                fixtureB
                        )
                )
        );
    }

    @ParameterizedTest
    @EnumSource(MutableTable.class)
    void missingContextRejectsInsert(
            MutableTable table
    ) {

        assertSqlState("42501", () ->
                inTransaction(
                        () -> insertAdditionalRecord(
                                table,
                                fixtureA
                        )
                )
        );
    }

    @Test
    void assignmentCannotReferenceAnotherTenantEquipment() {

        assertSqlState("23503", () ->
                inTenant(
                        fixtureA.context(),
                        () -> insertAssignment(
                                UUID.randomUUID(),
                                fixtureA.movementId(),
                                fixtureB.equipmentId(),
                                fixtureA.organizationId()
                        )
                )
        );
    }

    @Test
    void assignmentCannotReferenceAnotherTenantMovement() {

        assertSqlState("23503", () ->
                inTenant(
                        fixtureA.context(),
                        () -> insertAssignment(
                                UUID.randomUUID(),
                                fixtureB.movementId(),
                                fixtureA.equipmentId(),
                                fixtureA.organizationId()
                        )
                )
        );
    }

    // ========================================================
    // Authorized operational mutations
    // ========================================================

    @ParameterizedTest
    @EnumSource(MutableTable.class)
    void sameTenantUpdateIncrementsOnlyOwnRevision(
            MutableTable table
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

    @Test
    void sameTenantDeletePreservesOtherTenant() {

        inTenant(
                fixtureA.context(),
                () -> {

                    assertEquals(
                            1,
                            jdbcTemplate.update("""
                                    DELETE FROM
                                        movement_equipment_assignments
                                    """)
                    );

                    assertEquals(
                            1,
                            jdbcTemplate.update("""
                                    DELETE FROM movements
                                    """)
                    );

                    return null;
                }
        );

        for (MutableTable table : MutableTable.values()) {

            assertEquals(
                    0,
                    adminCount(
                            table.tableName,
                            fixtureA.organizationId()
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
    }

    // ========================================================
    // Historical table visibility
    // ========================================================

    @ParameterizedTest
    @EnumSource(HistoricalTable.class)
    void historicalRowsAreIsolatedByTenant(
            HistoricalTable table
    ) {

        inRollbackTransaction(
                fixtureA.context(),
                () -> {

                    insertHistoricalFixtures(fixtureA);

                    // Test-only database context switching.
                    // Both fixture sets remain uncommitted.

                    setDatabaseOrganization(
                            fixtureB.organizationId()
                    );

                    insertHistoricalFixtures(fixtureB);

                    assertEquals(
                            List.of(fixtureB.organizationId()),
                            visibleOrganizations(table.tableName)
                    );

                    setDatabaseOrganization(
                            fixtureA.organizationId()
                    );

                    assertEquals(
                            List.of(fixtureA.organizationId()),
                            visibleOrganizations(table.tableName)
                    );

                    clearDatabaseOrganization();

                    assertTrue(
                            visibleOrganizations(
                                    table.tableName
                            ).isEmpty()
                    );

                    setDatabaseOrganization(
                            fixtureA.organizationId()
                    );
                }
        );
    }

    // ========================================================
    // Historical insertion security
    // ========================================================

    @ParameterizedTest
    @EnumSource(HistoricalTable.class)
    void crossTenantHistoricalInsertIsRejected(
            HistoricalTable table
    ) {

        assertSqlState("23503", () ->
                inRollbackTransaction(
                        fixtureB.context(),
                        () -> {

                            if (table != HistoricalTable.MANIFEST) {
                                insertManifest(fixtureB);
                            }

                            setDatabaseOrganization(
                                    fixtureA.organizationId()
                            );

                            insertHistoricalRecord(
                                    table,
                                    fixtureB
                            );
                        }
                )
        );
    }

    @ParameterizedTest
    @EnumSource(HistoricalTable.class)
    void missingContextRejectsHistoricalInsert(
            HistoricalTable table
    ) {

        assertSqlState("23503", () ->
                inRollbackTransaction(
                        fixtureA.context(),
                        () -> {

                            if (table != HistoricalTable.MANIFEST) {
                                insertManifest(fixtureA);
                            }

                            clearDatabaseOrganization();

                            insertHistoricalRecord(
                                    table,
                                    fixtureA
                            );
                        }
                )
        );
    }

    // ========================================================
    // Historical immutability
    // ========================================================

    @ParameterizedTest
    @EnumSource(HistoricalTable.class)
    void runtimeCannotUpdateHistoricalRecords(
            HistoricalTable table
    ) {

        assertSqlState("42501", () ->
                inRollbackTransaction(
                        fixtureA.context(),
                        () -> {

                            insertHistoricalFixtures(fixtureA);

                            jdbcTemplate.update(
                                    """
                                    UPDATE public.%s
                                    SET organization_id =
                                        organization_id
                                    """.formatted(table.tableName)
                            );
                        }
                )
        );
    }

    @ParameterizedTest
    @EnumSource(HistoricalTable.class)
    void runtimeCannotDeleteHistoricalRecords(
            HistoricalTable table
    ) {

        assertSqlState("42501", () ->
                inRollbackTransaction(
                        fixtureA.context(),
                        () -> {

                            insertHistoricalFixtures(fixtureA);

                            jdbcTemplate.update(
                                    "DELETE FROM public.%s"
                                            .formatted(table.tableName)
                            );
                        }
                )
        );
    }

    // ========================================================
    // Quality verification and dispatch integrity
    // ========================================================

    @Test
    void qualityVerificationCapturesCurrentMovementRevision() {

        inRollbackTransaction(
                fixtureA.context(),
                () -> {

                    insertManifest(fixtureA);

                    assertEquals(
                            1,
                            jdbcTemplate.update("""
                                    UPDATE movements
                                    SET destination =
                                        'Verification Destination'
                                    WHERE id = ?
                                    """,
                                    fixtureA.movementId()
                            )
                    );

                    Long currentRevision =
                            jdbcTemplate.queryForObject("""
                                    SELECT operational_revision
                                    FROM movements
                                    WHERE id = ?
                                    """,
                                    Long.class,
                                    fixtureA.movementId()
                            );

                    assertEquals(
                            1,
                            insertVerification(fixtureA)
                    );

                    assertEquals(
                            currentRevision,
                            jdbcTemplate.queryForObject("""
                                    SELECT operational_revision
                                    FROM movement_quality_verifications
                                    WHERE id = ?
                                    """,
                                    Long.class,
                                    fixtureA.verificationId()
                            )
                    );
                }
        );
    }

    @Test
    void dispatchAuthorizationRejectsCrossTenantManifest() {

        assertSqlState("23514", () ->
                inRollbackTransaction(
                        fixtureB.context(),
                        () -> {

                            insertManifest(fixtureB);

                            setDatabaseOrganization(
                                    fixtureA.organizationId()
                            );

                            insertAuthorization(
                                    UUID.randomUUID(),
                                    fixtureA.movementId(),
                                    fixtureB.manifestId(),
                                    fixtureA.context().userId()
                            );
                        }
                )
        );
    }

    @Test
    void dispatchAuthorizationRejectsDifferentMovementManifest() {

        assertSqlState("23514", () ->
                inRollbackTransaction(
                        fixtureA.context(),
                        () -> {

                            insertManifest(fixtureA);

                            UUID differentMovement =
                                    UUID.randomUUID();

                            insertMovement(
                                    differentMovement,
                                    fixtureA.organizationId()
                            );

                            insertAuthorization(
                                    UUID.randomUUID(),
                                    differentMovement,
                                    fixtureA.manifestId(),
                                    fixtureA.context().userId()
                            );
                        }
                )
        );
    }

    @Test
    void historicalRecordsInheritOrganizationOwnership() {

        inRollbackTransaction(
                fixtureA.context(),
                () -> {

                    insertHistoricalFixtures(fixtureA);

                    for (HistoricalTable table :
                            HistoricalTable.values()) {

                        assertEquals(
                                List.of(fixtureA.organizationId()),
                                visibleOrganizations(
                                        table.tableName
                                )
                        );
                    }
                }
        );
    }

    // ========================================================
    // Mutable fixture insertion
    // ========================================================

    private int insertOperationalFixtures(
            MovementFixture fixture
    ) {

        int inserted = insertMovement(
                fixture.movementId(),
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

        inserted += insertAssignment(
                fixture.assignmentId(),
                fixture.movementId(),
                fixture.equipmentId(),
                fixture.organizationId()
        );

        assertEquals(3, inserted);

        return inserted;
    }

    private int insertMovement(
            UUID movementId,
            UUID organizationId
    ) {

        return jdbcTemplate.update("""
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
                movementId,
                "TEST-" + movementId,
                organizationId
        );
    }

    private int insertAssignment(
            UUID assignmentId,
            UUID movementId,
            UUID equipmentId,
            UUID organizationId
    ) {

        return jdbcTemplate.update("""
                INSERT INTO movement_equipment_assignments (
                    id,
                    movement_id,
                    equipment_id,
                    role,
                    assigned_at,
                    organization_id
                )
                VALUES (
                    ?, ?, ?,
                    'CARGO_CARRIER',
                    CURRENT_TIMESTAMP,
                    ?
                )
                """,
                assignmentId,
                movementId,
                equipmentId,
                organizationId
        );
    }

    private int insertAdditionalRecord(
            MutableTable table,
            MovementFixture fixture
    ) {

        return switch (table) {

            case MOVEMENT -> insertMovement(
                    UUID.randomUUID(),
                    fixture.organizationId()
            );

            case ASSIGNMENT -> jdbcTemplate.update("""
                    INSERT INTO movement_equipment_assignments (
                        id,
                        movement_id,
                        equipment_id,
                        role,
                        assigned_at,
                        organization_id
                    )
                    VALUES (
                        ?, ?, ?,
                        'SUPPORT',
                        CURRENT_TIMESTAMP,
                        ?
                    )
                    """,
                    UUID.randomUUID(),
                    fixture.movementId(),
                    fixture.equipmentId(),
                    fixture.organizationId()
            );
        };
    }

    // ========================================================
    // Historical fixture insertion
    // ========================================================

    private void insertHistoricalFixtures(
            MovementFixture fixture
    ) {

        for (HistoricalTable table :
                HistoricalTable.values()) {

            assertEquals(
                    1,
                    insertHistoricalRecord(
                            table,
                            fixture
                    )
            );
        }
    }

    private int insertHistoricalRecord(
            HistoricalTable table,
            MovementFixture fixture
    ) {

        return switch (table) {

            case MANIFEST -> insertManifest(fixture);

            case LIFECYCLE -> insertLifecycleEvent(fixture);

            case VERIFICATION -> insertVerification(fixture);

            case AUTHORIZATION -> insertAuthorization(
                    fixture.authorizationId(),
                    fixture.movementId(),
                    fixture.manifestId(),
                    fixture.context().userId()
            );
        };
    }

    private int insertManifest(MovementFixture fixture) {

        return jdbcTemplate.update("""
                INSERT INTO movement_manifests (
                    id,
                    movement_id,
                    version,
                    snapshot,
                    generated_at
                )
                VALUES (
                    ?, ?, 1,
                    '{}'::jsonb,
                    CURRENT_TIMESTAMP
                )
                """,
                fixture.manifestId(),
                fixture.movementId()
        );
    }

    private int insertLifecycleEvent(
            MovementFixture fixture
    ) {

        return jdbcTemplate.update("""
                INSERT INTO manifest_lifecycle_events (
                    id,
                    manifest_id,
                    previous_status,
                    new_status,
                    actor_id,
                    recorded_at
                )
                VALUES (
                    ?, ?,
                    'DRAFT',
                    'REVIEWED',
                    ?,
                    CURRENT_TIMESTAMP
                )
                """,
                fixture.lifecycleEventId(),
                fixture.manifestId(),
                fixture.context().userId()
        );
    }

    private int insertVerification(
            MovementFixture fixture
    ) {

        return jdbcTemplate.update("""
                INSERT INTO movement_quality_verifications (
                    id,
                    manifest_id,
                    reviewer_id,
                    equipment_assignment_verified,
                    equipment_inspection_completed,
                    cargo_reconciliation_verified,
                    loading_arrangement_verified,
                    cargo_securement_verified,
                    documentation_verified,
                    verified_at
                )
                VALUES (
                    ?, ?, ?,
                    TRUE, TRUE, TRUE,
                    TRUE, TRUE, TRUE,
                    CURRENT_TIMESTAMP
                )
                """,
                fixture.verificationId(),
                fixture.manifestId(),
                fixture.context().userId()
        );
    }

    private int insertAuthorization(
            UUID authorizationId,
            UUID movementId,
            UUID manifestId,
            UUID actorId
    ) {

        return jdbcTemplate.update("""
                INSERT INTO movement_dispatch_authorizations (
                    id,
                    movement_id,
                    manifest_id,
                    authorized_by,
                    operational_revision,
                    authorized_at
                )
                VALUES (
                    ?, ?, ?, ?,
                    0,
                    CURRENT_TIMESTAMP
                )
                """,
                authorizationId,
                movementId,
                manifestId,
                actorId
        );
    }

    // ========================================================
    // Database inspection
    // ========================================================

    private List<UUID> visibleOrganizations(
            String tableName
    ) {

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

    private long movementRevision(
            MovementFixture fixture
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
    // Test-only database context manipulation
    // ========================================================

    private void setDatabaseOrganization(
            UUID organizationId
    ) {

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