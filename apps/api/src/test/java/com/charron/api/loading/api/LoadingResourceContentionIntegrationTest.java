package com.charron.api.loading.api;

import com.charron.api.loading.application.LoadingPlanService;

import com.charron.api.movement.application.MovementRepository;
import com.charron.api.movement.application.MovementEquipmentAssignmentService;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementEquipmentRole;

import com.charron.api.support.OrganizationTestFixture;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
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
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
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
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.BEFORE_CLASS
)
class LoadingResourceContentionIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementEquipmentAssignmentService assignmentService;

    @Autowired
    private LoadingPlanService loadingPlanService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private UUID organizationId;
    private UUID userId;
    private String csrfToken;
    private static final String TEST_PASSWORD = "Charron-Contention-Test-Only";

    private final HttpClient httpClient =
            HttpClient.newBuilder()
                    .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    private Movement movement;

    private UUID equipmentId;
    private UUID cargoSpaceId;
    private UUID loadingPlanId;
    private UUID cargoId;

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
                VALUES (?, ?, 'Loading Contention Test', 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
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

        movement = Movement.plan(
                "TEST-LOADING-HTTP-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        equipmentId = UUID.randomUUID();
        cargoSpaceId = UUID.randomUUID();
        cargoId = UUID.randomUUID();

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
                        "Loading HTTP Contention Trailer",
                        "TRAILER"
                )
        );

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment_cargo_spaces (
                            id,
                            equipment_id,
                            name,
                            space_type,
                            usable_length_mm,
                            usable_width_mm,
                            usable_height_mm
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                        cargoSpaceId,
                        equipmentId,
                        "Main Cargo Space",
                        "ENCLOSED",
                        16000L,
                        2500L,
                        2700L
                )
        );

        assignmentService.assign(
                organizationId,
                movement.id(),
                equipmentId,
                MovementEquipmentRole.CARGO_CARRIER
        );

        loadingPlanId = loadingPlanService.create(
                organizationId,
                movement.id(),
                equipmentId,
                cargoSpaceId
        ).id();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO cargo (
                            organization_id, id,
                            name,
                            weight_grams,
                            length_mm,
                            width_mm,
                            height_mm
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                        organizationId,
                        cargoId,
                        "Original HTTP Catalog Cargo",
                        100000L,
                        1000L,
                        800L,
                        600L
                )
        );
        authenticate(email);
    }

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
                    "Timed out waiting for concurrent cargo operation"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Concurrent cargo operation interrupted",
                    exception
            );
        }
    }

    // ========================================================
    // HTTP request helpers
    // ========================================================

    private HttpResponse<String> submitCargoAssignment()
            throws Exception {

        return submitCargoAssignment(
                loadingPlanId,
                cargoId,
                1
        );
    }

    private HttpResponse<String> submitCargoAssignment(
            UUID selectedPlanId,
            UUID selectedCargoId,
            int quantity
    ) throws Exception {

        String body = """
                {
                    "cargoId": "%s",
                    "quantity": %d
                }
                """.formatted(
                selectedCargoId,
                quantity
        );

        HttpRequest request =
                HttpRequest.newBuilder()
                        .uri(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/organizations/"
                                                + organizationId
                                                + "/loading-plans/"
                                                + selectedPlanId
                                                + "/cargo"
                                )
                        )
                        .timeout(Duration.ofSeconds(5))
                        .header("X-CSRF-TOKEN", csrfToken)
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

    private long cargoAssignmentCount() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM loading_plan_cargo
                WHERE loading_plan_id = ?
                  AND cargo_id = ?
                """,
                Long.class,
                loadingPlanId,
                cargoId
        );
    }

    private void modifyCargo() {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE cargo
                        SET name = ?,
                            weight_grams = ?,
                            updated_at = CURRENT_TIMESTAMP
                        WHERE id = ?
                        """,
                        "Modified HTTP Catalog Cargo",
                        150000L,
                        cargoId
                )
        );
    }

    private long currentCargoWeight() {

        return jdbcTemplate.queryForObject(
                """
                SELECT weight_grams
                FROM cargo
                WHERE id = ?
                """,
                Long.class,
                cargoId
        );
    }

    // ========================================================
    // Test 1: Actual PostgreSQL cargo contention through HTTP
    // ========================================================

    @Test
    void cargoContentionReturnsRetryableHttpConflict()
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

                                modifyCargo();

                                // V28 cargo advisory lock is held
                                // until this transaction completes.

                                catalogModified.countDown();

                                await(releaseCatalog);
                            })
            );

            await(catalogModified);

            HttpResponse<String> rejected =
                    submitCargoAssignment();

            System.out.println(
                    "Cargo contention HTTP status: "
                            + rejected.statusCode()
            );

            System.out.println(
                    "Cargo contention HTTP body: "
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

            // Rejection must not persist cargo or alter
            // the movement's operational revision.

            assertEquals(
                    0L,
                    cargoAssignmentCount()
            );

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            assertFalse(catalog.isDone());

            // Verify that internal database details
            // are not exposed through the API.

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
                            "loading_plan_cargo"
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

            // Commit the catalog modification.

            releaseCatalog.countDown();

            catalog.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    initialRevision,
                    currentOperationalRevision()
            );

            assertEquals(
                    150000L,
                    currentCargoWeight()
            );

            // Retry the original cargo assignment.

            HttpResponse<String> retried =
                    submitCargoAssignment();

            assertEquals(
                    201,
                    retried.statusCode(),
                    retried.body()
            );

            assertEquals(
                    1L,
                    cargoAssignmentCount()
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
                    "Cargo catalog transaction worker "
                            + "failed to terminate"
            );
        }
    }

    // ========================================================
    // Test 2: Existing duplicate cargo assignment contract
    // ========================================================

    @Test
    void duplicateCargoAssignmentRetainsExistingConflictContract()
            throws Exception {

        HttpResponse<String> created =
                submitCargoAssignment();

        assertEquals(
                201,
                created.statusCode(),
                created.body()
        );

        long assignedRevision =
                currentOperationalRevision();

        HttpResponse<String> duplicate =
                submitCargoAssignment();

        assertEquals(
                409,
                duplicate.statusCode(),
                duplicate.body()
        );

        String body = normalizedBody(duplicate);

        assertTrue(
                body.contains(
                        "\"error\":\"Cargoisalreadyassignedtothisloadingplan\""
                )
        );

        assertFalse(
                body.contains(
                        "OPERATIONAL_RESOURCE_BUSY"
                )
        );

        assertEquals(
                1L,
                cargoAssignmentCount()
        );

        assertEquals(
                assignedRevision,
                currentOperationalRevision()
        );
    }

    // ========================================================
    // Test 3: Existing invalid quantity contract
    // ========================================================

    @Test
    void invalidCargoQuantityRetainsBadRequestContract()
            throws Exception {

        long initialRevision =
                currentOperationalRevision();

        HttpResponse<String> response =
                submitCargoAssignment(
                        loadingPlanId,
                        cargoId,
                        0
                );

        assertEquals(
                400,
                response.statusCode(),
                response.body()
        );

        assertTrue(
                normalizedBody(response).contains(
                        "\"error\":\"Cargoquantitymustbegreaterthanzero\""
                )
        );

        assertFalse(
                response.body().contains(
                        "OPERATIONAL_RESOURCE_BUSY"
                )
        );

        assertEquals(
                0L,
                cargoAssignmentCount()
        );

        assertEquals(
                initialRevision,
                currentOperationalRevision()
        );
    }

    // ========================================================
    // Test 4: Existing loading-plan-not-found contract
    // ========================================================

    @Test
    void unknownLoadingPlanRetainsNotFoundContract()
            throws Exception {

        long initialRevision =
                currentOperationalRevision();

        UUID unknownPlanId =
                UUID.randomUUID();

        HttpResponse<String> response =
                submitCargoAssignment(
                        unknownPlanId,
                        cargoId,
                        1
                );

        assertEquals(
                404,
                response.statusCode(),
                response.body()
        );

        assertTrue(
                normalizedBody(response).contains(
                        "\"error\":\"Loadingplandoesnotexist:"
                                + unknownPlanId
                                + "\""
                )
        );

        assertFalse(
                response.body().contains(
                        "OPERATIONAL_RESOURCE_BUSY"
                )
        );

        assertEquals(
                0L,
                cargoAssignmentCount()
        );

        assertEquals(
                initialRevision,
                currentOperationalRevision()
        );
    }

    // ========================================================
    // Test 5: Existing database integrity violation contract
    // ========================================================

    @Test
    void unknownCargoReturnsNotFoundBeforePersistence()
            throws Exception {

        long initialRevision =
                currentOperationalRevision();

        UUID unknownCargoId =
                UUID.randomUUID();

        HttpResponse<String> response =
                submitCargoAssignment(
                        loadingPlanId,
                        unknownCargoId,
                        1
                );

        assertEquals(
                404,
                response.statusCode(),
                response.body()
        );

        assertTrue(normalizedBody(response).contains("\"error\":"));

        assertFalse(
                response.body().contains(
                        "OPERATIONAL_RESOURCE_BUSY"
                )
        );

        Long totalAssignments =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM loading_plan_cargo
                        WHERE loading_plan_id = ?
                        """,
                        Long.class,
                        loadingPlanId
                );

        assertEquals(
                0L,
                totalAssignments
        );

        assertEquals(
                initialRevision,
                currentOperationalRevision()
        );
    }
}
