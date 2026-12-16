package com.charron.api.movement.web;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import java.net.CookieManager;
import java.net.CookiePolicy;
import com.charron.api.support.OrganizationTestFixture;
import com.charron.api.support.AuthenticatedHttpTestFixture;
import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.loading.application.LoadingPlanCargoService;
import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;

import com.charron.api.movement.application.*;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementManifest;
import com.charron.api.movement.domain.MovementStatus;
import com.charron.api.movement.domain.MovementEquipmentRole;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@ActiveProfiles({"test", "security-test"})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.BEFORE_CLASS
)
class MovementDispatchAuthorizationHttpIntegrationTest {
    private UUID organizationId;
    @Autowired
    private PasswordEncoder passwordEncoder;
    private UUID userId;
    private String csrfToken;

    private AuthenticatedHttpTestFixture authenticationFixture;
    private static final String TEST_PASSWORD = "Charron-Movement-Test-Only";


    @LocalServerPort
    private int port;

    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementManifestService manifestService;

    @Autowired
    private ManifestLifecycleService lifecycleService;

    @Autowired
    private MovementQualityVerificationService verificationService;

    @Autowired
    private MovementEquipmentAssignmentService assignmentService;

    @Autowired
    private LoadingPlanService loadingPlanService;

    @Autowired
    private LoadingPlanCargoService loadingPlanCargoService;

    @Autowired
    private LoadingPlanArrangementGenerationService
            arrangementGenerationService;

    @Autowired
    private DispatchAssessmentService assessmentService;

    @Autowired
    private MovementDispatchAuthorizationRepository
            authorizationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper objectMapper;

    private final HttpClient httpClient =
            HttpClient.newBuilder()
                    .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    private URI localUri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private void authenticate(String email) throws Exception {

        authenticationFixture =
                new AuthenticatedHttpTestFixture(httpClient, port);

        csrfToken = authenticationFixture.authenticate(
                email,
                TEST_PASSWORD
        );
    }

    @AfterEach
    void tearDown() throws Exception {

        try {

            if (authenticationFixture != null
                    && authenticationFixture.isAuthenticated()) {

                authenticationFixture.logout();

                Integer activeSessions = jdbcTemplate.queryForObject(
                        """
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

                httpClient.close();

            } finally {

                try {

                    OrganizationTestFixture.deleteOperationalFixtures(
                            jdbcTemplate,
                            organizationId
                    );

                } finally {

                    OrganizationTestFixture.deleteUserFixture(
                            jdbcTemplate,
                            userId
                    );
                }
            }
        }
    }

    private Movement movement;

    private MovementManifest manifest;

    private final UUID reviewerId = UUID.randomUUID();

    private final UUID issuerId = UUID.randomUUID();

    private UUID authorizedBy;

    private static final String REMARKS =
            "HTTP dispatch authorization review";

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

        authorizedBy = userId;
        authenticate(email);


        movement = Movement.plan(
                "TEST-HTTP-DISPATCH-AUTH-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        UUID equipmentId = UUID.randomUUID();
        UUID cargoSpaceId = UUID.randomUUID();
        UUID cargoId = UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment (
                            organization_id, id, name, category
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                        organizationId,
                        equipmentId,
                        "HTTP Authorization Trailer",
                        "TRAILER"
                )
        );

        // Establish explicit baseline payload specifications.
        // Spatial feasibility alone is insufficient for a valid
        // movement loading arrangement.

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment_specifications (
                            equipment_id,
                            length_mm,
                            width_mm,
                            height_mm,
                            weight_specifications_present,
                            empty_weight_grams,
                            gross_weight_rating_grams,
                            rated_payload_capacity_grams
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        equipmentId,
                        16150L,
                        2590L,
                        4100L,
                        true,
                        6_500_000L,
                        30_000_000L,
                        20_000_000L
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
                organizationId, movement.id(),
                equipmentId,
                MovementEquipmentRole.CARGO_CARRIER
        );

        UUID loadingPlanId =
                loadingPlanService.create(
                        organizationId, movement.id(),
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
                        "HTTP Authorization Cargo",
                        25000L,
                        500L,
                        500L,
                        500L
                )
        );

        loadingPlanCargoService.addCargo(
                organizationId, loadingPlanId,
                cargoId,
                2
        );

        var arrangement =
                arrangementGenerationService.generateAndSave(
                        organizationId, loadingPlanId
                );

        assertEquals(
                "VALID",
                arrangement.status()
        );

        manifest = generateIssuedManifest();

        assertTrue(
                manifestService.assessFreshness(
                        organizationId, manifest.id()
                ).isCurrent()
        );
    }

    // ========================================================
    // Operational fixture helpers
    // ========================================================

    private MovementManifest generateIssuedManifest() {

        MovementManifest generated =
                manifestService.generateAndPersist(
                        organizationId, movement.id()
                );

        lifecycleService.review(
                organizationId, generated.id(),
                reviewerId,
                "HTTP authorization manifest review"
        );

        lifecycleService.issue(
                organizationId, generated.id(),
                issuerId,
                "HTTP authorization manifest issuance"
        );

        return generated;
    }

    private long currentOperationalRevision() {

        return movementRepository
                .findOperationalRevision(organizationId, movement.id())
                .orElseThrow();
    }

    private void completeVerification(
            MovementManifest target
    ) {

        verificationService.complete(
                organizationId, movement.id(),
                target.id(),
                reviewerId,
                currentOperationalRevision(),
                true, true, true,
                true, true, true,
                "HTTP authorization physical verification"
        );
    }

    private void prepareDispatchReadyMovement() {

        completeVerification(manifest);

        DispatchAssessment assessment =
                assessmentService.assess(organizationId, movement.id());

        assertFalse(
                assessment.hasBlockingFindings(),
                () -> "Fixture contains blockers: "
                        + assessment.findings()
        );
    }

    private long authorizationCount() {

        return authorizationRepository
                .findByMovementId(organizationId, movement.id())
                .size();
    }

    private MovementStatus currentMovementStatus() {

        return movementRepository
                .findById(organizationId, movement.id())
                .orElseThrow()
                .status();
    }

    // ========================================================
    // HTTP request helpers
    // ========================================================

    private String endpoint(UUID selectedMovementId) {

        return "http://127.0.0.1:"
                + port
                + "/api/organizations/" + organizationId + "/movements/"
                + selectedMovementId
                + "/dispatch-authorization";
    }

    private HttpResponse<String> get(
            UUID selectedMovementId,
            String suffix
    ) throws Exception {

        HttpRequest request =
                HttpRequest.newBuilder()
                        .header("X-CSRF-TOKEN", csrfToken)
                        .uri(
                                URI.create(
                                        endpoint(selectedMovementId)
                                                + suffix
                                )
                        )
                        .timeout(Duration.ofSeconds(10))
                        .header(
                                "Accept",
                                "application/json"
                        )
                        .GET()
                        .build();

        return httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> post(
            UUID selectedMovementId,
            String body
    ) throws Exception {

        HttpRequest request =
                HttpRequest.newBuilder()
                        .header("X-CSRF-TOKEN", csrfToken)
                        .uri(
                                URI.create(
                                        endpoint(selectedMovementId)
                                )
                        )
                        .timeout(Duration.ofSeconds(10))
                        .header(
                                "Content-Type",
                                "application/json"
                        )
                        .header(
                                "Accept",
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

    private String validRequest() {

        return validRequest(
                manifest.id(),
                currentOperationalRevision()
        );
    }

    private String validRequest(
            UUID expectedManifestId,
            long expectedRevision
    ) {

        return """
                {
                    "expectedManifestId": "%s",
                    "authorizedBy": "%s",
                    "expectedOperationalRevision": %d,
                    "remarks": "%s"
                }
                """.formatted(
                expectedManifestId,
                authorizedBy,
                expectedRevision,
                REMARKS
        );
    }

    private HttpResponse<String> submitAuthorization()
            throws Exception {

        return post(
                movement.id(),
                validRequest()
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

        return objectMapper.readTree(
                response.body()
        );
    }

    private void assertConflict(
            HttpResponse<String> response,
            String expectedCode
    ) {

        JsonNode json = responseJson(
                response,
                409
        );

        assertEquals(
                expectedCode,
                json.path("code").asText()
        );

        assertFalse(
                json.path("message").asText().isBlank()
        );

        assertFalse(
                response.body().contains("org.postgresql")
        );

        assertFalse(
                response.body().contains("SQLException")
        );
    }

    private void assertBadRequest(String request)
            throws Exception {

        HttpResponse<String> response =
                post(
                        movement.id(),
                        request
                );

        assertEquals(
                400,
                response.statusCode(),
                response.body()
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 1: Eligible authorization context
    // ========================================================

    @Test
    void returnsEligibleAuthorizationContext()
            throws Exception {

        prepareDispatchReadyMovement();

        JsonNode json = responseJson(
                get(movement.id(), "/context"),
                200
        );

        assertEquals(
                movement.id().toString(),
                json.path("movementId").asText()
        );

        assertEquals(
                manifest.id().toString(),
                json.path("manifestId").asText()
        );

        assertEquals(
                currentOperationalRevision(),
                json.path("operationalRevision").asLong()
        );

        assertTrue(
                json.path("eligibleForAuthorization")
                        .isBoolean()
        );

        assertTrue(
                json.path("eligibleForAuthorization")
                        .asBoolean()
        );

        assertEquals(
                movement.id().toString(),
                json.path("assessment")
                        .path("movementId")
                        .asText()
        );

        assertTrue(
                json.path("assessment")
                        .path("findings")
                        .isArray()
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 2: Ineligible authorization context
    // ========================================================

    @Test
    void returnsIneligibleContextWithoutVerification()
            throws Exception {

        JsonNode json = responseJson(
                get(movement.id(), "/context"),
                200
        );

        assertTrue(
                json.path("eligibleForAuthorization")
                        .isBoolean()
        );

        assertFalse(
                json.path("eligibleForAuthorization")
                        .asBoolean()
        );

        JsonNode findings =
                json.path("assessment")
                        .path("findings");

        boolean qualityBlocker = false;

        for (JsonNode finding : findings) {

            if ("QUALITY_VERIFICATION_REQUIRED".equals(
                    finding.path("code").asText()
            )) {

                assertEquals(
                        "BLOCKER",
                        finding.path("severity").asText()
                );

                qualityBlocker = true;
            }
        }

        assertTrue(
                qualityBlocker,
                "Expected physical verification blocker"
        );
    }

    // ========================================================
    // Test 3: Empty authorization history
    // ========================================================

    @Test
    void returnsEmptyAuthorizationHistory()
            throws Exception {

        JsonNode json = responseJson(
                get(movement.id(), "/history"),
                200
        );

        assertTrue(json.isArray());

        assertEquals(
                0,
                json.size()
        );
    }

    // ========================================================
    // Test 4: Successful authorization through HTTP
    // ========================================================

    @Test
    void createsDispatchAuthorization()
            throws Exception {

        prepareDispatchReadyMovement();

        long originalRevision =
                currentOperationalRevision();

        JsonNode json = responseJson(
                submitAuthorization(),
                201
        );

        UUID authorizationId = UUID.fromString(
                json.path("id").asText()
        );

        assertEquals(
                movement.id().toString(),
                json.path("movementId").asText()
        );

        assertEquals(
                manifest.id().toString(),
                json.path("manifestId").asText()
        );

        assertEquals(
                authorizedBy.toString(),
                json.path("authorizedBy").asText()
        );

        assertEquals(
                originalRevision,
                json.path("operationalRevision").asLong()
        );

        assertEquals(
                REMARKS,
                json.path("remarks").asText()
        );

        assertFalse(
                json.path("authorizedAt").isMissingNode()
        );

        assertFalse(
                json.path("authorizedAt").isNull()
        );

        assertTrue(
                authorizationRepository.findById(
                        organizationId, authorizationId
                ).isPresent()
        );

        assertEquals(
                1L,
                authorizationCount()
        );

        assertEquals(
                MovementStatus.PLANNED,
                currentMovementStatus()
        );

        assertEquals(
                originalRevision,
                currentOperationalRevision()
        );
    }

    // ========================================================
    // Test 5: Retrieve persisted authorization history
    // ========================================================

    @Test
    void returnsPersistedAuthorizationHistory()
            throws Exception {

        prepareDispatchReadyMovement();

        JsonNode created = responseJson(
                submitAuthorization(),
                201
        );

        JsonNode history = responseJson(
                get(movement.id(), "/history"),
                200
        );

        assertTrue(history.isArray());

        assertEquals(
                1,
                history.size()
        );

        assertEquals(
                created,
                history.get(0)
        );
    }

    // ========================================================
    // Test 6: Missing expected manifest ID
    // ========================================================

    @Test
    void rejectsMissingExpectedManifestId()
            throws Exception {

        String request = validRequest().replace(
                "\"expectedManifestId\": \"" + manifest.id() + "\",",
                ""
        );

        assertBadRequest(request);
    }

    // ========================================================
    // Test 7: Missing authorizing individual
    // ========================================================

    @Test
    void usesAuthenticatedAuthorizerWhenIdentityIsOmitted()
            throws Exception {

        prepareDispatchReadyMovement();

        String request = validRequest().replace(
                "\"authorizedBy\": \"" + authorizedBy + "\",",
                ""
        );

        JsonNode json = responseJson(
                post(movement.id(), request),
                201
        );

        assertEquals(
                userId.toString(),
                json.path("authorizedBy").asText()
        );

        assertEquals(1L, authorizationCount());
    }

    @Test
    void preventsAuthorizerIdentitySpoofing()
            throws Exception {

        prepareDispatchReadyMovement();

        UUID spoofedIdentity = UUID.randomUUID();

        String request = validRequest().replace(
                authorizedBy.toString(),
                spoofedIdentity.toString()
        );

        JsonNode json = responseJson(
                post(movement.id(), request),
                201
        );

        assertEquals(
                userId.toString(),
                json.path("authorizedBy").asText()
        );

        assertNotEquals(
                spoofedIdentity.toString(),
                json.path("authorizedBy").asText()
        );

        assertEquals(1L, authorizationCount());
    }

    // ========================================================
    // Test 8: Missing expected operational revision
    // ========================================================

    @Test
    void rejectsMissingExpectedOperationalRevision()
            throws Exception {

        String request = validRequest().replace(
                "\"expectedOperationalRevision\": "
                        + currentOperationalRevision() + ",",
                ""
        );

        assertBadRequest(request);
    }

    // ========================================================
    // Test 9: Negative operational revision
    // ========================================================

    @Test
    void rejectsNegativeOperationalRevision()
            throws Exception {

        assertBadRequest(
                validRequest(
                        manifest.id(),
                        -1L
                )
        );
    }

    // ========================================================
    // Test 10: Unknown movement authorization
    // ========================================================

    @Test
    void returnsNotFoundForUnknownMovementAuthorization()
            throws Exception {

        JsonNode json = responseJson(
                post(
                        UUID.randomUUID(),
                        validRequest()
                ),
                404
        );

        assertEquals(
                "MOVEMENT_NOT_FOUND",
                json.path("code").asText()
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 11: Changed operational revision
    // ========================================================

    @Test
    void returnsConflictForChangedOperationalRevision()
            throws Exception {

        prepareDispatchReadyMovement();

        String reviewedRequest = validRequest();

        long originalRevision =
                currentOperationalRevision();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE movements
                        SET destination = ?
                        WHERE id = ?
                        """,
                        "Houston, TX",
                        movement.id()
                )
        );

        assertEquals(
                originalRevision + 1,
                currentOperationalRevision()
        );

        assertConflict(
                post(
                        movement.id(),
                        reviewedRequest
                ),
                "OPERATIONAL_REVISION_CHANGED"
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 12: Changed issued manifest
    // ========================================================

    @Test
    void returnsConflictForChangedIssuedManifest()
            throws Exception {

        prepareDispatchReadyMovement();

        UUID originalManifestId =
                manifest.id();

        MovementManifest replacement =
                generateIssuedManifest();

        completeVerification(replacement);

        assertNotEquals(
                originalManifestId,
                replacement.id()
        );

        assertConflict(
                post(
                        movement.id(),
                        validRequest(
                                originalManifestId,
                                currentOperationalRevision()
                        )
                ),
                "ISSUED_MANIFEST_CHANGED"
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 13: Outstanding readiness blockers
    // ========================================================

    @Test
    void returnsConflictForOutstandingReadinessBlockers()
            throws Exception {

        HttpResponse<String> response =
                submitAuthorization();

        assertConflict(
                response,
                "DISPATCH_READINESS_BLOCKED"
        );

        assertTrue(
                response.body().contains(
                        "QUALITY_VERIFICATION_REQUIRED"
                )
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 14: Movement not planned
    // ========================================================

    @Test
    void returnsConflictWhenMovementIsNotPlanned()
            throws Exception {

        prepareDispatchReadyMovement();

        // Establish the non-PLANNED fixture directly.
        // Dispatch transition enforcement is tested separately.

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE movements
                        SET status = 'DISPATCHED'
                        WHERE id = ?
                        """,
                        movement.id()
                )
        );

        assertEquals(
                MovementStatus.DISPATCHED,
                currentMovementStatus()
        );

        assertConflict(
                submitAuthorization(),
                "MOVEMENT_NOT_PLANNED"
        );

        assertEquals(
                0L,
                authorizationCount()
        );

        JsonNode context = responseJson(
                get(movement.id(), "/context"),
                200
        );

        assertTrue(
                context.path("eligibleForAuthorization")
                        .isBoolean()
        );

        assertFalse(
                context.path("eligibleForAuthorization")
                        .asBoolean()
        );
    }

    // ========================================================
    // Test 15: Unknown movement context
    // ========================================================

    @Test
    void returnsNotFoundForUnknownMovementContext()
            throws Exception {

        JsonNode json = responseJson(
                get(
                        UUID.randomUUID(),
                        "/context"
                ),
                404
        );

        assertEquals(
                "MOVEMENT_NOT_FOUND",
                json.path("code").asText()
        );
    }

    // ========================================================
    // Test 16: Unknown movement history
    // ========================================================

    @Test
    void returnsNotFoundForUnknownMovementHistory()
            throws Exception {

        JsonNode json = responseJson(
                get(
                        UUID.randomUUID(),
                        "/history"
                ),
                404
        );

        assertEquals(
                "MOVEMENT_NOT_FOUND",
                json.path("code").asText()
        );
    }

    // ========================================================
    // Test 17: Malformed JSON request
    // ========================================================

    @Test
    void rejectsMalformedAuthorizationRequest()
            throws Exception {

        assertBadRequest(
                "{invalid-json"
        );
    }

    // ========================================================
    // Test 18: No issued manifest
    // ========================================================

    @Test
    void returnsConflictWithoutIssuedManifest()
            throws Exception {

        Movement unissuedMovement = Movement.plan(
                "TEST-HTTP-AUTH-UNISSUED-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, unissuedMovement);

        MovementManifest draft =
                manifestService.generateAndPersist(
                        organizationId, unissuedMovement.id()
                );

        long revision = movementRepository
                .findOperationalRevision(
                        organizationId, unissuedMovement.id()
                )
                .orElseThrow();

        HttpResponse<String> response =
                post(
                        unissuedMovement.id(),
                        validRequest(
                                draft.id(),
                                revision
                        )
                );

        assertConflict(
                response,
                "MANIFEST_NOT_ISSUED"
        );

        assertTrue(
                authorizationRepository
                        .findByMovementId(
                                organizationId, unissuedMovement.id()
                        )
                        .isEmpty()
        );
    }
}
