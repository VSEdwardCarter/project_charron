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
class RuntimeSecurityCargoRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbcTemplate;

    private UUID organizationA;
    private UUID organizationB;

    private UUID cargoA;
    private UUID cargoB;

    private TenantContext contextA;
    private TenantContext contextB;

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

        organizationA =
                OrganizationTestFixture.create(adminJdbcTemplate);

        organizationB =
                OrganizationTestFixture.create(adminJdbcTemplate);

        cargoA = UUID.randomUUID();
        cargoB = UUID.randomUUID();

        contextA = createContext(organizationA);
        contextB = createContext(organizationB);

        insertCargo(adminJdbcTemplate, cargoA, organizationA);
        insertCargo(adminJdbcTemplate, cargoB, organizationB);
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbcTemplate == null) {
            return;
        }

        if (organizationA != null) {

            OrganizationTestFixture.deleteOperationalFixtures(
                    adminJdbcTemplate,
                    organizationA
            );
        }

        if (organizationB != null) {

            OrganizationTestFixture.deleteOperationalFixtures(
                    adminJdbcTemplate,
                    organizationB
            );
        }
    }

    // ========================================================
    // SELECT isolation
    // ========================================================

    @Test
    void unfilteredSelectReturnsOnlyCurrentOrganizationCargo() {

        List<UUID> visibleA = inTenant(
                contextA,
                this::findVisibleCargo
        );

        List<UUID> visibleB = inTenant(
                contextB,
                this::findVisibleCargo
        );

        assertEquals(List.of(cargoA), visibleA);
        assertEquals(List.of(cargoB), visibleB);
    }

    @Test
    void crossOrganizationSelectReturnsNoRows() {

        assertEquals(
                0,
                inTenant(
                        contextA,
                        () -> countCargo(jdbcTemplate, cargoB)
                )
        );

        assertEquals(
                0,
                inTenant(
                        contextB,
                        () -> countCargo(jdbcTemplate, cargoA)
                )
        );
    }

    // ========================================================
    // INSERT isolation
    // ========================================================

    @Test
    void sameOrganizationInsertSucceeds() {

        UUID newCargo = UUID.randomUUID();

        int inserted = inTenant(
                contextA,
                () -> insertCargo(
                        jdbcTemplate,
                        newCargo,
                        organizationA
                )
        );

        assertEquals(1, inserted);

        assertEquals(
                1,
                countCargo(adminJdbcTemplate, newCargo)
        );

        assertEquals(
                0,
                inTenant(
                        contextB,
                        () -> countCargo(jdbcTemplate, newCargo)
                )
        );
    }

    @Test
    void crossOrganizationInsertIsRejected() {

        UUID newCargo = UUID.randomUUID();

        assertSqlState("42501", () ->
                inTenant(
                        contextA,
                        () -> insertCargo(
                                jdbcTemplate,
                                newCargo,
                                organizationB
                        )
                )
        );

        assertEquals(
                0,
                countCargo(adminJdbcTemplate, newCargo)
        );
    }

    // ========================================================
    // UPDATE isolation
    // ========================================================

    @Test
    void sameOrganizationUpdateSucceeds() {

        int updated = inTenant(
                contextA,
                () -> updateCargoName(
                        cargoA,
                        "Updated Cargo A"
                )
        );

        assertEquals(1, updated);

        assertEquals(
                "Updated Cargo A",
                findCargoName(adminJdbcTemplate, cargoA)
        );
    }

    @Test
    void crossOrganizationUpdateAffectsNoRows() {

        String originalName =
                findCargoName(adminJdbcTemplate, cargoB);

        int updated = inTenant(
                contextA,
                () -> updateCargoName(
                        cargoB,
                        "Unauthorized Update"
                )
        );

        assertEquals(0, updated);

        assertEquals(
                originalName,
                findCargoName(adminJdbcTemplate, cargoB)
        );
    }

    @Test
    void unfilteredUpdateAffectsOnlyCurrentOrganization() {

        String originalNameB =
                findCargoName(adminJdbcTemplate, cargoB);

        int updated = inTenant(
                contextA,
                () -> jdbcTemplate.update("""
                        UPDATE public.cargo
                        SET name = ?
                        """,
                        "Bulk Cargo Update"
                )
        );

        assertEquals(1, updated);

        assertEquals(
                "Bulk Cargo Update",
                findCargoName(adminJdbcTemplate, cargoA)
        );

        assertEquals(
                originalNameB,
                findCargoName(adminJdbcTemplate, cargoB)
        );
    }

    // ========================================================
    // DELETE isolation
    // ========================================================

    @Test
    void sameOrganizationDeleteSucceeds() {

        int deleted = inTenant(
                contextA,
                () -> deleteCargo(cargoA)
        );

        assertEquals(1, deleted);

        assertEquals(
                0,
                countCargo(adminJdbcTemplate, cargoA)
        );

        assertEquals(
                1,
                countCargo(adminJdbcTemplate, cargoB)
        );
    }

    @Test
    void crossOrganizationDeleteAffectsNoRows() {

        int deleted = inTenant(
                contextA,
                () -> deleteCargo(cargoB)
        );

        assertEquals(0, deleted);

        assertEquals(
                1,
                countCargo(adminJdbcTemplate, cargoB)
        );
    }

    @Test
    void unfilteredDeleteAffectsOnlyCurrentOrganization() {

        int deleted = inTenant(
                contextA,
                () -> jdbcTemplate.update("""
                        DELETE FROM public.cargo
                        """)
        );

        assertEquals(1, deleted);

        assertEquals(
                0,
                countCargo(adminJdbcTemplate, cargoA)
        );

        assertEquals(
                1,
                countCargo(adminJdbcTemplate, cargoB)
        );
    }

    // ========================================================
    // Missing context
    // ========================================================

    @Test
    void missingContextReturnsNoCargo() {

        assertTrue(
                inTransaction(this::findVisibleCargo)
                        .isEmpty()
        );
    }

    @Test
    void missingContextRejectsInsert() {

        UUID newCargo = UUID.randomUUID();

        assertSqlState("42501", () ->
                inTransaction(
                        () -> insertCargo(
                                jdbcTemplate,
                                newCargo,
                                organizationA
                        )
                )
        );

        assertEquals(
                0,
                countCargo(adminJdbcTemplate, newCargo)
        );
    }

    @Test
    void missingContextPreventsUpdateAndDelete() {

        String originalName =
                findCargoName(adminJdbcTemplate, cargoA);

        int updated = inTransaction(
                () -> updateCargoName(
                        cargoA,
                        "Unauthorized Update"
                )
        );

        int deleted = inTransaction(
                () -> deleteCargo(cargoA)
        );

        assertEquals(0, updated);
        assertEquals(0, deleted);

        assertEquals(
                originalName,
                findCargoName(adminJdbcTemplate, cargoA)
        );

        assertEquals(
                1,
                countCargo(adminJdbcTemplate, cargoA)
        );
    }

    // ========================================================
    // Ownership integrity
    // ========================================================

    @Test
    void cargoOwnershipCannotBeReassigned() {

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE public.cargo
                                SET organization_id = ?
                                WHERE id = ?
                                """,
                                organizationB,
                                cargoA
                        )
                )
        );

        assertEquals(
                organizationA,
                adminJdbcTemplate.queryForObject("""
                        SELECT organization_id
                        FROM public.cargo
                        WHERE id = ?
                        """,
                        UUID.class,
                        cargoA
                )
        );
    }

    // ========================================================
    // Invalid context
    // ========================================================

    @Test
    void malformedOrganizationContextIsRejected() {

        assertSqlState("22P02", () ->
                inTransaction(() -> {

                    jdbcTemplate.queryForObject("""
                            SELECT set_config(
                                'charron.organization_id',
                                'invalid-uuid',
                                true
                            )
                            """,
                            String.class
                    );

                    return findVisibleCargo();
                })
        );

        assertTrue(
                inTransaction(this::findVisibleCargo)
                        .isEmpty()
        );
    }

    // ========================================================
    // Context switching
    // ========================================================

    @Test
    void sequentialTenantTransactionsRemainIsolated() {

        assertEquals(
                List.of(cargoA),
                inTenant(contextA, this::findVisibleCargo)
        );

        assertEquals(
                List.of(cargoB),
                inTenant(contextB, this::findVisibleCargo)
        );

        assertTrue(
                inTransaction(this::findVisibleCargo)
                        .isEmpty()
        );

        assertEquals(
                List.of(cargoA),
                inTenant(contextA, this::findVisibleCargo)
        );
    }

    @Test
    void rejectedTransactionDoesNotContaminateNextTenant() {

        UUID newCargo = UUID.randomUUID();

        assertSqlState("42501", () ->
                inTenant(
                        contextA,
                        () -> insertCargo(
                                jdbcTemplate,
                                newCargo,
                                organizationB
                        )
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        assertEquals(
                List.of(cargoB),
                inTenant(contextB, this::findVisibleCargo)
        );

        assertTrue(
                inTransaction(this::findVisibleCargo)
                        .isEmpty()
        );
    }

    // ========================================================
    // Transaction helpers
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

        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);

        return transactionTemplate.execute(
                status -> operation.get()
        );
    }

    // ========================================================
    // Database helpers
    // ========================================================

    private int insertCargo(
            JdbcTemplate template,
            UUID cargoId,
            UUID organizationId
    ) {

        return template.update("""
                INSERT INTO public.cargo (
                    id,
                    name,
                    organization_id
                )
                VALUES (?, ?, ?)
                """,
                cargoId,
                "Test Cargo " + cargoId,
                organizationId
        );
    }

    private List<UUID> findVisibleCargo() {

        return jdbcTemplate.queryForList("""
                SELECT id
                FROM public.cargo
                ORDER BY id
                """,
                UUID.class
        );
    }

    private int countCargo(
            JdbcTemplate template,
            UUID cargoId
    ) {

        return template.queryForObject("""
                SELECT COUNT(*)
                FROM public.cargo
                WHERE id = ?
                """,
                Integer.class,
                cargoId
        );
    }

    private String findCargoName(
            JdbcTemplate template,
            UUID cargoId
    ) {

        return template.queryForObject("""
                SELECT name
                FROM public.cargo
                WHERE id = ?
                """,
                String.class,
                cargoId
        );
    }

    private int updateCargoName(
            UUID cargoId,
            String name
    ) {

        return jdbcTemplate.update("""
                UPDATE public.cargo
                SET name = ?
                WHERE id = ?
                """,
                name,
                cargoId
        );
    }

    private int deleteCargo(UUID cargoId) {

        return jdbcTemplate.update("""
                DELETE FROM public.cargo
                WHERE id = ?
                """,
                cargoId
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