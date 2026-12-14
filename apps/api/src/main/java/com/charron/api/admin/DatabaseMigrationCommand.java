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

        String databaseMode = System.getenv()
                .getOrDefault(
                        "CHARRON_DB_MIGRATION_MODE",
                        "persistent"
                );

        String sandboxUrl =
                "jdbc:postgresql://127.0.0.1:5438/charron_sandbox";

        String sandboxTestUrl =
                "jdbc:postgresql://127.0.0.1:5435/charron_test_sandbox";

        String[] locations = switch (databaseMode) {

            case "persistent" -> {

                if (jdbcUrl.equals(sandboxUrl)
                        || jdbcUrl.equals(sandboxTestUrl)
                        || username.startsWith("charron_sandbox_")
                        || username.startsWith("charron_test_sandbox_")) {

                    throw new IllegalStateException(
                            "Sandbox database requires sandbox migration mode."
                    );
                }

                yield new String[]{
                        "classpath:db/migration",
                        "classpath:db/persistent"
                };
            }

            case "sandbox" -> {

                boolean developmentSandbox =
                        jdbcUrl.equals(sandboxUrl)
                                && username.equals(
                                        "charron_sandbox_migration"
                                );

                boolean testSandbox =
                        jdbcUrl.equals(sandboxTestUrl)
                                && username.equals(
                                        "charron_test_sandbox_migration"
                                );

                if (!developmentSandbox && !testSandbox) {

                    throw new IllegalStateException(
                            "Invalid sandbox migration database or account."
                    );
                }

                if (target != null && !target.isBlank()) {

                    throw new IllegalStateException(
                            "Sandbox migration targets cannot be overridden."
                    );
                }

                yield new String[]{
                        "classpath:db/migration",
                        "classpath:db/sandbox"
                };
            }

            default -> throw new IllegalStateException(
                    "Unsupported database migration mode."
            );
        };

        System.out.println(
                "Database migration mode: " + databaseMode
        );

        var configuration = Flyway.configure()
                .dataSource(jdbcUrl, username, password)
                .locations(locations)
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