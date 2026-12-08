package com.charron.api.testing;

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
@ActiveProfiles({"test", "restricted-runtime", "security-test"})
class RuntimeSecurityOwnershipTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbcTemplate;

    private UUID organizationA;
    private UUID organizationB;

    private UUID equipmentA;
    private UUID equipmentB;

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

        contextA = createContext(organizationA);
        contextB = createContext(organizationB);

        equipmentA = UUID.randomUUID();
        equipmentB = UUID.randomUUID();

        inTenant(
                contextA,
                () -> insertEquipment(
                        equipmentA,
                        organizationA
                )
        );

        inTenant(
                contextB,
                () -> insertEquipment(
                        equipmentB,
                        organizationB
                )
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbcTemplate == null) {
            return;
        }

        deleteEquipment(equipmentA);
        deleteEquipment(equipmentB);

        if (organizationA != null) {

            OrganizationTestFixture.delete(
                    adminJdbcTemplate,
                    organizationA
            );
        }

        if (organizationB != null) {

            OrganizationTestFixture.delete(
                    adminJdbcTemplate,
                    organizationB
            );
        }
    }

    // ========================================================
    // Ownership derivation
    // ========================================================

    @Test
    void childInheritsParentOwnership() {

        inTenant(
                contextA,
                () -> insertCapability(equipmentA)
        );

        assertEquals(
                organizationA,
                inTenant(
                        contextA,
                        () -> findCapabilityOrganization(equipmentA)
                )
        );
    }

    @Test
    void childAcceptsMatchingExplicitOwnership() {

        inTenant(
                contextA,
                () -> jdbcTemplate.update("""
                        INSERT INTO equipment_capabilities (
                            equipment_id,
                            capability,
                            organization_id
                        )
                        VALUES (?, ?, ?)
                        """,
                        equipmentA,
                        "TEST_CAPABILITY",
                        organizationA
                )
        );

        assertEquals(
                organizationA,
                inTenant(
                        contextA,
                        () -> findCapabilityOrganization(equipmentA)
                )
        );
    }

    @Test
    void childRejectsIncorrectExplicitOwnership() {

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                INSERT INTO equipment_capabilities (
                                    equipment_id,
                                    capability,
                                    organization_id
                                )
                                VALUES (?, ?, ?)
                                """,
                                equipmentA,
                                "TEST_CAPABILITY",
                                organizationB
                        )
                )
        );

        assertEquals(
                0,
                inTenant(
                        contextA,
                        () -> countCapabilities(equipmentA)
                )
        );

        assertEquals(
                0,
                inTenant(
                        contextB,
                        () -> countCapabilities(equipmentB)
                )
        );
    }

    @Test
    void childRejectsNonexistentParent() {

        assertSqlState("23503", () ->
                inTenant(
                        contextA,
                        () -> insertCapability(UUID.randomUUID())
                )
        );
    }

    // ========================================================
    // Ownership immutability
    // ========================================================

    @Test
    void parentOwnershipCannotBeChanged() {

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE equipment
                                SET organization_id = ?
                                WHERE id = ?
                                """,
                                organizationB,
                                equipmentA
                        )
                )
        );

        assertEquals(
                organizationA,
                inTenant(
                        contextA,
                        () -> jdbcTemplate.queryForObject("""
                                SELECT organization_id
                                FROM equipment
                                WHERE id = ?
                                """,
                                UUID.class,
                                equipmentA
                        )
                )
        );
    }

    @Test
    void childOwnershipCannotBeChanged() {

        inTenant(
                contextA,
                () -> insertCapability(equipmentA)
        );

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE equipment_capabilities
                                SET organization_id = ?
                                WHERE equipment_id = ?
                                """,
                                organizationB,
                                equipmentA
                        )
                )
        );

        assertEquals(
                organizationA,
                inTenant(
                        contextA,
                        () -> findCapabilityOrganization(equipmentA)
                )
        );
    }

    @Test
    void childCannotBeReassignedAcrossOrganizations() {

        inTenant(
                contextA,
                () -> insertCapability(equipmentA)
        );

        assertSqlState("23503", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE equipment_capabilities
                                SET equipment_id = ?
                                WHERE equipment_id = ?
                                """,
                                equipmentB,
                                equipmentA
                        )
                )
        );

        assertEquals(
                1,
                inTenant(
                        contextA,
                        () -> countCapabilities(equipmentA)
                )
        );

        assertEquals(
                0,
                inTenant(
                        contextB,
                        () -> countCapabilities(equipmentB)
                )
        );
    }

    @Test
    void childCannotChangeParentAndOwnershipTogether() {

        inTenant(
                contextA,
                () -> insertCapability(equipmentA)
        );

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE equipment_capabilities
                                SET equipment_id = ?,
                                    organization_id = ?
                                WHERE equipment_id = ?
                                """,
                                equipmentB,
                                organizationB,
                                equipmentA
                        )
                )
        );

        assertEquals(
                1,
                inTenant(
                        contextA,
                        () -> countCapabilities(equipmentA)
                )
        );

        assertEquals(
                0,
                inTenant(
                        contextB,
                        () -> countCapabilities(equipmentB)
                )
        );
    }

    // ========================================================
    // Legitimate operational mutations
    // ========================================================

    @Test
    void ordinaryEquipmentUpdatesRemainPermitted() {

        int updated = inTenant(
                contextA,
                () -> jdbcTemplate.update("""
                        UPDATE equipment
                        SET name = ?
                        WHERE id = ?
                        """,
                        "Updated Test Equipment",
                        equipmentA
                )
        );

        assertEquals(1, updated);

        assertEquals(
                "Updated Test Equipment",
                inTenant(
                        contextA,
                        () -> jdbcTemplate.queryForObject("""
                                SELECT name
                                FROM equipment
                                WHERE id = ?
                                """,
                                String.class,
                                equipmentA
                        )
                )
        );
    }

    @Test
    void ordinaryChildUpdatesRemainPermitted() {

        inTenant(
                contextA,
                () -> insertCapability(equipmentA)
        );

        int updated = inTenant(
                contextA,
                () -> jdbcTemplate.update("""
                        UPDATE equipment_capabilities
                        SET capability = ?
                        WHERE equipment_id = ?
                        """,
                        "UPDATED_CAPABILITY",
                        equipmentA
                )
        );

        assertEquals(1, updated);

        assertEquals(
                organizationA,
                inTenant(
                        contextA,
                        () -> findCapabilityOrganization(equipmentA)
                )
        );

        assertEquals(
                "UPDATED_CAPABILITY",
                inTenant(
                        contextA,
                        () -> jdbcTemplate.queryForObject("""
                                SELECT capability
                                FROM equipment_capabilities
                                WHERE equipment_id = ?
                                """,
                                String.class,
                                equipmentA
                        )
                )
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

            TransactionTemplate transactionTemplate =
                    new TransactionTemplate(transactionManager);

            return transactionTemplate.execute(
                    status -> operation.get()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // Database helpers
    // ========================================================

    private int insertEquipment(
            UUID equipmentId,
            UUID organizationId
    ) {

        return jdbcTemplate.update("""
                INSERT INTO equipment (
                    id,
                    name,
                    category,
                    organization_id
                )
                VALUES (?, ?, ?, ?)
                """,
                equipmentId,
                "Test Equipment " + equipmentId,
                "TRAILER",
                organizationId
        );
    }

    private int insertCapability(UUID equipmentId) {

        return jdbcTemplate.update("""
                INSERT INTO equipment_capabilities (
                    equipment_id,
                    capability
                )
                VALUES (?, ?)
                """,
                equipmentId,
                "TEST_CAPABILITY"
        );
    }

    private UUID findCapabilityOrganization(UUID equipmentId) {

        return jdbcTemplate.queryForObject("""
                SELECT organization_id
                FROM equipment_capabilities
                WHERE equipment_id = ?
                """,
                UUID.class,
                equipmentId
        );
    }

    private int countCapabilities(UUID equipmentId) {

        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM equipment_capabilities
                WHERE equipment_id = ?
                """,
                Integer.class,
                equipmentId
        );
    }

    private void deleteEquipment(UUID equipmentId) {

        if (equipmentId == null) {
            return;
        }

        adminJdbcTemplate.update("""
                DELETE FROM equipment_capabilities
                WHERE equipment_id = ?
                """,
                equipmentId
        );

        adminJdbcTemplate.update("""
                DELETE FROM equipment
                WHERE id = ?
                """,
                equipmentId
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