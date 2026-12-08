package com.charron.api.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class OrganizationTestFixture {

    private static final List<String> OPERATIONAL_CLEANUP_ORDER =
            List.of(
                    "loading_plan_arrangements",
                    "loading_plan_cargo",
                    "loading_plans",
                    "movement_equipment_assignments",
                    "equipment_configuration_capabilities",
                    "equipment_modifications",
                    "equipment_configurations",
                    "equipment_capabilities",
                    "equipment_cargo_spaces",
                    "equipment_specifications",
                    "equipment_vin_decodes",
                    "movements",
                    "cargo",
                    "equipment"
            );

    private OrganizationTestFixture() {
    }

    public static UUID create(JdbcTemplate jdbcTemplate) {

        UUID organizationId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO organizations (
                    id,
                    name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, 'ACTIVE',
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                organizationId,
                "Test Organization " + organizationId
        );

        return organizationId;
    }

    public static void delete(
            JdbcTemplate jdbcTemplate,
            UUID organizationId
    ) {

        jdbcTemplate.update("""
                DELETE FROM organizations
                WHERE id = ?
                """,
                organizationId
        );
    }

    public static void deleteOperationalFixtures(
            JdbcTemplate jdbcTemplate,
            UUID organizationId
    ) {

        requireTestDatabase(jdbcTemplate);

        if (organizationId == null) {
            return;
        }

        String organizationName = jdbcTemplate.query(
                """
                SELECT name
                FROM organizations
                WHERE id = ?
                """,
                result -> result.next()
                        ? result.getString("name")
                        : null,
                organizationId
        );

        if (organizationName == null) {
            return;
        }

        if (!organizationName.equals(
                "Test Organization " + organizationId
        )) {

            throw new IllegalStateException(
                    "Refusing to delete non-fixture organization"
            );
        }

        for (String table : OPERATIONAL_CLEANUP_ORDER) {

            jdbcTemplate.update(
                    "DELETE FROM " + table
                            + " WHERE organization_id = ?",
                    organizationId
            );
        }

        jdbcTemplate.update("""
                DELETE FROM organization_memberships
                WHERE organization_id = ?
                """,
                organizationId
        );

        jdbcTemplate.update("""
                DELETE FROM organization_registrations
                WHERE organization_id = ?
                """,
                organizationId
        );

        jdbcTemplate.update("""
                DELETE FROM organization_profiles
                WHERE organization_id = ?
                """,
                organizationId
        );

        delete(jdbcTemplate, organizationId);
    }

    public static void deleteUserFixture(
            JdbcTemplate jdbcTemplate,
            UUID userId
    ) {

        requireTestDatabase(jdbcTemplate);

        if (userId == null) {
            return;
        }

        String email = jdbcTemplate.query(
                """
                SELECT email
                FROM users
                WHERE id = ?
                """,
                result -> result.next()
                        ? result.getString("email")
                        : null,
                userId
        );

        if (email == null) {
            return;
        }

        if (!Objects.equals(
                email,
                userId + "@example.test"
        )) {

            throw new IllegalStateException(
                    "Refusing to delete non-fixture user"
            );
        }

        jdbcTemplate.update("""
                DELETE FROM organization_memberships
                WHERE user_id = ?
                """,
                userId
        );

        jdbcTemplate.update("""
                DELETE FROM user_password_credentials
                WHERE user_id = ?
                """,
                userId
        );

        jdbcTemplate.update("""
                DELETE FROM user_external_identities
                WHERE user_id = ?
                """,
                userId
        );

        jdbcTemplate.update("""
                DELETE FROM users
                WHERE id = ?
                """,
                userId
        );
    }

    private static void requireTestDatabase(
            JdbcTemplate jdbcTemplate
    ) {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        String user = jdbcTemplate.queryForObject(
                "SELECT current_user",
                String.class
        );

        if (!"charron_test".equals(database)
                || !"charron_test".equals(user)) {

            throw new IllegalStateException(
                    "Fixture cleanup requires the functional test database"
            );
        }
    }
}