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
class RuntimeSecurityLocationRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbc;

    private UUID organizationA;
    private UUID organizationB;

    private UUID locationA;
    private UUID locationB;

    private TenantContext contextA;
    private TenantContext contextB;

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
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test",
                adminJdbc.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        organizationA =
                OrganizationTestFixture.create(adminJdbc);

        organizationB =
                OrganizationTestFixture.create(adminJdbc);

        locationA = UUID.randomUUID();
        locationB = UUID.randomUUID();

        contextA = createContext(organizationA);
        contextB = createContext(organizationB);

        insertLocation(
                adminJdbc,
                locationA,
                organizationA,
                39.75,
                -104.95
        );

        insertLocation(
                adminJdbc,
                locationB,
                organizationB,
                38.85,
                -104.80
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
    // Read isolation
    // ========================================================

    @Test
    void eachOrganizationSeesOnlyItsOwnLocations() {

        assertEquals(
                List.of(locationA),
                inTenant(contextA, this::visibleLocations)
        );

        assertEquals(
                List.of(locationB),
                inTenant(contextB, this::visibleLocations)
        );
    }

    @Test
    void missingContextReturnsNoLocations() {

        assertTrue(
                inTransaction(this::visibleLocations).isEmpty()
        );
    }

    // ========================================================
    // Insert isolation
    // ========================================================

    @Test
    void sameOrganizationInsertSucceeds() {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                inTenant(
                        contextA,
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationA,
                                40.58,
                                -105.08
                        )
                )
        );

        assertEquals(1, countLocation(adminJdbc, id));

        assertEquals(
                0,
                inTenant(
                        contextB,
                        () -> countLocation(jdbcTemplate, id)
                )
        );
    }

    @Test
    void crossOrganizationInsertIsRejected() {

        UUID id = UUID.randomUUID();

        assertSqlState("42501", () ->
                inTenant(
                        contextA,
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationB,
                                39.75,
                                -104.95
                        )
                )
        );

        assertEquals(0, countLocation(adminJdbc, id));
    }

    @Test
    void missingContextRejectsInsert() {

        UUID id = UUID.randomUUID();

        assertSqlState("42501", () ->
                inTransaction(
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationA,
                                39.75,
                                -104.95
                        )
                )
        );

        assertEquals(0, countLocation(adminJdbc, id));
    }

    // ========================================================
    // Update isolation
    // ========================================================

    @Test
    void sameOrganizationUpdateSucceeds() {

        assertEquals(
                1,
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE public.operational_locations
                                SET name = ?
                                WHERE id = ?
                                """,
                                "Updated Warehouse",
                                locationA
                        )
                )
        );

        assertEquals(
                "Updated Warehouse",
                adminJdbc.queryForObject("""
                        SELECT name
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        String.class,
                        locationA
                )
        );
    }

    @Test
    void crossOrganizationUpdateAffectsNoRows() {

        assertEquals(
                0,
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE public.operational_locations
                                SET name = 'Unauthorized Update'
                                WHERE id = ?
                                """,
                                locationB
                        )
                )
        );

        assertEquals(
                "Test Location " + locationB,
                adminJdbc.queryForObject("""
                        SELECT name
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        String.class,
                        locationB
                )
        );
    }

    // ========================================================
    // Delete isolation
    // ========================================================

    @Test
    void sameOrganizationDeleteSucceeds() {

        assertEquals(
                1,
                inTenant(
                        contextA,
                        () -> deleteLocation(locationA)
                )
        );

        assertEquals(0, countLocation(adminJdbc, locationA));
        assertEquals(1, countLocation(adminJdbc, locationB));
    }

    @Test
    void crossOrganizationDeleteAffectsNoRows() {

        assertEquals(
                0,
                inTenant(
                        contextA,
                        () -> deleteLocation(locationB)
                )
        );

        assertEquals(1, countLocation(adminJdbc, locationB));
    }

    // ========================================================
    // Ownership and geographic integrity
    // ========================================================

    @Test
    void locationOwnershipCannotBeReassigned() {

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE public.operational_locations
                                SET organization_id = ?
                                WHERE id = ?
                                """,
                                organizationB,
                                locationA
                        )
                )
        );

        assertEquals(
                organizationA,
                adminJdbc.queryForObject("""
                        SELECT organization_id
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        UUID.class,
                        locationA
                )
        );
    }

    @Test
    void invalidLatitudeIsRejected() {

        UUID id = UUID.randomUUID();

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationA,
                                91.0,
                                -104.95
                        )
                )
        );

        assertEquals(0, countLocation(adminJdbc, id));
    }

    @Test
    void invalidLongitudeIsRejected() {

        UUID id = UUID.randomUUID();

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationA,
                                39.75,
                                -181.0
                        )
                )
        );

        assertEquals(0, countLocation(adminJdbc, id));
    }

    // ========================================================
    // Shared reference protection
    // ========================================================

    @Test
    void runtimeCannotInsertGeographicReference() {

        assertSqlState("42501", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                INSERT INTO
                                    public.geographic_reference_locations (
                                        id,
                                        name,
                                        country_code,
                                        latitude,
                                        longitude,
                                        source_system,
                                        source_reference
                                    )
                                VALUES (?, ?, ?, ?, ?, ?, ?)
                                """,
                                UUID.randomUUID(),
                                "Unauthorized Reference",
                                "US",
                                39.75,
                                -104.95,
                                "TEST",
                                UUID.randomUUID().toString()
                        )
                )
        );
    }

    // ========================================================
    // Context switching
    // ========================================================

    @Test
    void sequentialTenantTransactionsRemainIsolated() {

        assertEquals(
                List.of(locationA),
                inTenant(contextA, this::visibleLocations)
        );

        assertEquals(
                List.of(locationB),
                inTenant(contextB, this::visibleLocations)
        );

        assertTrue(
                inTransaction(this::visibleLocations).isEmpty()
        );

        assertEquals(
                List.of(locationA),
                inTenant(contextA, this::visibleLocations)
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

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        return transaction.execute(
                status -> operation.get()
        );
    }

    // ========================================================
    // Database helpers
    // ========================================================

    private int insertLocation(
            JdbcTemplate template,
            UUID id,
            UUID organizationId,
            double latitude,
            double longitude
    ) {

        return template.update("""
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
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id,
                organizationId,
                "Test Location " + id,
                "WAREHOUSE",
                "US",
                latitude,
                longitude,
                "SYNTHETIC"
        );
    }

    private List<UUID> visibleLocations() {

        return jdbcTemplate.queryForList("""
                SELECT id
                FROM public.operational_locations
                ORDER BY id
                """,
                UUID.class
        );
    }

    private int countLocation(
            JdbcTemplate template,
            UUID id
    ) {

        return template.queryForObject("""
                SELECT COUNT(*)
                FROM public.operational_locations
                WHERE id = ?
                """,
                Integer.class,
                id
        );
    }

    private int deleteLocation(UUID id) {

        return jdbcTemplate.update("""
                DELETE FROM public.operational_locations
                WHERE id = ?
                """,
                id
        );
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