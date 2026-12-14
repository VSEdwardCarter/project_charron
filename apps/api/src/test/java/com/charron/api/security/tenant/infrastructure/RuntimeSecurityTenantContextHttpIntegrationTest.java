package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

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
import java.util.concurrent.*;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test"
})
@Import(
        RuntimeSecurityTenantContextHttpIntegrationTest
                .ProbeConfiguration.class
)
class RuntimeSecurityTenantContextHttpIntegrationTest {

    private static final String TEST_PASSWORD =
            "Charron-Tenant-Context-Test-Only";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate runtimeJdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ContextProbeController probeController;

    private JdbcTemplate jdbcTemplate;

    private UUID organizationA;
    private UUID organizationB;
    private UUID unauthorizedOrganization;

    private UUID userId;

    private UUID membershipA;
    private UUID membershipB;

    private HttpClient httpClient;

    private boolean authenticated;

    // ========================================================
    // Fixture lifecycle
    // ========================================================

    @BeforeEach
    void setUp() throws Exception {

        assertEquals(
                "charron_test",
                runtimeJdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test_runtime",
                runtimeJdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        DriverManagerDataSource fixtureDataSource =
                new DriverManagerDataSource();

        fixtureDataSource.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/charron_test"
        );

        fixtureDataSource.setUsername(
                "charron_test"
        );

        fixtureDataSource.setPassword(
                "charron_test_only"
        );

        jdbcTemplate = new JdbcTemplate(
                fixtureDataSource
        );

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        organizationA =
                OrganizationTestFixture.create(jdbcTemplate);

        organizationB =
                OrganizationTestFixture.create(jdbcTemplate);

        unauthorizedOrganization =
                OrganizationTestFixture.create(jdbcTemplate);

        userId = UUID.randomUUID();

        String email = userId + "@example.test";

        jdbcTemplate.update("""
                INSERT INTO users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, 'Tenant Context Test',
                        'ACTIVE',
                        CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP)
                """,
                userId,
                email
        );

        jdbcTemplate.update("""
                INSERT INTO user_password_credentials (
                    user_id,
                    password_hash,
                    created_at,
                    updated_at
                )
                VALUES (?, ?,
                        CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP)
                """,
                userId,
                passwordEncoder.encode(TEST_PASSWORD)
        );

        membershipA = createMembership(
                organizationA,
                "OWNER"
        );

        membershipB = createMembership(
                organizationB,
                "VIEWER"
        );

        httpClient = HttpClient.newBuilder()
                .cookieHandler(
                        new CookieManager(
                                null,
                                CookiePolicy.ACCEPT_ALL
                        )
                )
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        authenticate(email);
    }

    @AfterEach
    void tearDown() throws Exception {

        probeController.disableConcurrencyBarrier();

        try {

            if (httpClient != null && authenticated) {
                logout();
            }

        } finally {

            try {

                if (httpClient != null) {
                    httpClient.close();
                }

            } finally {

                authenticated = false;
                cleanupFixtures();
            }
        }
    }

    private void cleanupFixtures() {

        if (jdbcTemplate == null) {
            return;
        }

        OrganizationTestFixture.deleteUserFixture(
                jdbcTemplate,
                userId
        );

        OrganizationTestFixture.deleteOperationalFixtures(
                jdbcTemplate,
                organizationA
        );

        OrganizationTestFixture.deleteOperationalFixtures(
                jdbcTemplate,
                organizationB
        );

        OrganizationTestFixture.deleteOperationalFixtures(
                jdbcTemplate,
                unauthorizedOrganization
        );
    }

    // ========================================================
    // End-to-end tenant context validation
    // ========================================================

    @Test
    void establishesCorrectContextDuringHttpRequest()
            throws Exception {

        assertContext(
                requestContext(organizationA),
                organizationA,
                OrganizationRole.OWNER
        );

        assertContext(
                requestContext(organizationB),
                organizationB,
                OrganizationRole.VIEWER
        );
    }

    @Test
    void concurrentRequestsMaintainIndependentContexts()
            throws Exception {

        probeController.enableConcurrencyBarrier();

        try (var executor =
                     Executors.newFixedThreadPool(2)) {

            Future<HttpResponse<String>> requestA =
                    executor.submit(() ->
                            requestContext(organizationA)
                    );

            Future<HttpResponse<String>> requestB =
                    executor.submit(() ->
                            requestContext(organizationB)
                    );

            assertContext(
                    requestA.get(15, TimeUnit.SECONDS),
                    organizationA,
                    OrganizationRole.OWNER
            );

            assertContext(
                    requestB.get(15, TimeUnit.SECONDS),
                    organizationB,
                    OrganizationRole.VIEWER
            );

        } finally {

            probeController.disableConcurrencyBarrier();
        }
    }

    @Test
    void rejectedRequestDoesNotContaminateSubsequentContext()
            throws Exception {

        assertContext(
                requestContext(organizationA),
                organizationA,
                OrganizationRole.OWNER
        );

        HttpResponse<String> rejected =
                requestContext(unauthorizedOrganization);

        assertEquals(
                403,
                rejected.statusCode()
        );

        assertContext(
                requestContext(organizationB),
                organizationB,
                OrganizationRole.VIEWER
        );
    }

    @Test
    void membershipRevocationPreventsContextEstablishment()
            throws Exception {

        assertContext(
                requestContext(organizationA),
                organizationA,
                OrganizationRole.OWNER
        );

        jdbcTemplate.update("""
                DELETE FROM organization_memberships
                WHERE organization_id = ?
                  AND user_id = ?
                """,
                organizationA,
                userId
        );

        assertEquals(
                403,
                requestContext(organizationA).statusCode()
        );

        assertContext(
                requestContext(organizationB),
                organizationB,
                OrganizationRole.VIEWER
        );
    }

    // ========================================================
    // Membership fixtures
    // ========================================================

    private UUID createMembership(
            UUID organizationId,
            String role
    ) {

        UUID membershipId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO organization_memberships (
                    id,
                    organization_id,
                    user_id,
                    role,
                    status,
                    joined_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, 'ACTIVE',
                        CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP)
                """,
                membershipId,
                organizationId,
                userId,
                role
        );

        return membershipId;
    }

    // ========================================================
    // HTTP request helpers
    // ========================================================

    private URI localUri(String path) {

        return URI.create(
                "http://127.0.0.1:" + port + path
        );
    }

    private HttpResponse<String> requestContext(
            UUID organizationId
    ) throws Exception {

        return httpClient.send(
                HttpRequest.newBuilder(
                                localUri(
                                        "/api/organizations/"
                                                + organizationId
                                                + "/tenant-context-probe"
                                )
                        )
                        .timeout(Duration.ofSeconds(10))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private void assertContext(
            HttpResponse<String> response,
            UUID organizationId,
            OrganizationRole role
    ) {

        assertEquals(
                200,
                response.statusCode(),
                response.body()
        );

        UUID expectedMembership =
                organizationId.equals(organizationA)
                        ? membershipA
                        : membershipB;

        assertEquals(
                userId
                        + "|"
                        + organizationId
                        + "|"
                        + role.name()
                        + "|"
                        + expectedMembership,
                response.body()
        );
    }

    // ========================================================
    // Native authentication
    // ========================================================

    private String loginPageCsrf() throws Exception {

        HttpResponse<String> response =
                httpClient.send(
                        HttpRequest.newBuilder(
                                        localUri("/login")
                                )
                                .timeout(Duration.ofSeconds(5))
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString()
                );

        assertEquals(
                200,
                response.statusCode(),
                response.body()
        );

        var inputs = Pattern.compile(
                "(?is)<input\\b[^>]*>"
        ).matcher(response.body());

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

    private void authenticate(String email)
            throws Exception {

        String form =
                "username="
                        + URLEncoder.encode(
                        email,
                        StandardCharsets.UTF_8
                )
                        + "&password="
                        + URLEncoder.encode(
                        TEST_PASSWORD,
                        StandardCharsets.UTF_8
                )
                        + "&_csrf="
                        + URLEncoder.encode(
                        loginPageCsrf(),
                        StandardCharsets.UTF_8
                );

        HttpResponse<String> response =
                httpClient.send(
                        HttpRequest.newBuilder(
                                        localUri("/login")
                                )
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

        authenticated = true;
    }

    private void logout() throws Exception {

        String form =
                "_csrf="
                        + URLEncoder.encode(
                                loginPageCsrf(),
                                StandardCharsets.UTF_8
                        );

        HttpResponse<String> response =
                httpClient.send(
                        HttpRequest.newBuilder(
                                        localUri("/logout")
                                )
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
                302,
                response.statusCode()
        );

        assertTrue(
                response.headers()
                        .firstValue("Location")
                        .orElse("")
                        .endsWith("/login?logout")
        );

        authenticated = false;

        Integer activeSessions =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)::integer
                        FROM authentication_sessions
                        WHERE user_id = ?
                          AND invalidated_at IS NULL
                        """,
                        Integer.class,
                        userId
                );

        assertEquals(0, activeSessions);
    }

    // ========================================================
    // Test-only endpoint configuration
    // ========================================================

    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeConfiguration {

        @Bean
        ContextProbeController contextProbeController(
                JdbcTemplate jdbcTemplate
        ) {

            return new ContextProbeController(
                    jdbcTemplate
            );
        }
    }

    // ========================================================
    // HTTP-to-PostgreSQL context inspection
    // ========================================================

    @RestController
    static class ContextProbeController {

        private final JdbcTemplate jdbcTemplate;

        private volatile CyclicBarrier barrier;

        ContextProbeController(
                JdbcTemplate jdbcTemplate
        ) {

            this.jdbcTemplate = jdbcTemplate;
        }

        void enableConcurrencyBarrier() {

            barrier = new CyclicBarrier(2);
        }

        void disableConcurrencyBarrier() {

            barrier = null;
        }

        @Transactional(readOnly = true)
        @GetMapping(
                "/api/organizations/{organizationId}/tenant-context-probe"
        )
        public String inspectContext(
                @PathVariable("organizationId")
                UUID organizationId
        ) throws Exception {

            TenantContext before =
                    TenantContextHolder.requireContext();

            assertEquals(
                    organizationId,
                    before.organizationId()
            );

            assertEquals(
                    "charron_test_runtime",
                    jdbcTemplate.queryForObject(
                            "SELECT current_user",
                            String.class
                    )
            );

            assertEquals(
                    "on",
                    jdbcTemplate.queryForObject(
                            "SHOW transaction_read_only",
                            String.class
                    )
            );

            assertDatabaseContext(before);

            Integer backendPid =
                    jdbcTemplate.queryForObject(
                            "SELECT pg_backend_pid()",
                            Integer.class
                    );

            CyclicBarrier activeBarrier = barrier;

            if (activeBarrier != null) {

                activeBarrier.await(
                        5,
                        TimeUnit.SECONDS
                );
            }

            TenantContext after =
                    TenantContextHolder.requireContext();

            assertEquals(before, after);

            assertDatabaseContext(after);

            assertEquals(
                    backendPid,
                    jdbcTemplate.queryForObject(
                            "SELECT pg_backend_pid()",
                            Integer.class
                    )
            );

            return after.userId()
                    + "|"
                    + after.organizationId()
                    + "|"
                    + after.role().name()
                    + "|"
                    + after.membershipId();
        }

        private void assertDatabaseContext(
                TenantContext context
        ) {

            assertEquals(
                    context.organizationId().toString(),
                    databaseSetting(
                            "charron.organization_id"
                    )
            );

            assertEquals(
                    context.userId().toString(),
                    databaseSetting(
                            "charron.user_id"
                    )
            );

            assertEquals(
                    context.membershipId().toString(),
                    databaseSetting(
                            "charron.membership_id"
                    )
            );
        }

        private String databaseSetting(String name) {

            return jdbcTemplate.queryForObject(
                    """
                    SELECT NULLIF(
                        current_setting(?, true),
                        ''
                    )
                    """,
                    String.class,
                    name
            );
        }
    }
}