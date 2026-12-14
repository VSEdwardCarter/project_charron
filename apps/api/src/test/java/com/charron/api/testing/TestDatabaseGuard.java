package com.charron.api.testing;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

public class TestDatabaseGuard
        implements ApplicationContextInitializer<
        ConfigurableApplicationContext> {

    private static final String EXPECTED_URL =
            "jdbc:postgresql://127.0.0.1:5435/charron_test";

    private static final String EXPECTED_CONCURRENCY_URL =
            "jdbc:postgresql://127.0.0.1:5435/charron_test_concurrency";

    private static final String EXPECTED_SANDBOX_URL =
            "jdbc:postgresql://127.0.0.1:5435/charron_test_sandbox";

    private static final String EXPECTED_SANDBOX_RUNTIME_USER =
            "charron_test_sandbox_runtime";

    private static final String EXPECTED_USER =
            "charron_test";

    private static final String EXPECTED_RUNTIME_USER =
            "charron_test_runtime";

    private static final String EXPECTED_MIGRATION_USER =
            "charron_test_migration";

    private static final String EXPECTED_VPIC_URL =
            "jdbc:postgresql://127.0.0.1:5436/vpic_test";

    private static final String EXPECTED_VPIC_USER =
            "vpic_test_reader";

    @Override
    public void initialize(
            ConfigurableApplicationContext context
    ) {

        Environment environment = context.getEnvironment();

        boolean restrictedRuntime = environment.acceptsProfiles(
                Profiles.of("restricted-runtime")
        );

        boolean concurrencyTest = environment.acceptsProfiles(
                Profiles.of("concurrency-test")
        );

        boolean sandboxTest = environment.acceptsProfiles(
                Profiles.of("sandbox-test")
        );

        if (sandboxTest && (!restrictedRuntime || concurrencyTest)) {

            throw new IllegalStateException(
                    "TEST DATABASE SAFETY VIOLATION: "
                            + "sandbox-test requires restricted-runtime "
                            + "and prohibits concurrency-test. "
                            + "Application startup aborted."
            );
        }

        // Concurrency tests must use restricted-runtime privileges.

        if (concurrencyTest && !restrictedRuntime) {

            throw new IllegalStateException(
                    "TEST DATABASE SAFETY VIOLATION: "
                            + "concurrency-test requires the "
                            + "restricted-runtime profile. "
                            + "Application startup aborted."
            );
        }

        String expectedUrl = concurrencyTest
                ? EXPECTED_CONCURRENCY_URL
                : EXPECTED_URL;

        String expectedDatasourceUser = restrictedRuntime
                ? EXPECTED_RUNTIME_USER
                : EXPECTED_USER;

        // Sandbox database protection.

        if (sandboxTest) {

            require(
                    environment,
                    "charron.sandbox.datasource.enabled",
                    "true"
            );

            require(
                    environment,
                    "charron.sandbox.datasource.url",
                    EXPECTED_SANDBOX_URL
            );

            require(
                    environment,
                    "charron.sandbox.datasource.username",
                    EXPECTED_SANDBOX_RUNTIME_USER
            );

        } else {

            boolean sandboxEnabled = environment.getProperty(
                    "charron.sandbox.datasource.enabled",
                    Boolean.class,
                    false
            );

            if (sandboxEnabled) {

                throw new IllegalStateException(
                        "TEST DATABASE SAFETY VIOLATION: "
                                + "Sandbox datasource requires sandbox-test. "
                                + "Application startup aborted."
                );
            }
        }

        // Operational database protection.

        require(
                environment,
                "spring.datasource.url",
                expectedUrl
        );

        require(
                environment,
                "spring.datasource.username",
                expectedDatasourceUser
        );

        // Flyway database protection.

        require(
                environment,
                "spring.flyway.url",
                expectedUrl
        );

        require(
                environment,
                "spring.flyway.user",
                EXPECTED_MIGRATION_USER
        );

        require(
                environment,
                "spring.flyway.locations",
                "classpath:db/migration,classpath:db/persistent"
        );

        // Isolated vPIC reference database protection.

        require(
                environment,
                "charron.vpic.enabled",
                "true"
        );

        require(
                environment,
                "VPIC_JDBC_URL",
                EXPECTED_VPIC_URL
        );

        require(
                environment,
                "VPIC_DB_USERNAME",
                EXPECTED_VPIC_USER
        );
    }

    private void require(
            Environment environment,
            String property,
            String expected
    ) {

        String actual = environment.getProperty(property);

        if (!expected.equals(actual)) {

            throw new IllegalStateException(
                    "TEST DATABASE SAFETY VIOLATION: "
                            + property
                            + " does not match the permitted "
                            + "test configuration. "
                            + "Application startup aborted."
            );
        }
    }
}