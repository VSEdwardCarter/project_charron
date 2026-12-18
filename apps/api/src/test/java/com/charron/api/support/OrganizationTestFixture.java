package com.charron.api.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class OrganizationTestFixture {

    private static final List<String> OPERATIONAL_CLEANUP_ORDER =
            List.of(
                    "movement_dispatch_authorizations",
                    "movement_quality_verifications",
                    "manifest_lifecycle_events",
                    "movement_manifests",
                    "loading_plan_arrangements",
                    "loading_plan_cargo",
                    "loading_plans",
                    "movement_equipment_assignments",
                    "movements",
                    "equipment_modification_events",
                    "equipment_modifications",
                    "equipment_configuration_capabilities",
                    "equipment_configurations",
                    "equipment_cargo_spaces",
                    "equipment_vin_decodes",
                    "equipment_specifications",
                    "equipment_capabilities",
                    "equipment",
                    "shipment_cargo",
                    "shipments",
                    "cargo",
                    "handling_duration_profiles",
                    "operational_locations"
            );

    private static final List<DeletionTrigger> DELETION_TRIGGERS =
            List.of(
                    new DeletionTrigger(
                            "movement_dispatch_authorizations",
                            "trg_prevent_dispatch_authorization_mutation"
                    ),
                    new DeletionTrigger(
                            "movement_quality_verifications",
                            "trg_prevent_quality_verification_delete"
                    ),
                    new DeletionTrigger(
                            "manifest_lifecycle_events",
                            "trg_prevent_manifest_lifecycle_event_delete"
                    ),
                    new DeletionTrigger(
                            "movement_manifests",
                            "trg_prevent_movement_manifest_delete"
                    ),
                    new DeletionTrigger(
                            "equipment_modification_events",
                            "trg_prevent_modification_event_delete"
                    )
            );

    private record DeletionTrigger(
            String table,
            String trigger
    ) {
    }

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

        var dataSource = Objects.requireNonNull(
                jdbcTemplate.getDataSource()
        );

        TransactionTemplate cleanupTransaction =
                new TransactionTemplate(
                        new DataSourceTransactionManager(dataSource)
                );

        cleanupTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRED
        );

        cleanupTransaction.setTimeout(30);

        cleanupTransaction.executeWithoutResult(status -> {

            requireTestDatabase(jdbcTemplate);

            // Acquire table locks in a consistent order.
            // Trigger changes and fixture deletion are atomic.

            for (DeletionTrigger trigger : DELETION_TRIGGERS) {

                String enabled = jdbcTemplate.queryForObject(
                        """
                        SELECT t.tgenabled::text
                        FROM pg_trigger t
                        JOIN pg_class c ON c.oid = t.tgrelid
                        JOIN pg_namespace n ON n.oid = c.relnamespace
                        WHERE n.nspname = 'public'
                          AND c.relname = ?
                          AND t.tgname = ?
                          AND NOT t.tgisinternal
                        """,
                        String.class,
                        trigger.table(),
                        trigger.trigger()
                );

                if (!"O".equals(enabled)) {

                    throw new IllegalStateException(
                            "Unexpected fixture trigger state: "
                                    + trigger.trigger()
                    );
                }

                jdbcTemplate.execute(
                        "ALTER TABLE public." + trigger.table()
                                + " DISABLE TRIGGER "
                                + trigger.trigger()
                );
            }

            for (String table : OPERATIONAL_CLEANUP_ORDER) {

                jdbcTemplate.update(
                        "DELETE FROM public." + table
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

            for (DeletionTrigger trigger : DELETION_TRIGGERS) {

                jdbcTemplate.execute(
                        "ALTER TABLE public." + trigger.table()
                                + " ENABLE TRIGGER "
                                + trigger.trigger()
                );
            }
        });
    }

    public static void deleteUserFixture(
            JdbcTemplate jdbcTemplate,
            UUID userId
    ) {

        deleteUserFixture(
                jdbcTemplate,
                userId,
                userId + "@example.test"
        );
    }

    public static void deleteUserFixture(
            JdbcTemplate jdbcTemplate,
            UUID userId,
            String expectedEmail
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

        if (expectedEmail == null
                || !expectedEmail.endsWith("@example.test")
                || !Objects.equals(email, expectedEmail)) {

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
                DELETE FROM authentication_sessions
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