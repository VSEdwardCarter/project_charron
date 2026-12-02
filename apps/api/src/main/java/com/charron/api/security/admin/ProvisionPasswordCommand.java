package com.charron.api.security.admin;

import com.charron.api.security.authentication.domain.PasswordCredential;
import com.charron.api.security.authentication.infrastructure.JdbcPasswordCredentialRepository;
import com.charron.api.security.config.PasswordEncodingConfig;
import com.charron.api.security.identity.infrastructure.JdbcUserRepository;
import com.charron.api.security.identity.domain.User;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.Console;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

public final class ProvisionPasswordCommand {

    private static final int MIN_PASSWORD_LENGTH = 15;

    private static final int MAX_PASSWORD_LENGTH = 1024;

    private ProvisionPasswordCommand() {
    }

    public static void main(String[] args) {

        int exitCode = 0;

        try {

            provision(args);

        } catch (Exception exception) {

            System.err.println(
                    "Password provisioning failed."
            );

            System.err.println(
                    "Exception type: "
                            + exception.getClass().getName()
            );

            if (exception instanceof IllegalStateException
                    || exception instanceof IllegalArgumentException) {

                System.err.println(
                        "Reason: " + exception.getMessage()
                );
            }

            exitCode = 1;

        } finally {

            Console console = System.console();

            if (console != null) {
                console.flush();
            }

            System.err.flush();
        }

        System.exit(exitCode);
    }

    private static void provision(String[] args) {

        Console console = System.console();

        if (console == null) {

            throw new IllegalStateException(
                    "An interactive terminal is required"
            );
        }

        if (args.length != 1) {

            console.writer().println(
                    "Usage: ProvisionPasswordCommand <user-id>"
            );

            return;
        }

        UUID userId = UUID.fromString(args[0]);

        String databaseUrl =
                requiredEnvironmentVariable("CHARRON_DB_URL");

        String databaseUser =
                requiredEnvironmentVariable("CHARRON_DB_USER");

        String databasePassword =
                requiredEnvironmentVariable("CHARRON_DB_PASSWORD");

        // Restrict this initial administrative command
        // to our local development database.

        if (!databaseUrl.equals(
                "jdbc:postgresql://localhost:5433/charron_dev"
        ) && !databaseUrl.equals(
                "jdbc:postgresql://127.0.0.1:5433/charron_dev"
        )) {

            throw new IllegalStateException(
                    "Only the local development database is supported"
            );
        }

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource();

        dataSource.setUrl(databaseUrl);

        dataSource.setUsername(databaseUser);

        dataSource.setPassword(databasePassword);

        JdbcTemplate jdbcTemplate =
                new JdbcTemplate(dataSource);

        JdbcUserRepository userRepository =
                new JdbcUserRepository(jdbcTemplate);

        JdbcPasswordCredentialRepository credentialRepository =
                new JdbcPasswordCredentialRepository(jdbcTemplate);

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Internal user does not exist"
                        )
                );

        if (!user.isActive()) {

            console.writer().println(
                    "Password provisioning requires an active user."
            );

            return;
        }

        if (credentialRepository.findByUserId(userId)
                .isPresent()) {

            throw new IllegalStateException(
                    "Native password credentials already exist"
            );
        }

        console.writer().println(
                "===== CHARRON PASSWORD PROVISIONING ====="
        );

        console.writer().println(
                "Database: charron_dev"
        );

        console.writer().println(
                "User ID: " + user.id()
        );

        console.writer().println(
                "Display name: " + user.displayName()
        );

        char[] password = null;

        char[] confirmation = null;

        try {

            password = console.readPassword(
                    "Enter new CHARRON password: "
            );

            if (password == null) {
                return;
            }

            if (password.length < MIN_PASSWORD_LENGTH
                    || password.length > MAX_PASSWORD_LENGTH) {

                console.writer().println(
                        "Password must contain between "
                                + MIN_PASSWORD_LENGTH
                                + " and "
                                + MAX_PASSWORD_LENGTH
                                + " characters."
                );

                return;
            }

            confirmation = console.readPassword(
                    "Confirm new CHARRON password: "
            );

            if (confirmation == null
                    || !Arrays.equals(password, confirmation)) {

                console.writer().println(
                        "Passwords do not match."
                );

                return;
            }

            PasswordEncoder passwordEncoder =
                    new PasswordEncodingConfig()
                            .passwordEncoder();

            String passwordHash =
                    passwordEncoder.encode(
                            java.nio.CharBuffer.wrap(password)
                    );

            Instant now = Instant.now();

            credentialRepository.insert(
                    new PasswordCredential(
                            userId,
                            passwordHash,
                            now,
                            now
                    )
            );

            console.writer().println(
                    "Native password credentials created successfully."
            );

        } finally {

            if (password != null) {
                Arrays.fill(password, '\0');
            }

            if (confirmation != null) {
                Arrays.fill(confirmation, '\0');
            }
        }
    }

    private static String requiredEnvironmentVariable(
            String name
    ) {

        String value = System.getenv(name);

        if (value == null || value.isBlank()) {

            throw new IllegalStateException(
                    "Required environment variable is missing: "
                            + name
            );
        }

        return value;
    }

}