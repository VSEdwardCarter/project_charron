package com.charron.api.security.authentication.infrastructure;

import com.charron.api.ApiApplication;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.Test;

import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.servlet.context
        .ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeSecurityAuthenticationShutdownTest {

    private static final String DATABASE_URL =
            "jdbc:postgresql://127.0.0.1:5435/charron_test";

    private static final String TEST_PASSWORD =
            "Charron-Shutdown-Test-Only";

    @Test
    void gracefulShutdownInvalidatesLiveAuthentication()
            throws Exception {

        JdbcTemplate admin = administrativeJdbcTemplate();

        assertConnection(
                admin,
                "charron_test"
        );

        UUID userId = UUID.randomUUID();

        String email = userId + "@example.test";

        ConfigurableApplicationContext context = null;

        try {

            context = new SpringApplicationBuilder(
                    ApiApplication.class
            )
                    .profiles(
                            "test",
                            "restricted-runtime",
                            "security-test"
                    )
                    .registerShutdownHook(false)
                    .run(
                            "--server.port=0",
                            "--server.address=127.0.0.1",
                            "--server.shutdown=graceful",
                            "--spring.datasource.url="
                                    + DATABASE_URL,
                            "--spring.datasource.username="
                                    + "charron_test_runtime",
                            "--spring.datasource.password="
                                    + "charron_test_runtime_only",
                            "--spring.flyway.url="
                                    + DATABASE_URL,
                            "--spring.flyway.user="
                                    + "charron_test_migration",
                            "--spring.flyway.password="
                                    + "charron_test_migration_only",
                            "--charron.sandbox.datasource.enabled=false",
                            "--charron.sandbox.lifecycle.enabled=false"
                    );

            JdbcTemplate runtime =
                    context.getBean(
                            "persistentJdbcTemplate",
                            JdbcTemplate.class
                    );

            assertConnection(
                    runtime,
                    "charron_test_runtime"
            );

            createIndividual(
                    admin,
                    userId,
                    email,
                    context.getBean(PasswordEncoder.class)
            );

            var servletContext = assertInstanceOf(
                    ServletWebServerApplicationContext.class,
                    context
            );

            int port =
                    servletContext.getWebServer().getPort();

            try (HttpClient client = HttpClient.newBuilder()
                    .cookieHandler(
                            new CookieManager(
                                    null,
                                    CookiePolicy.ACCEPT_ALL
                            )
                    )
                    .connectTimeout(Duration.ofSeconds(5))
                    .build()) {

                authenticate(client, port, email);

                UUID binding = activeAuthentication(
                        admin,
                        userId
                );

                assertNotNull(binding);

                Boolean valid = runtime.queryForObject("""
                        SELECT public.validate_authentication_session(
                            ?, ?
                        )
                        """,
                        Boolean.class,
                        userId,
                        binding
                );

                assertEquals(Boolean.TRUE, valid);

                // Deliberately leave the HTTP session active.
                // Do not call the logout endpoint.

                context.close();

                assertFalse(context.isActive());

                // This connection is independent of the
                // application's closed Hikari datasource.

                assertConnection(
                        admin,
                        "charron_test"
                );

                String reason = admin.queryForObject("""
                        SELECT invalidation_reason
                        FROM public.authentication_sessions
                        WHERE id = ?
                          AND user_id = ?
                          AND invalidated_at IS NOT NULL
                        """,
                        String.class,
                        binding,
                        userId
                );

                assertEquals(
                        "ADMINISTRATIVE",
                        reason
                );

                Integer activeSessions =
                        admin.queryForObject("""
                                SELECT COUNT(*)::integer
                                FROM public.authentication_sessions
                                WHERE user_id = ?
                                  AND invalidated_at IS NULL
                                """,
                                Integer.class,
                                userId
                        );

                assertEquals(0, activeSessions);
            }

        } finally {

            try {

                if (context != null && context.isActive()) {
                    context.close();
                }

            } finally {

                OrganizationTestFixture.deleteUserFixture(
                        admin,
                        userId
                );
            }
        }
    }

    // ========================================================
    // Independent administrative database access
    // ========================================================

    private JdbcTemplate administrativeJdbcTemplate() {

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource();

        dataSource.setUrl(DATABASE_URL);

        dataSource.setUsername("charron_test");

        dataSource.setPassword("charron_test_only");

        return new JdbcTemplate(dataSource);
    }

    private void assertConnection(
            JdbcTemplate jdbcTemplate,
            String expectedUser
    ) {

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                expectedUser,
                jdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );
    }

    // ========================================================
    // Authentication fixtures
    // ========================================================

    private void createIndividual(
            JdbcTemplate admin,
            UUID userId,
            String email,
            PasswordEncoder encoder
    ) {

        assertEquals(
                1,
                admin.update("""
                        INSERT INTO public.users (
                            id,
                            email,
                            display_name,
                            status,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?,
                            'Authentication Shutdown Test',
                            'ACTIVE',
                            CURRENT_TIMESTAMP,
                            CURRENT_TIMESTAMP
                        )
                        """,
                        userId,
                        email
                )
        );

        assertEquals(
                1,
                admin.update("""
                        INSERT INTO public.user_password_credentials (
                            user_id,
                            password_hash,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?,
                            CURRENT_TIMESTAMP,
                            CURRENT_TIMESTAMP
                        )
                        """,
                        userId,
                        encoder.encode(TEST_PASSWORD)
                )
        );
    }

    private UUID activeAuthentication(
            JdbcTemplate admin,
            UUID userId
    ) {

        return admin.queryForObject("""
                SELECT id
                FROM public.authentication_sessions
                WHERE user_id = ?
                  AND invalidated_at IS NULL
                  AND expires_at > clock_timestamp()
                """,
                UUID.class,
                userId
        );
    }

    // ========================================================
    // Real HTTP authentication
    // ========================================================

    private void authenticate(
            HttpClient client,
            int port,
            String email
    ) throws Exception {

        URI loginUri = URI.create(
                "http://127.0.0.1:" + port + "/login"
        );

        HttpResponse<String> loginPage = client.send(
                HttpRequest.newBuilder(loginUri)
                        .timeout(Duration.ofSeconds(10))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );

        assertEquals(200, loginPage.statusCode());

        String form =
                "username=" + encode(email)
                        + "&password=" + encode(TEST_PASSWORD)
                        + "&_csrf=" + encode(
                        extractCsrf(loginPage.body())
                );

        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(loginUri)
                        .timeout(Duration.ofSeconds(10))
                        .header(
                                "Content-Type",
                                "application/x-www-form-urlencoded"
                        )
                        .POST(
                                HttpRequest.BodyPublishers
                                        .ofString(form)
                        )
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );

        assertEquals(
                200,
                response.statusCode(),
                response.body()
        );

        assertEquals(
                "CHARRON authentication successful.",
                response.body()
        );
    }

    private String extractCsrf(String html) {

        var inputs = Pattern.compile(
                "(?is)<input\\b[^>]*>"
        ).matcher(html);

        while (inputs.find()) {

            String input = inputs.group();

            if (Pattern.compile("\\bname=\"_csrf\"")
                    .matcher(input)
                    .find()) {

                var value = Pattern.compile(
                        "\\bvalue=\"([^\"]+)\""
                ).matcher(input);

                if (value.find()) {
                    return value.group(1);
                }
            }
        }

        throw new AssertionError(
                "Login form did not contain a CSRF token"
        );
    }

    private String encode(String value) {

        return URLEncoder.encode(
                value,
                StandardCharsets.UTF_8
        );
    }
}