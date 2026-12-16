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
import com.charron.api.movement.domain.MovementDispatchAuthorization;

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
class MovementDispatchEnforcementHttpIntegrationTest {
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
    private MovementDispatchAuthorizationService authorizationService;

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

    private final UUID authorizedBy = UUID.randomUUID();

    // ========================================================
    // Operational fixture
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


        createOperationalFixture();
    }

    private void createOperationalFixture() {

        movement = Movement.plan(
                "TEST-HTTP-ENFORCEMENT-" + UUID.randomUUID(),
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
                            organization_id, id,
                            name,
                            category
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                        organizationId,
                        equipmentId,
                        "HTTP Dispatch Enforcement Trailer",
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
                        "HTTP Dispatch Enforcement Cargo",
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
                "HTTP dispatch enforcement review"
        );

        lifecycleService.issue(
                organizationId, generated.id(),
                issuerId,
                "HTTP dispatch enforcement issuance"
        );

        return generated;
    }

    private long currentOperationalRevision() {

        return movementRepository
                .findOperationalRevision(organizationId, movement.id())
                .orElseThrow();
    }

    private Movement currentMovement() {

        return movementRepository
                .findById(organizationId, movement.id())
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
                "HTTP dispatch enforcement verification"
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

    private MovementDispatchAuthorization authorize() {

        return authorizationService.authorize(
                organizationId, movement.id(),
                manifest.id(),
                authorizedBy,
                currentOperationalRevision(),
                "HTTP dispatch enforcement authorization"
        );
    }

    private MovementDispatchAuthorization prepareAuthorizedMovement() {

        prepareDispatchReadyMovement();

        return authorize();
    }

    private long authorizationCount() {

        return authorizationRepository
                .findByMovementId(organizationId, movement.id())
                .size();
    }

    private void assertAuthorizationPreserved(
            MovementDispatchAuthorization authorization
    ) {

        assertEquals(
                authorization,
                authorizationRepository.findById(
                        organizationId, authorization.id()
                ).orElseThrow()
        );
    }

    private void assertMovementStatus(
            MovementStatus expectedStatus
    ) {

        assertEquals(
                expectedStatus,
                currentMovement().status()
        );
    }

    private void assertMovementUnchanged(
            Movement before,
            long revisionBefore
    ) {

        Movement after = currentMovement();

        assertEquals(before.status(), after.status());

        assertEquals(
                before.updatedAt(),
                after.updatedAt()
        );

        assertEquals(
                revisionBefore,
                currentOperationalRevision()
        );
    }

    private void changeDestination(String destination) {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE movements
                        SET destination = ?,
                            updated_at = CURRENT_TIMESTAMP
                        WHERE id = ?
                        """,
                        destination,
                        movement.id()
                )
        );
    }

    // ========================================================
    // HTTP request helpers
    // ========================================================

    private String endpoint(
            UUID selectedMovementId,
            String action
    ) {

        return "http://127.0.0.1:"
                + port
                + "/api/organizations/" + organizationId + "/movements/"
                + selectedMovementId
                + "/"
                + action;
    }

    private HttpRequest.Builder requestBuilder(
            UUID selectedMovementId,
            String action
    ) {

        return HttpRequest.newBuilder()
                        .header("X-CSRF-TOKEN", csrfToken)
                .uri(
                        URI.create(
                                endpoint(
                                        selectedMovementId,
                                        action
                                )
                        )
                )
                .timeout(Duration.ofSeconds(10))
                .header(
                        "Accept",
                        "application/json, application/problem+json"
                );
    }

    private HttpResponse<String> send(
            HttpRequest request
    ) throws Exception {

        return httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> postTransition(
            UUID selectedMovementId,
            String action
    ) throws Exception {

        return send(
                requestBuilder(
                        selectedMovementId,
                        action
                )
                        .POST(
                                HttpRequest.BodyPublishers.noBody()
                        )
                        .build()
        );
    }

    private HttpResponse<String> postDispatchJson(
            UUID selectedMovementId,
            String json
    ) throws Exception {

        return send(
                requestBuilder(
                        selectedMovementId,
                        "dispatch"
                )
                        .header(
                                "Content-Type",
                                "application/json"
                        )
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        json
                                )
                        )
                        .build()
        );
    }

    private HttpResponse<String> postDispatch(
            UUID selectedMovementId,
            UUID expectedAuthorizationId,
            long expectedOperationalRevision
    ) throws Exception {

        DispatchExecutionRequest request =
                new DispatchExecutionRequest(
                        expectedAuthorizationId,
                        expectedOperationalRevision
                );

        return postDispatchJson(
                selectedMovementId,
                objectMapper.writeValueAsString(request)
        );
    }

    private HttpResponse<String> dispatch(
            MovementDispatchAuthorization authorization
    ) throws Exception {

        return postDispatch(
                movement.id(),
                authorization.id(),
                authorization.operationalRevision()
        );
    }

    private HttpResponse<String> dispatch(
            UUID expectedAuthorizationId,
            long expectedOperationalRevision
    ) throws Exception {

        return postDispatch(
                movement.id(),
                expectedAuthorizationId,
                expectedOperationalRevision
        );
    }

    // ========================================================
    // HTTP response assertions
    // ========================================================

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

    private JsonNode assertProblemResponse(
            HttpResponse<String> response,
            int expectedStatus,
            String expectedTitle
    ) {

        assertEquals(
                expectedStatus,
                response.statusCode(),
                response.body()
        );

        assertTrue(
                response.headers()
                        .firstValue("Content-Type")
                        .orElse("")
                        .startsWith(
                                "application/problem+json"
                        ),
                response.body()
        );

        JsonNode json = responseJson(
                response,
                expectedStatus
        );

        assertEquals(
                expectedStatus,
                json.path("status").asInt()
        );

        assertEquals(
                expectedTitle,
                json.path("title").asText()
        );

        assertTrue(
                json.path("detail").isTextual()
        );

        assertFalse(
                json.path("detail").asText().isBlank()
        );

        assertFalse(
                response.body().contains("org.postgresql")
        );

        assertFalse(
                response.body().contains("SQLException")
        );

        return json;
    }

    private void assertAuthorizationConflict(
            HttpResponse<String> response,
            UUID selectedMovementId,
            String expectedCode
    ) {

        JsonNode json = assertProblemResponse(
                response,
                409,
                "Dispatch Authorization Conflict"
        );

        assertEquals(
                expectedCode,
                json.path("code").asText()
        );

        assertEquals(
                selectedMovementId.toString(),
                json.path("movementId").asText()
        );

        assertTrue(
                json.path("retryable").isBoolean()
        );

        assertFalse(
                json.path("retryable").asBoolean()
        );
    }

    private void assertSuccessfulTransition(
            HttpResponse<String> response,
            MovementStatus expectedStatus
    ) {

        JsonNode json = responseJson(
                response,
                200
        );

        assertEquals(
                movement.id().toString(),
                json.path("id").asText()
        );

        assertEquals(
                expectedStatus.name(),
                json.path("status").asText()
        );

        assertMovementStatus(expectedStatus);
    }

    private void assertBadRequest(
            HttpResponse<String> response
    ) {

        assertEquals(
                400,
                response.statusCode(),
                response.body()
        );

        assertFalse(
                response.body().contains("org.postgresql")
        );

        assertFalse(
                response.body().contains("SQLException")
        );
    }

    private void assertRejectedDispatchJson(
            String requestBody,
            MovementDispatchAuthorization authorization
    ) throws Exception {

        Movement before = currentMovement();

        long revisionBefore =
                currentOperationalRevision();

        long authorizationCountBefore =
                authorizationCount();

        assertBadRequest(
                postDispatchJson(
                        movement.id(),
                        requestBody
                )
        );

        assertMovementUnchanged(
                before,
                revisionBefore
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertAuthorizationPreserved(
                authorization
        );

        assertEquals(
                authorizationCountBefore,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 1: Authorized dispatch
    // ========================================================

    @Test
    void dispatchesMovementWithCurrentAuthorization()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertSuccessfulTransition(
                dispatch(authorization),
                MovementStatus.DISPATCHED
        );

        assertAuthorizationPreserved(
                authorization
        );

        assertEquals(
                1L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 2: Missing authorization record
    // ========================================================

    @Test
    void rejectsDispatchWithoutAuthorization()
            throws Exception {

        prepareDispatchReadyMovement();

        Movement before = currentMovement();

        long originalRevision =
                currentOperationalRevision();

        assertAuthorizationConflict(
                dispatch(
                        UUID.randomUUID(),
                        originalRevision
                ),
                movement.id(),
                "DISPATCH_AUTHORIZATION_NOT_FOUND"
        );

        assertMovementUnchanged(
                before,
                originalRevision
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 3: Outdated execution revision
    // ========================================================

    @Test
    void rejectsDispatchWithOutdatedAuthorization()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        changeDestination("Houston, TX");

        long modifiedRevision =
                currentOperationalRevision();

        assertTrue(
                modifiedRevision >
                        authorization.operationalRevision()
        );

        Movement before = currentMovement();

        assertAuthorizationConflict(
                dispatch(authorization),
                movement.id(),
                "OPERATIONAL_REVISION_CHANGED"
        );

        assertMovementUnchanged(
                before,
                modifiedRevision
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertAuthorizationPreserved(
                authorization
        );
    }

    // ========================================================
    // Test 4: Replacement manifest
    // ========================================================

    @Test
    void rejectsDispatchAfterManifestReplacement()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        MovementManifest replacement =
                generateIssuedManifest();

        completeVerification(replacement);

        assertFalse(
                assessmentService.assess(
                        organizationId, movement.id()
                ).hasBlockingFindings()
        );

        Movement before = currentMovement();

        long revision =
                currentOperationalRevision();

        // Use the current revision to isolate the
        // selected authorization's manifest mismatch.

        assertAuthorizationConflict(
                dispatch(
                        authorization.id(),
                        revision
                ),
                movement.id(),
                "DISPATCH_AUTHORIZATION_STALE"
        );

        assertMovementUnchanged(
                before,
                revision
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertAuthorizationPreserved(
                authorization
        );

        assertEquals(
                1L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 5: Missing issued manifest
    // ========================================================

    @Test
    void rejectsDispatchWithoutIssuedManifest()
            throws Exception {

        Movement unissued = Movement.plan(
                "TEST-HTTP-UNISSUED-DISPATCH-"
                        + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, unissued);

        manifestService.generateAndPersist(
                organizationId, unissued.id()
        );

        long revision =
                movementRepository.findOperationalRevision(
                        organizationId, unissued.id()
                ).orElseThrow();

        assertAuthorizationConflict(
                postDispatch(
                        unissued.id(),
                        UUID.randomUUID(),
                        revision
                ),
                unissued.id(),
                "MANIFEST_NOT_ISSUED"
        );

        assertEquals(
                MovementStatus.PLANNED,
                movementRepository.findById(
                        organizationId, unissued.id()
                ).orElseThrow().status()
        );

        assertTrue(
                authorizationRepository
                        .findByMovementId(organizationId, unissued.id())
                        .isEmpty()
        );
    }

    // ========================================================
    // Test 6: Unknown movement
    // ========================================================

    @Test
    void returnsNotFoundForUnknownMovement()
            throws Exception {

        UUID unknownMovementId =
                UUID.randomUUID();

        assertProblemResponse(
                postDispatch(
                        unknownMovementId,
                        UUID.randomUUID(),
                        0L
                ),
                404,
                "Movement Not Found"
        );
    }

    // ========================================================
    // Test 7: Repeated dispatch
    // ========================================================

    @Test
    void rejectsRepeatedDispatch()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        assertSuccessfulTransition(
                dispatch(authorization),
                MovementStatus.DISPATCHED
        );

        Movement before = currentMovement();

        long revisionBefore =
                currentOperationalRevision();

        assertProblemResponse(
                dispatch(authorization),
                409,
                "Invalid Movement Transition"
        );

        assertMovementUnchanged(
                before,
                revisionBefore
        );

        assertMovementStatus(
                MovementStatus.DISPATCHED
        );

        assertAuthorizationPreserved(
                authorization
        );

        assertEquals(
                1L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 8: Reverification and reauthorization
    // ========================================================

    @Test
    void permitsDispatchAfterReauthorization()
            throws Exception {

        MovementDispatchAuthorization original =
                prepareAuthorizedMovement();

        changeDestination("Houston, TX");

        changeDestination("Dallas, TX");

        completeVerification(manifest);

        assertAuthorizationConflict(
                dispatch(original),
                movement.id(),
                "OPERATIONAL_REVISION_CHANGED"
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        MovementDispatchAuthorization replacement =
                authorize();

        assertNotEquals(
                original.id(),
                replacement.id()
        );

        assertTrue(
                replacement.operationalRevision() >
                        original.operationalRevision()
        );

        assertSuccessfulTransition(
                dispatch(replacement),
                MovementStatus.DISPATCHED
        );

        assertAuthorizationPreserved(original);

        assertAuthorizationPreserved(replacement);

        assertEquals(
                2L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 9: Subsequent movement lifecycle transitions
    // ========================================================

    @Test
    void permitsNormalLifecycleAfterAuthorizedDispatch()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        assertSuccessfulTransition(
                dispatch(authorization),
                MovementStatus.DISPATCHED
        );

        assertSuccessfulTransition(
                postTransition(
                        movement.id(),
                        "start"
                ),
                MovementStatus.IN_TRANSIT
        );

        assertSuccessfulTransition(
                postTransition(
                        movement.id(),
                        "complete"
                ),
                MovementStatus.COMPLETED
        );

        assertAuthorizationPreserved(
                authorization
        );

        assertEquals(
                1L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 10: Cancellation without authorization
    // ========================================================

    @Test
    void permitsCancellationWithoutAuthorization()
            throws Exception {

        assertEquals(
                0L,
                authorizationCount()
        );

        assertSuccessfulTransition(
                postTransition(
                        movement.id(),
                        "cancel"
                ),
                MovementStatus.CANCELLED
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 11: Cancelled movement cannot be dispatched
    // ========================================================

    @Test
    void rejectsDispatchOfCancelledMovement()
            throws Exception {

        assertSuccessfulTransition(
                postTransition(
                        movement.id(),
                        "cancel"
                ),
                MovementStatus.CANCELLED
        );

        Movement before = currentMovement();

        long revision =
                currentOperationalRevision();

        assertProblemResponse(
                dispatch(
                        UUID.randomUUID(),
                        revision
                ),
                409,
                "Invalid Movement Transition"
        );

        assertMovementUnchanged(
                before,
                revision
        );

        assertMovementStatus(
                MovementStatus.CANCELLED
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 12: Missing physical verification
    // ========================================================

    @Test
    void rejectsDispatchWithoutPhysicalVerification()
            throws Exception {

        assertTrue(
                assessmentService.assess(organizationId, movement.id())
                        .findings()
                        .stream()
                        .anyMatch(finding ->
                                finding.code().equals(
                                        "QUALITY_VERIFICATION_REQUIRED"
                                )
                        )
        );

        Movement before = currentMovement();

        long revision =
                currentOperationalRevision();

        assertAuthorizationConflict(
                dispatch(
                        UUID.randomUUID(),
                        revision
                ),
                movement.id(),
                "DISPATCH_AUTHORIZATION_NOT_FOUND"
        );

        assertMovementUnchanged(
                before,
                revision
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 13: Missing request body
    // ========================================================

    @Test
    void rejectsDispatchWithoutRequestBody()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        Movement before = currentMovement();

        long revision =
                currentOperationalRevision();

        assertBadRequest(
                postTransition(
                        movement.id(),
                        "dispatch"
                )
        );

        assertMovementUnchanged(
                before,
                revision
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertAuthorizationPreserved(
                authorization
        );

        assertEquals(
                1L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 14: Empty JSON object
    // ========================================================

    @Test
    void rejectsEmptyDispatchRequest()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        assertRejectedDispatchJson(
                "{}",
                authorization
        );
    }

    // ========================================================
    // Test 15: Missing authorization identifier
    // ========================================================

    @Test
    void rejectsRequestWithoutAuthorizationIdentifier()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        String json = """
                {
                    "expectedOperationalRevision": %d
                }
                """.formatted(
                authorization.operationalRevision()
        );

        assertRejectedDispatchJson(
                json,
                authorization
        );
    }

    // ========================================================
    // Test 16: Missing operational revision
    // ========================================================

    @Test
    void rejectsRequestWithoutOperationalRevision()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        String json = """
                {
                    "expectedAuthorizationId": "%s"
                }
                """.formatted(
                authorization.id()
        );

        assertRejectedDispatchJson(
                json,
                authorization
        );
    }

    // ========================================================
    // Test 17: Negative operational revision
    // ========================================================

    @Test
    void rejectsNegativeOperationalRevision()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        String json = """
                {
                    "expectedAuthorizationId": "%s",
                    "expectedOperationalRevision": -1
                }
                """.formatted(
                authorization.id()
        );

        assertRejectedDispatchJson(
                json,
                authorization
        );
    }

    // ========================================================
    // Test 18: Malformed authorization UUID
    // ========================================================

    @Test
    void rejectsMalformedAuthorizationIdentifier()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        String json = """
                {
                    "expectedAuthorizationId": "not-a-uuid",
                    "expectedOperationalRevision": %d
                }
                """.formatted(
                authorization.operationalRevision()
        );

        assertRejectedDispatchJson(
                json,
                authorization
        );
    }

    // ========================================================
    // Test 19: Malformed JSON
    // ========================================================

    @Test
    void rejectsMalformedDispatchJson()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        assertRejectedDispatchJson(
                "{\"expectedAuthorizationId\":",
                authorization
        );
    }

    // ========================================================
    // Test 20: Cross-movement authorization rejection
    // ========================================================

    @Test
    void rejectsAuthorizationBelongingToAnotherMovement()
            throws Exception {

        prepareDispatchReadyMovement();

        Movement originalMovement = movement;

        MovementManifest originalManifest = manifest;

        MovementDispatchAuthorization foreignAuthorization;

        try {

            createOperationalFixture();

            foreignAuthorization =
                    prepareAuthorizedMovement();

            assertNotEquals(
                    originalMovement.id(),
                    foreignAuthorization.movementId()
            );

        } finally {

            movement = originalMovement;

            manifest = originalManifest;
        }

        Movement before = currentMovement();

        long revision =
                currentOperationalRevision();

        assertAuthorizationConflict(
                dispatch(
                        foreignAuthorization.id(),
                        revision
                ),
                movement.id(),
                "DISPATCH_AUTHORIZATION_NOT_FOUND"
        );

        assertMovementUnchanged(
                before,
                revision
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertEquals(
                0L,
                authorizationCount()
        );

        assertAuthorizationPreserved(
                foreignAuthorization
        );

        assertEquals(
                MovementStatus.PLANNED,
                movementRepository.findById(
                        organizationId, foreignAuthorization.movementId()
                ).orElseThrow().status()
        );
    }

    // ========================================================
    // Test 21: Replay of an outdated request
    // ========================================================

    @Test
    void rejectsOriginalExecutionRequestAfterReauthorization()
            throws Exception {

        MovementDispatchAuthorization original =
                prepareAuthorizedMovement();

        changeDestination("Houston, TX");

        changeDestination("Dallas, TX");

        completeVerification(manifest);

        MovementDispatchAuthorization replacement =
                authorize();

        assertNotEquals(
                original.id(),
                replacement.id()
        );

        assertTrue(
                replacement.operationalRevision() >
                        original.operationalRevision()
        );

        Movement before = currentMovement();

        long revision =
                currentOperationalRevision();

        assertAuthorizationConflict(
                dispatch(original),
                movement.id(),
                "OPERATIONAL_REVISION_CHANGED"
        );

        assertMovementUnchanged(
                before,
                revision
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertAuthorizationPreserved(original);

        assertAuthorizationPreserved(replacement);

        assertSuccessfulTransition(
                dispatch(replacement),
                MovementStatus.DISPATCHED
        );
    }

    // ========================================================
    // Test 22: Select an earlier valid authorization
    // ========================================================

    @Test
    void permitsExplicitSelectionAmongCurrentAuthorizations()
            throws Exception {

        MovementDispatchAuthorization original =
                prepareAuthorizedMovement();

        MovementDispatchAuthorization additional =
                authorize();

        assertNotEquals(
                original.id(),
                additional.id()
        );

        assertEquals(
                original.manifestId(),
                additional.manifestId()
        );

        assertEquals(
                original.operationalRevision(),
                additional.operationalRevision()
        );

        assertSuccessfulTransition(
                dispatch(original),
                MovementStatus.DISPATCHED
        );

        assertAuthorizationPreserved(original);

        assertAuthorizationPreserved(additional);

        assertEquals(
                2L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 23: Old authorization with current request revision
    // ========================================================

    @Test
    void rejectsStaleAuthorizationWithUpdatedRequestRevision()
            throws Exception {

        MovementDispatchAuthorization original =
                prepareAuthorizedMovement();

        changeDestination("Houston, TX");

        changeDestination("Dallas, TX");

        completeVerification(manifest);

        MovementDispatchAuthorization replacement =
                authorize();

        Movement before = currentMovement();

        long revision =
                currentOperationalRevision();

        assertAuthorizationConflict(
                dispatch(
                        original.id(),
                        replacement.operationalRevision()
                ),
                movement.id(),
                "DISPATCH_AUTHORIZATION_STALE"
        );

        assertMovementUnchanged(
                before,
                revision
        );

        assertMovementStatus(
                MovementStatus.PLANNED
        );

        assertAuthorizationPreserved(original);

        assertAuthorizationPreserved(replacement);

        assertEquals(
                2L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 24: Explicit null JSON request
    // ========================================================

    @Test
    void rejectsNullDispatchRequest()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        assertRejectedDispatchJson(
                "null",
                authorization
        );
    }
}
