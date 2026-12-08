package com.charron.api.admin;

import org.flywaydb.core.Flyway;

public final class DatabaseMigrationCommand {

    private DatabaseMigrationCommand() {
    }

    public static void main(String[] args) {

        if (args.length != 0) {
            throw new IllegalArgumentException(
                    "DatabaseMigrationCommand does not accept arguments."
            );
        }

        String jdbcUrl = requireEnvironment(
                "CHARRON_DB_URL"
        );

        String username = requireEnvironment(
                "CHARRON_DB_MIGRATION_USER"
        );

        String password = requireEnvironment(
                "CHARRON_DB_MIGRATION_PASSWORD"
        );

        String target = System.getenv(
                "CHARRON_DB_MIGRATION_TARGET"
        );

        var configuration = Flyway.configure()
                .dataSource(jdbcUrl, username, password)
                .locations("classpath:db/migration")
                .defaultSchema("public")
                .validateOnMigrate(true)
                .cleanDisabled(true);

        if (target != null && !target.isBlank()) {

            // Historical migration targets are permitted only
            // in the disposable upgrade validation environment.
            if (!jdbcUrl.equals(
                    "jdbc:postgresql://127.0.0.1:5439/charron_upgrade"
            )) {
                throw new IllegalStateException(
                        "Explicit migration targets are restricted "
                                + "to the upgrade validation database."
                );
            }

            configuration.target(target);
        }

        Flyway flyway = configuration.load();

        System.out.println(
                "Starting CHARRON database migration."
        );

        var result = flyway.migrate();

        flyway.validate();

        System.out.println(
                "Migrations executed: "
                        + result.migrationsExecuted
        );

        System.out.println(
                "CHARRON database migration completed."
        );
    }

    private static String requireEnvironment(String name) {

        String value = System.getenv(name);

        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "Required environment variable missing: " + name
            );
        }

        return value;
    }
}