package com.charron.api.testing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

public final class DatabaseReadinessPreflight {

    private static final String ADMIN_USER = "charron_test";

    private static final String ADMIN_PASSWORD =
            "charron_test_only";

    private DatabaseReadinessPreflight() {
    }

    public static void main(String[] args) {

        if (args.length != 1) {
            throw new IllegalArgumentException(
                    "Expected persistent, sandbox, or concurrency"
            );
        }

        switch (args[0]) {

            case "persistent" -> verify(
                    "charron_test",
                    DatabaseMigrationReadiness.Mode.PERSISTENT
            );

            case "sandbox" -> verify(
                    "charron_test_sandbox",
                    DatabaseMigrationReadiness.Mode.SANDBOX
            );

            case "concurrency" -> verify(
                    "charron_test_concurrency",
                    DatabaseMigrationReadiness.Mode.PERSISTENT
            );

            default -> throw new IllegalArgumentException(
                    "Unsupported database mode: " + args[0]
            );
        }
    }

    private static void verify(
            String database,
            DatabaseMigrationReadiness.Mode mode
    ) {

        System.out.println(
                "Validating database readiness: " + database
        );

        var dataSource = new DriverManagerDataSource();

        dataSource.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/"
                        + database
                        + "?connectTimeout=5&socketTimeout=30"
        );

        dataSource.setUsername(ADMIN_USER);
        dataSource.setPassword(ADMIN_PASSWORD);

        var jdbc = new JdbcTemplate(dataSource);

        jdbc.setQueryTimeout(15);

        assertEquals(
                database,
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Unexpected test database."
        );

        assertEquals(
                ADMIN_USER,
                jdbc.queryForObject(
                        "SELECT current_user",
                        String.class
                ),
                "Unexpected test administrative account."
        );

        DatabaseMigrationReadiness.assertReady(jdbc, mode);

        System.out.println(
                "Database readiness passed: " + database
        );
    }
}