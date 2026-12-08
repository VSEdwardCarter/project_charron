package com.charron.api.movement.web;

import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test",
        "concurrency-test"
})
class RuntimeConcurrencyManifestHttpIntegrationTest {

    private static final String TEST_PASSWORD =
            "Charron-Manifest-HTTP-Test-Only";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JsonMapper objectMapper;

    private JdbcTemplate adminJdbcTemplate;

    private UUID organizationId;
    private UUID otherOrganizationId;
    private UUID userId;
    private UUID movementId;
    private UUID otherMovementId;

    private String csrfToken;

    private HttpClient httpClient;

    // ========================================================
    // Fixture setup
    // ========================================================

    @BeforeEach
    void setUp() throws Exception {

        assertEquals(
                "charron_test_concurrency",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test_runtime",
                jdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        DriverManagerDataSource adminDataSource =
                new DriverManagerDataSource();

        adminDataSource.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/"
                        + "charron_test_concurrency"
        );

        adminDataSource.setUsername("charron_test");
        adminDataSource.setPassword("charron_test_only");

        adminJdbcTemplate =
                new JdbcTemplate(adminDataSource);

        assertEquals(
                "charron_test_concurrency",
                adminJdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test",
                adminJdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        organizationId =
                OrganizationTestFixture.create(adminJdbcTemplate);

        otherOrganizationId =
                OrganizationTestFixture.create(adminJdbcTemplate);

        userId = UUID.randomUUID();

        String email = userId + "@example.test";

        adminJdbcTemplate.update("""
                INSERT INTO users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, 'Manifest HTTP Test',
                    'ACTIVE',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                userId,
                email
        );

        adminJdbcTemplate.update("""
                INSERT INTO user_password_credentials (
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
                passwordEncoder.encode(TEST_PASSWORD)
        );

        adminJdbcTemplate.update("""
                INSERT INTO organization_memberships (
                    id,
                    organization_id,
                    user_id,
                    role,
                    status,
                    joined_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?,
                    'OWNER',
                    'ACTIVE',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                UUID.randomUUID(),
                organizationId,
                userId
        );

        movementId = createMovement(organizationId);

        otherMovementId =
                createMovement(otherOrganizationId);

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

    private UUID createMovement(UUID ownerOrganizationId) {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                adminJdbcTemplate.update("""
                        INSERT INTO movements (
                            id,
                            organization_id,
                            reference,
                            origin,
                            destination,
                            planned_departure,
                            planned_arrival,
                            status,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?,
                            'Denver, CO',
                            'Dallas, TX',
                            CURRENT_TIMESTAMP + INTERVAL '1 day',
                            CURRENT_TIMESTAMP + INTERVAL '2 days',
                            'PLANNED',
                            CURRENT_TIMESTAMP,
                            CURRENT_TIMESTAMP
                        )
                        """,
                        id,
                        ownerOrganizationId,
                        "TEST-HTTP-MANIFEST-" + id
                )
        );

        return id;
    }

    // ========================================================
    // Successful HTTP lifecycle
    // ========================================================

    @Test
    void generatesReviewsAndIssuesManifestThroughHttp()
            throws Exception {

        UUID manifestId = generateManifest();

        JsonNode draft = lifecycle(manifestId);

        assertEquals(
                "DRAFT",
                draft.path("status").asText()
        );

        assertEquals(
                0,
                draft.path("events").size()
        );

        JsonNode reviewed = responseJson(
                post(
                        manifestEndpoint(manifestId) + "/review",
                        """
                        {"remarks":"HTTP manifest review"}
                        """
                ),
                200
        );

        assertEquals(
                "REVIEWED",
                reviewed.path("status").asText()
        );

        assertEquals(
                1,
                reviewed.path("events").size()
        );

        assertEvent(
                reviewed.path("events").get(0),
                "DRAFT",
                "REVIEWED"
        );

        // A separate HTTP request verifies committed state.

        assertEquals(
                "REVIEWED",
                lifecycle(manifestId)
                        .path("status").asText()
        );

        JsonNode issued = responseJson(
                post(
                        manifestEndpoint(manifestId) + "/issue",
                        """
                        {"remarks":"HTTP manifest issuance"}
                        """
                ),
                200
        );

        assertEquals(
                "ISSUED",
                issued.path("status").asText()
        );

        assertEquals(
                2,
                issued.path("events").size()
        );

        assertEvent(
                issued.path("events").get(1),
                "REVIEWED",
                "ISSUED"
        );

        JsonNode persisted = lifecycle(manifestId);

        assertEquals(
                "ISSUED",
                persisted.path("status").asText()
        );

        assertEquals(
                issued.path("events"),
                persisted.path("events")
        );

        assertEquals(
                2,
                eventCount(manifestId)
        );
    }

    // ========================================================
    // Authenticated actor attribution
    // ========================================================

    @Test
    void ignoresSpoofedActorIdentity()
            throws Exception {

        UUID manifestId = generateManifest();

        UUID spoofedActor = UUID.randomUUID();

        String request = """
                {
                    "actorId": "%s",
                    "remarks": "Actor attribution test"
                }
                """.formatted(spoofedActor);

        JsonNode reviewed = responseJson(
                post(
                        manifestEndpoint(manifestId) + "/review",
                        request
                ),
                200
        );

        assertEvent(
                reviewed.path("events").get(0),
                "DRAFT",
                "REVIEWED"
        );

        JsonNode issued = responseJson(
                post(
                        manifestEndpoint(manifestId) + "/issue",
                        request
                ),
                200
        );

        assertEvent(
                issued.path("events").get(1),
                "REVIEWED",
                "ISSUED"
        );

        assertEquals(
                2,
                adminJdbcTemplate.queryForObject("""
                        SELECT COUNT(*)
                        FROM manifest_lifecycle_events
                        WHERE manifest_id = ?
                          AND organization_id = ?
                          AND actor_id = ?
                        """,
                        Integer.class,
                        manifestId,
                        organizationId,
                        userId
                )
        );
    }

    // ========================================================
    // Lifecycle conflict handling
    // ========================================================

    @Test
    void rejectsIssuanceBeforeReview()
            throws Exception {

        UUID manifestId = generateManifest();

        JsonNode conflict = responseJson(
                post(
                        manifestEndpoint(manifestId) + "/issue",
                        """
                        {"remarks":"Invalid issuance"}
                        """
                ),
                409
        );

        assertEquals(
                "MANIFEST_LIFECYCLE_CONFLICT",
                conflict.path("code").asText()
        );

        assertEquals(
                "DRAFT",
                lifecycle(manifestId)
                        .path("status").asText()
        );

        assertEquals(
                0,
                eventCount(manifestId)
        );
    }

    @Test
    void rejectsDuplicateReview()
            throws Exception {

        UUID manifestId = generateManifest();

        responseJson(
                post(
                        manifestEndpoint(manifestId) + "/review",
                        "{}"
                ),
                200
        );

        JsonNode conflict = responseJson(
                post(
                        manifestEndpoint(manifestId) + "/review",
                        "{}"
                ),
                409
        );

        assertEquals(
                "MANIFEST_LIFECYCLE_CONFLICT",
                conflict.path("code").asText()
        );

        assertEquals(
                "REVIEWED",
                lifecycle(manifestId)
                        .path("status").asText()
        );

        assertEquals(
                1,
                eventCount(manifestId)
        );
    }

    // ========================================================
    // Tenant isolation
    // ========================================================

    @Test
    void rejectsManifestGenerationForUnauthorizedOrganization()
            throws Exception {

        HttpResponse<String> response = post(
                endpoint(
                        otherOrganizationId,
                        otherMovementId
                ),
                null
        );

        assertEquals(
                403,
                response.statusCode(),
                response.body()
        );

        assertNoForeignManifests();
    }

    @Test
    void rejectsForeignMovementWithinAuthorizedOrganization()
            throws Exception {

        HttpResponse<String> response = post(
                endpoint(
                        organizationId,
                        otherMovementId
                ),
                null
        );

        assertEquals(
                404,
                response.statusCode(),
                response.body()
        );

        assertNoForeignManifests();
    }

    @Test
    void rejectsLifecycleTransitionThroughUnauthorizedOrganization()
            throws Exception {

        UUID manifestId = generateManifest();

        HttpResponse<String> response = post(
                endpoint(
                        otherOrganizationId,
                        movementId
                ) + "/" + manifestId + "/review",
                "{}"
        );

        assertEquals(
                403,
                response.statusCode(),
                response.body()
        );

        assertEquals(
                "DRAFT",
                lifecycle(manifestId)
                        .path("status").asText()
        );

        assertEquals(
                0,
                eventCount(manifestId)
        );
    }

    // ========================================================
    // Manifest helpers
    // ========================================================

    private UUID generateManifest() throws Exception {

        JsonNode generated = responseJson(
                post(
                        endpoint(
                                organizationId,
                                movementId
                        ),
                        null
                ),
                201
        );

        assertEquals(
                movementId.toString(),
                generated.path("movementId").asText()
        );

        assertEquals(
                1,
                generated.path("version").asInt()
        );

        return UUID.fromString(
                generated.path("id").asText()
        );
    }

    private JsonNode lifecycle(UUID manifestId)
            throws Exception {

        return responseJson(
                get(
                        manifestEndpoint(manifestId)
                                + "/lifecycle"
                ),
                200
        );
    }

    private void assertEvent(
            JsonNode event,
            String previousStatus,
            String newStatus
    ) {

        assertEquals(
                previousStatus,
                event.path("previousStatus").asText()
        );

        assertEquals(
                newStatus,
                event.path("newStatus").asText()
        );

        assertEquals(
                userId.toString(),
                event.path("actorId").asText()
        );
    }

    private int eventCount(UUID manifestId) {

        return adminJdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM manifest_lifecycle_events
                WHERE manifest_id = ?
                  AND organization_id = ?
                """,
                Integer.class,
                manifestId,
                organizationId
        );
    }

    private void assertNoForeignManifests() {

        assertEquals(
                0,
                adminJdbcTemplate.queryForObject("""
                        SELECT COUNT(*)
                        FROM movement_manifests
                        WHERE movement_id = ?
                        """,
                        Integer.class,
                        otherMovementId
                )
        );
    }

    // ========================================================
    // Authentication and CSRF
    // ========================================================

    private URI localUri(String path) {

        return URI.create(
                "http://127.0.0.1:" + port + path
        );
    }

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

        var inputs = Pattern
                .compile("(?is)<input\\b[^>]*>")
                .matcher(response.body());

        while (inputs.find()) {

            String input = inputs.group();

            if (Pattern.compile("\\bname=\"_csrf\"")
                    .matcher(input).find()) {

                var value = Pattern
                        .compile("\\bvalue=\"([^\"]+)\"")
                        .matcher(input);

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
                "username=" + encode(email)
                        + "&password=" + encode(TEST_PASSWORD)
                        + "&_csrf=" + encode(loginPageCsrf());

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

        csrfToken = loginPageCsrf();
    }

    private String encode(String value) {

        return URLEncoder.encode(
                value,
                StandardCharsets.UTF_8
        );
    }

    // ========================================================
    // HTTP helpers
    // ========================================================

    private String endpoint(
            UUID selectedOrganizationId,
            UUID selectedMovementId
    ) {

        return "/api/organizations/"
                + selectedOrganizationId
                + "/movements/"
                + selectedMovementId
                + "/manifests";
    }

    private String manifestEndpoint(UUID manifestId) {

        return endpoint(
                organizationId,
                movementId
        ) + "/" + manifestId;
    }

    private HttpResponse<String> get(String path)
            throws Exception {

        return httpClient.send(
                HttpRequest.newBuilder(localUri(path))
                        .timeout(Duration.ofSeconds(10))
                        .header("Accept", "application/json")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> post(
            String path,
            String body
    ) throws Exception {

        HttpRequest.Builder builder =
                HttpRequest.newBuilder(localUri(path))
                        .timeout(Duration.ofSeconds(10))
                        .header("Accept", "application/json")
                        .header("X-CSRF-TOKEN", csrfToken);

        if (body == null) {

            builder.POST(
                    HttpRequest.BodyPublishers.noBody()
            );

        } else {

            builder.header(
                    "Content-Type",
                    "application/json"
            );

            builder.POST(
                    HttpRequest.BodyPublishers.ofString(body)
            );
        }

        return httpClient.send(
                builder.build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private JsonNode responseJson(
            HttpResponse<String> response,
            int expectedStatus
    ) {

        assertEquals(
                expectedStatus,
                response.statusCode(),
                response.body()
        );

        return objectMapper.readTree(response.body());
    }
}