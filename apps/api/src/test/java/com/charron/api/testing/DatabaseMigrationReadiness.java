package com.charron.api.testing;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

public final class DatabaseMigrationReadiness {

    public enum Mode {

        PERSISTENT("classpath:db/persistent"),
        SANDBOX("classpath:db/sandbox");

        private final String location;

        Mode(String location) {
            this.location = location;
        }

        public String location() {
            return location;
        }
    }

    private DatabaseMigrationReadiness() {
    }

    public static void assertReady(
            JdbcTemplate jdbc,
            Mode mode
    ) {

        Objects.requireNonNull(jdbc);
        Objects.requireNonNull(mode);

        Flyway flyway = Flyway.configure()
                .dataSource(
                        Objects.requireNonNull(
                                jdbc.getDataSource()
                        )
                )
                .locations(
                        "classpath:db/migration",
                        mode.location()
                )
                .defaultSchema("public")
                .load();

        assertReady(flyway);
    }

    public static void assertReady(Flyway flyway) {

        Objects.requireNonNull(flyway);

        var info = flyway.info();

        assertNotNull(
                info.current(),
                "Database has no applied migrations."
        );

        assertEquals(
                0,
                info.pending().length,
                "Database has unapplied migrations."
        );

        var strictFlyway = Flyway.configure()
                .configuration(flyway.getConfiguration())
                .ignoreMigrationPatterns(new String[0])
                .load();

        strictFlyway.validate();
    }
}