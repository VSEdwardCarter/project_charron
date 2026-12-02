package com.charron.api.movement.web;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import com.charron.api.support.OrganizationTestFixture;
import com.charron.api.movement.application.MovementRepository;
import com.charron.api.movement.domain.Movement;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import java.time.Duration;
import java.time.Instant;

import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@ActiveProfiles({"test", "security-test"})
@
        DirtiesContext(
        classMode = DirtiesContext.ClassMode.BEFORE_CLASS
)
class OperationalResourceContentionIntegrationTest {
    private UUID organizationId;
    @Autowired
    private PasswordEncoder passwordEncoder;
    private UUID userId;
    private String csrfToken;
    private static final String TEST_PASSWORD = "Charron-Movement-Test-Only";


    @LocalServerPort
    private int port;

    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final HttpClient httpClient =
            HttpClient.newBuilder()
                    .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    private URI localUri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private String loginPageCsrf() throws Exception {
        HttpResponse<String> response = httpClient.send(
                HttpRequest.newBuilder(localUri("/login"))
                        .timeout(Duration.ofSeconds(5)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        var inputs = Pattern.compile("(?is)<input\\b[^>]*>").matcher(response.body());
        while (inputs.find()) {
            String input = inputs.group();
            if (Pattern.compile("\\bname=\"_csrf\"").matcher(input).find()) {
                var value = Pattern.compile("\\bvalue=\"([^\"]+)\"").matcher(input);
                if (value.find()) return value.group(1);
            }
        }
        throw new AssertionError("Login form did not contain a CSRF token");
    }

    private void authenticate(String email) throws Exception {
        String form = "username=" + URLEncoder.encode(email, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(TEST_PASSWORD, StandardCharsets.UTF_8)
                + "&_csrf=" + URLEncoder.encode(loginPageCsrf(), StandardCharsets.UTF_8);
        HttpResponse<String> response = httpClient.send(
                HttpRequest.newBuilder(localUri("/login"))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        assertEquals("CHARRON authentication successful.", response.body());
        // Authentication rotates the CSRF token; obtain the new token.
        csrfToken = loginPageCsrf();
    }

    private Movement movement;

    private UUID equipmentId;

    // ========================================================
    // Test fixture
    // ========================================================

    @BeforeEach
    void setUp() throws Exception {

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        organizationId = OrganizationTestFixture.create(jdbcTemplate);
        userId = UUID.randomUUID();
        String email = userId + "@example.test";

        jdbcTemplate.update("""
                INSERT INTO users (id, email, display_name, status, created_at, updated_at)
                VALUES (?, ?, 'Movement HTTP Test', 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, userId, email);
        jdbcTemplate.update("""
                INSERT INTO user_password_credentials (user_id, password_hash, created_at, updated_at)
                VALUES (?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, userId, passwordEncoder.encode(TEST_PASSWORD));
        jdbcTemplate.update("""
                INSERT INTO organization_memberships
                    (id, organization_id, user_id, role, status, joined_at, updated_at)
                VALUES (?, ?, ?, 'OWNER', 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, UUID.randomUUID(), organizationId, userId);

        authenticate(email);


        movement = Movement.plan(
                "TEST-HTTP-CONTENTION-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        equipmentId = UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment (
                            organization_id, id,
                            name,
                            category
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                        organizationId,
                        equipmentId,
                        "HTTP Contention Trailer",
                        "TRAILER"
                )
        );
    }

    // ========================================================
    // Transaction management
    // ========================================================

    private TransactionTemplate transaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        transaction.setTimeout(30);

        return transaction;
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(
                    latch.await(20, TimeUnit.SECONDS),
                    "Timed out waiting for concurrent operation"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Concurrent operation interrupted",
                    exception
            );
        }
    }

    // ========================================================
    // HTTP request helpers
    // ========================================================

    private HttpResponse<String> submitAssignment()
            throws Exception {

        return submitAssignment(
                movement.id(),
                equipmentId
        );
    }

    private HttpResponse<String> submitAssignment(
            UUID selectedMovementId,
            UUID selectedEquipmentId
    ) throws Exception {

        String body = """
                {
                    "equipmentId": "%s",
                    "role": "CARGO_CARRIER"
                }
                """.formatted(selectedEquipmentId);

        HttpRequest request =
                HttpRequest.newBuilder()
                        .header("X-CSRF-TOKEN", csrfToken)
                        .uri(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/organizations/" + organizationId + "/movements/"
                                                + selectedMovementId
                                                + "/equipment"
                                )
                        )
                        .timeout(Duration.ofSeconds(5))
                        .header(
                                "Content-Type",
                                "application/json"
                        )
                        .POST(
                                HttpRequest.BodyPublishers
                                        .ofString(body)
                        )
                        .build();

        return httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private String normalizedBody(
            HttpResponse<String> response
    ) {

        return response.body().replaceAll(
                "\\s+",
                ""
        );
    }

    // ========================================================
    // Database inspection helpers
    // ========================================================

    private long currentOperationalRevision() {

        return jdbcTemplate.queryForObject(
                """
                SELECT operational_revision
                FROM movements
                WHERE id = ?
                """,
                Long.class,
                movement.id()
        );
    }

    private long assignmentCount() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM movement_equipment_assignments
                WHERE movement_id = ?
                  AND equipment_id = ?
                """,
                Long.class,
                movement.id(),
                equipmentId
        );
    }

    private void modifyEquipment() {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE equipment
                        SET name = ?
                        WHERE id = ?
                        """,
                        "Modified HTTP Contention Trailer",
                        equipmentId
                )
        );
    }

    // ========================================================
    // Test 1: Actual PostgreSQL contention through HTTP
    // ========================================================

    @Test
    void catalogContentionReturnsRetryableHttpConflict()
            throws Exception {

        long initialRevision =
                currentOperationalRevision();

        ExecutorService executor =
                Executors.newSingleThreadExecutor();

        CountDownLatch catalogModified =
                new CountDownLatch(1);

        CountDownLatch releaseCatalog =
                new CountDownLatch(1);

        try {

            Future<?> catalog = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                modifyEquipment();

                                // V28 advisory lock is now held
                                // by the active catalog transaction.

                                catalogModified.countDown();

                                await(releaseCatalog);
                            })
            );

            await(catalogModified);

            HttpResponse<String> rejected =
                    submitAssignment();

            System.out.println(
                    "Contention HTTP status: "
                            + rejected.statusCode()
            );

            System.out.println(
                    "Contention HTTP body: "
                            + rejected.body()
            );

            assertEquals(
                    409,
                    rejected.statusCode(),
                    rejected.body()
            );

            assertTrue(
                    rejected.headers()
                            .firstValue("Content-Type")
                            .orElse("")
                            .startsWith(
                                    "application/problem+json"
                            )
            );

            String body = normalizedBody(rejected);

            assertTrue(
                    body.contains(
                            "\"code\":\"OPERATIONAL_RESOURCE_BUSY\""
                    )
            );

            assertTrue(
                    body.contains(
                            "\"retryable\":true"
                    )
            );

            assertTrue(
                    body.contains(
                            "\"status\":409"
                    )
            );

            assertTrue(
                    body.contains(
                            "\"title\":\"OperationalResourceBusy\""
                    )
            );

            // The rejected transaction must not persist
            // an assignment or increment the revision.

            assertEquals(
                    0L,
                    assignmentCount()
            );

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            assertFalse(catalog.isDone());

            // Internal database details must not be exposed.

            assertFalse(
                    rejected.body().contains("55P03")
            );

            assertFalse(
                    rejected.body().contains(
                            "pg_try_advisory_xact_lock"
                    )
            );

            assertFalse(
                    rejected.body().contains(
                            "movement_equipment_assignments"
                    )
            );

            assertFalse(
                    rejected.body().contains(
                            "org.postgresql"
                    )
            );

            assertFalse(
                    rejected.body().contains(
                            "SQLException"
                    )
            );

            // Allow the catalog transaction to commit.

            releaseCatalog.countDown();

            catalog.get(
                    30,
                    TimeUnit.SECONDS
            );

            // No movement was assigned when the
            // catalog transaction committed.

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            // Retry the original HTTP operation.

            HttpResponse<String> retried =
                    submitAssignment();

            assertEquals(
                    201,
                    retried.statusCode(),
                    retried.body()
            );

            assertTrue(
                    retried.headers()
                            .firstValue("Location")
                            .isPresent()
            );

            assertEquals(
                    1L,
                    assignmentCount()
            );

            assertEquals(
                    initialRevision + 1,
                    currentOperationalRevision()
            );

        } finally {

            releaseCatalog.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Catalog transaction worker failed to terminate"
            );
        }
    }

    // ========================================================
    // Test 2: Preserve existing duplicate assignment handling
    // ========================================================

    @Test
    void duplicateAssignmentRetainsExistingConflictContract()
            throws Exception {

        HttpResponse<String> created =
                submitAssignment();

        assertEquals(
                201,
                created.statusCode(),
                created.body()
        );

        long assignedRevision =
                currentOperationalRevision();

        HttpResponse<String> duplicate =
                submitAssignment();

        assertEquals(
                409,
                duplicate.statusCode(),
                duplicate.body()
        );

        String body = normalizedBody(duplicate);

        assertTrue(
                body.contains(
                        "\"title\":\"DuplicateEquipmentAssignment\""
                )
        );

        assertFalse(
                body.contains(
                        "OPERATIONAL_RESOURCE_BUSY"
                )
        );

        assertEquals(
                1L,
                assignmentCount()
        );

        assertEquals(
                assignedRevision,
                currentOperationalRevision()
        );
    }

    // ========================================================
    // Test 3: Preserve existing movement-not-found handling
    // ========================================================

    @Test
    void unknownMovementRetainsExistingNotFoundContract()
            throws Exception {

        UUID unknownMovementId =
                UUID.randomUUID();

        HttpResponse<String> response =
                submitAssignment(
                        unknownMovementId,
                        equipmentId
                );

        assertEquals(
                404,
                response.statusCode(),
                response.body()
        );

        assertTrue(
                normalizedBody(response).contains(
                        "\"title\":\"MovementNotFound\""
                )
        );

        assertFalse(
                response.body().contains(
                        "OPERATIONAL_RESOURCE_BUSY"
                )
        );

        assertEquals(
                0L,
                assignmentCount()
        );
    }

    // ========================================================
    // Test 4: Preserve existing equipment-not-found handling
    // ========================================================

    @Test
    void unknownEquipmentRetainsExistingNotFoundContract()
            throws Exception {

        long initialRevision =
                currentOperationalRevision();

        HttpResponse<String> response =
                submitAssignment(
                        movement.id(),
                        UUID.randomUUID()
                );

        assertEquals(
                404,
                response.statusCode(),
                response.body()
        );

        assertTrue(
                normalizedBody(response).contains(
                        "\"title\":\"EquipmentNotFound\""
                )
        );

        assertFalse(
                response.body().contains(
                        "OPERATIONAL_RESOURCE_BUSY"
                )
        );

        assertEquals(
                0L,
                assignmentCount()
        );

        assertEquals(
                initialRevision,
                currentOperationalRevision()
        );
    }
}
