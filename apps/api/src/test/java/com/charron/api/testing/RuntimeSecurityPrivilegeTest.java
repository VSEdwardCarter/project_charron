package com.charron.api.testing;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({"test", "restricted-runtime", "security-test"})
class RuntimeSecurityPrivilegeTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void applicationUsesRestrictedRuntimeRole() {

        String currentUser = jdbcTemplate.queryForObject(
                "SELECT current_user",
                String.class
        );

        assertEquals("charron_test_runtime", currentUser);
    }

    @Test
    void runtimeUsesIsolatedTestDatabase() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertEquals("charron_test", database);
    }

    @Test
    void runtimeHasNoElevatedRolePrivileges() {

        Boolean elevated = jdbcTemplate.queryForObject("""
                SELECT rolsuper
                    OR rolbypassrls
                    OR rolcreatedb
                    OR rolcreaterole
                    OR rolreplication
                FROM pg_roles
                WHERE rolname = current_user
                """,
                Boolean.class
        );

        assertEquals(Boolean.FALSE, elevated);
    }

    @Test
    void runtimeCannotAssumeAdministratorRole() {

        Boolean member = jdbcTemplate.queryForObject("""
                SELECT pg_has_role(
                    current_user,
                    'charron_test',
                    'MEMBER'
                )
                """,
                Boolean.class
        );

        assertEquals(Boolean.FALSE, member);
    }

    @Test
    void runtimeCannotAssumeMigrationRole() {

        Boolean member = jdbcTemplate.queryForObject("""
                SELECT pg_has_role(
                    current_user,
                    'charron_test_migration',
                    'MEMBER'
                )
                """,
                Boolean.class
        );

        assertEquals(Boolean.FALSE, member);
    }

    @Test
    void runtimeCannotCreateSchemaObjects() {

        Boolean permitted = jdbcTemplate.queryForObject("""
                SELECT has_schema_privilege(
                    current_user,
                    'public',
                    'CREATE'
                )
                """,
                Boolean.class
        );

        assertEquals(Boolean.FALSE, permitted);
    }

    @Test
    void runtimeOwnsNoApplicationTables() {

        Long ownedTables = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_tables
                WHERE schemaname = 'public'
                  AND tableowner = current_user
                """,
                Long.class
        );

        assertEquals(0L, ownedTables);
    }

    @Test
    void runtimeCanAccessMutableOperationalTables() {

        String[] tables = {
                "cargo",
                "equipment",
                "equipment_capabilities",
                "equipment_cargo_spaces",
                "equipment_configuration_capabilities",
                "equipment_configurations",
                "equipment_modifications",
                "equipment_specifications",
                "equipment_vin_decodes",
                "loading_plan_arrangements",
                "loading_plan_cargo",
                "loading_plans",
                "movement_equipment_assignments",
                "movements",
                "operational_locations",
                "shipments",
                "shipment_cargo"
        };

        for (String table : tables) {

            assertPrivilege(table, "SELECT", true);
            assertPrivilege(table, "INSERT", true);
            assertPrivilege(table, "UPDATE", true);
            assertPrivilege(table, "DELETE", true);
            assertPrivilege(table, "TRUNCATE", false);
        }
    }

    @Test
    void runtimeCannotModifyHistoricalRecords() {

        String[] tables = {
                "equipment_modification_events",
                "manifest_lifecycle_events",
                "movement_dispatch_authorizations",
                "movement_manifests",
                "movement_quality_verifications"
        };

        for (String table : tables) {

            assertPrivilege(table, "SELECT", true);
            assertPrivilege(table, "INSERT", true);
            assertPrivilege(table, "UPDATE", false);
            assertPrivilege(table, "DELETE", false);
            assertPrivilege(table, "TRUNCATE", false);
        }
    }

    @Test
    void runtimeIdentityTableAccessIsReadOnly() {

        String[] tables = {
                "users",
                "user_password_credentials",
                "user_external_identities",
                "organizations",
                "organization_memberships",
                "organization_profiles",
                "organization_registrations"
        };

        for (String table : tables) {

            assertPrivilege(table, "SELECT", true);
            assertPrivilege(table, "INSERT", false);
            assertPrivilege(table, "UPDATE", false);
            assertPrivilege(table, "DELETE", false);
            assertPrivilege(table, "TRUNCATE", false);
        }
    }

    @Test
    void runtimeCanRecordSuccessfulExternalAuthentication() {

        Boolean permitted = jdbcTemplate.queryForObject("""
            SELECT has_column_privilege(
                current_user,
                'public.user_external_identities',
                'last_authenticated_at',
                'UPDATE'
            )
            """,
                Boolean.class
        );

        assertEquals(Boolean.TRUE, permitted);

        int updatedRows = jdbcTemplate.update("""
            UPDATE public.user_external_identities
            SET last_authenticated_at = CURRENT_TIMESTAMP
            WHERE FALSE
            """);

        assertEquals(0, updatedRows);
    }

    @Test
    void runtimeCannotModifyExternalIdentityAttributes() {

        String[] protectedColumns = {
                "id",
                "user_id",
                "issuer",
                "subject",
                "created_at"
        };

        for (String column : protectedColumns) {

            Boolean permitted = jdbcTemplate.queryForObject("""
                SELECT has_column_privilege(
                    current_user,
                    'public.user_external_identities',
                    ?,
                    'UPDATE'
                )
                """,
                    Boolean.class,
                    column
            );

            assertEquals(
                    Boolean.FALSE,
                    permitted,
                    "Unexpected UPDATE privilege: " + column
            );
        }
    }

    @Test
    void runtimeGeographicReferenceAccessIsReadOnly() {

        String table = "geographic_reference_locations";

        assertPrivilege(table, "SELECT", true);
        assertPrivilege(table, "INSERT", false);
        assertPrivilege(table, "UPDATE", false);
        assertPrivilege(table, "DELETE", false);
        assertPrivilege(table, "TRUNCATE", false);
    }

    @Test
    void runtimeCannotAccessDeferredIntegrationData() {

        assertNoDataPrivileges("external_source_records");
    }

    @Test
    void runtimeCannotAccessFlywayHistory() {

        assertNoDataPrivileges("flyway_schema_history");
    }

    @Test
    void runtimeCanExecuteOrganizationProvisioning() {

        Boolean permitted = jdbcTemplate.queryForObject("""
            SELECT has_function_privilege(
                current_user,
                'public.create_organization(uuid,text,jsonb,jsonb)',
                'EXECUTE'
            )
            """,
                Boolean.class
        );

        assertEquals(Boolean.TRUE, permitted);
    }

    @Test
    void organizationProvisioningIsNotPubliclyExecutable() {

        Boolean publiclyExecutable = jdbcTemplate.queryForObject("""
            SELECT EXISTS (
                SELECT 1
                FROM pg_proc p
                CROSS JOIN LATERAL aclexplode(
                    COALESCE(
                        p.proacl,
                        acldefault('f', p.proowner)
                    )
                ) AS privilege
                WHERE p.oid =
                    'public.create_organization(uuid,text,jsonb,jsonb)'::regprocedure
                  AND privilege.grantee = 0
                  AND privilege.privilege_type = 'EXECUTE'
            )
            """,
                Boolean.class
        );

        assertEquals(Boolean.FALSE, publiclyExecutable);
    }

    private void assertNoDataPrivileges(String table) {

        assertPrivilege(table, "SELECT", false);
        assertPrivilege(table, "INSERT", false);
        assertPrivilege(table, "UPDATE", false);
        assertPrivilege(table, "DELETE", false);
        assertPrivilege(table, "TRUNCATE", false);
    }

    private void assertPrivilege(
            String table,
            String privilege,
            boolean expected
    ) {

        Boolean actual = jdbcTemplate.queryForObject("""
                SELECT has_table_privilege(
                    current_user,
                    ?,
                    ?
                )
                """,
                Boolean.class,
                "public." + table,
                privilege
        );

        assertEquals(
                expected,
                actual,
                table + ": " + privilege
        );
    }
}