package com.charron.api.movement.application;

import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.loading.application.LoadingPlanCargoService;
import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;

import com.charron.api.movement.domain.ManifestStatus;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementManifest;
import com.charron.api.movement.domain.MovementStatus;
import com.charron.api.movement.domain.MovementEquipmentRole;
import com.charron.api.movement.domain.MovementDispatchAuthorization;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

import java.sql.Connection;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class MovementDispatchAuthorizationIntegrationTest {

    private UUID organizationId;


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
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    private Movement movement;

    private MovementManifest manifest;

    private UUID equipmentId;
    private UUID cargoSpaceId;
    private UUID loadingPlanId;
    private UUID cargoId;

    private final UUID reviewerId = UUID.randomUUID();

    private final UUID issuerId = UUID.randomUUID();

    private final UUID authorizedBy = UUID.randomUUID();

    // ========================================================
    // Test fixture
    // ========================================================

    @BeforeEach
    void setUp() {
        organizationId = OrganizationTestFixture.create(jdbcTemplate);

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        movement = Movement.plan(
                "TEST-DISPATCH-AUTH-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        equipmentId = registerEquipment(
                "Dispatch Authorization Trailer"
        );

        cargoSpaceId = UUID.randomUUID();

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

        cargoId = UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO cargo (
                            organization_id,
                            id,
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
                        "Dispatch Authorization Cargo",
                        25000L,
                        500L,
                        500L,
                        500L
                )
        );

        loadingPlanCargoService.addCargo(
                organizationId,
                loadingPlanId,
                cargoId,
                2
        );

        var arrangement =
                arrangementGenerationService.generateAndSave(
                        organizationId,
                        loadingPlanId
                );

        assertEquals(
                "VALID",
                arrangement.status(),
                "Test fixture requires a valid loading arrangement"
        );

        manifest = generateIssuedManifest();

        assertTrue(
                manifestService.assessFreshness(
                        organizationId,
                        manifest.id()
                ).isCurrent(),
                "Test fixture requires a current issued manifest"
        );
    }

    // ========================================================
    // Fixture helpers
    // ========================================================

    private UUID registerEquipment(String name) {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        INSERT INTO equipment (
                            organization_id,
                            id,
                            name,
                            category
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                        organizationId,
                        id,
                        name,
                        "TRAILER"
                )
        );

        return id;
    }

    private MovementManifest generateIssuedManifest() {

        MovementManifest generated =
                manifestService.generateAndPersist(
                        organizationId,
                        movement.id()
                );

        lifecycleService.review(
                organizationId,
                generated.id(),
                reviewerId,
                "Dispatch authorization review"
        );

        lifecycleService.issue(
                organizationId,
                generated.id(),
                issuerId,
                "Dispatch authorization issuance"
        );

        return generated;
    }

    private long currentOperationalRevision() {

        return movementRepository
                .findOperationalRevision(organizationId, movement.id())
                .orElseThrow(
                        () -> new MovementNotFoundException(
                                movement.id()
                        )
                );
    }

    private MovementStatus currentMovementStatus() {

        return movementRepository
                .findById(organizationId, movement.id())
                .orElseThrow()
                .status();
    }

    private void completeVerification(
            MovementManifest target
    ) {

        verificationService.complete(
                organizationId,
                movement.id(),
                target.id(),
                reviewerId,
                currentOperationalRevision(),
                true, true, true,
                true, true, true,
                "Dispatch authorization physical verification"
        );
    }

    private void prepareDispatchReadyMovement() {

        completeVerification(manifest);

        DispatchAssessment assessment =
                assessmentService.assess(organizationId, movement.id());

        assertFalse(
                assessment.hasBlockingFindings(),
                () -> "Dispatch fixture contains blockers: "
                        + assessment.findings()
        );
    }

    private MovementDispatchAuthorization authorize() {

        return authorizationService.authorize(
                organizationId,
                movement.id(),
                manifest.id(),
                authorizedBy,
                currentOperationalRevision(),
                "Dispatch authorization integration test"
        );
    }

    private long authorizationCount() {

        return authorizationRepository
                .findByMovementId(organizationId, movement.id())
                .size();
    }

    private DispatchAuthorizationConflictException assertConflict(
            String expectedCode,
            Runnable operation
    ) {

        DispatchAuthorizationConflictException exception =
                assertThrows(
                        DispatchAuthorizationConflictException.class,
                        operation::run
                );

        assertEquals(
                movement.id(),
                exception.getMovementId()
        );

        assertEquals(
                expectedCode,
                exception.getCode()
        );

        return exception;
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
                    latch.await(15, TimeUnit.SECONDS),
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

    private void awaitDatabaseLock(int backendPid)
            throws InterruptedException {

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(10);

        while (System.nanoTime() < deadline) {

            Boolean blocked = jdbcTemplate.queryForObject(
                    """
                    SELECT cardinality(
                        pg_blocking_pids(?)
                    ) > 0
                    """,
                    Boolean.class,
                    backendPid
            );

            if (Boolean.TRUE.equals(blocked)) {

                return;
            }

            Thread.sleep(25);
        }

        fail("Expected database lock contention was not observed");
    }

    // ========================================================
    // Test 1: Successful authorization and persistence
    // ========================================================

    @Test
    void persistsAuthorizationForDispatchReadyMovement() {

        prepareDispatchReadyMovement();

        long revision =
                currentOperationalRevision();

        MovementDispatchAuthorization authorization =
                authorize();

        assertNotNull(authorization.id());

        assertEquals(
                movement.id(),
                authorization.movementId()
        );

        assertEquals(
                manifest.id(),
                authorization.manifestId()
        );

        assertEquals(
                authorizedBy,
                authorization.authorizedBy()
        );

        assertEquals(
                revision,
                authorization.operationalRevision()
        );

        assertNotNull(
                authorization.authorizedAt()
        );

        assertEquals(
                "Dispatch authorization integration test",
                authorization.remarks()
        );

        var persisted =
                authorizationRepository.findById(
                        organizationId,
                        authorization.id()
                ).orElseThrow();

        assertEquals(
                authorization,
                persisted
        );

        assertEquals(
                1L,
                authorizationCount()
        );

        assertEquals(
                authorization,
                authorizationService.requireCurrentAuthorization(
                        organizationId,
                        movement.id()
                )
        );
    }

    // ========================================================
    // Test 2: Authorization does not execute dispatch
    // ========================================================

    @Test
    void authorizationPreservesPlannedMovementStatus() {

        prepareDispatchReadyMovement();

        long originalRevision =
                currentOperationalRevision();

        authorize();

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
    // Test 3: Missing QA/QC blocks authorization
    // ========================================================

    @Test
    void rejectsAuthorizationWithoutPhysicalVerification() {

        DispatchAuthorizationConflictException exception =
                assertConflict(
                        "DISPATCH_READINESS_BLOCKED",
                        this::authorize
                );

        assertTrue(
                exception.getMessage().contains(
                        "QUALITY_VERIFICATION_REQUIRED"
                )
        );

        assertEquals(
                0L,
                authorizationCount()
        );

        assertEquals(
                MovementStatus.PLANNED,
                currentMovementStatus()
        );
    }

    // ========================================================
    // Test 4: Changed operational revision
    // ========================================================

    @Test
    void rejectsAuthorizationUsingOutdatedReviewRevision() {

        prepareDispatchReadyMovement();

        long reviewedRevision =
                currentOperationalRevision();

        changeDestination("Houston, TX");

        assertConflict(
                "OPERATIONAL_REVISION_CHANGED",
                () -> authorizationService.authorize(
                        organizationId,
                        movement.id(),
                        manifest.id(),
                        authorizedBy,
                        reviewedRevision,
                        "Outdated authorization review"
                )
        );

        assertEquals(
                reviewedRevision + 1,
                currentOperationalRevision()
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 5: Missing authorization
    // ========================================================

    @Test
    void rejectsDispatchReadinessWithoutAuthorization() {

        prepareDispatchReadyMovement();

        assertConflict(
                "DISPATCH_AUTHORIZATION_REQUIRED",
                () -> authorizationService
                        .requireCurrentAuthorization(
                                organizationId,
                                movement.id()
                        )
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 6: Replacement manifest invalidates authorization
    // ========================================================

    @Test
    void replacementManifestInvalidatesPreviousAuthorization() {

        prepareDispatchReadyMovement();

        MovementDispatchAuthorization originalAuthorization =
                authorize();

        MovementManifest replacement =
                generateIssuedManifest();

        assertEquals(
                ManifestStatus.SUPERSEDED,
                lifecycleService.getLifecycle(
                        organizationId,
                        manifest.id()
                ).status()
        );

        assertEquals(
                ManifestStatus.ISSUED,
                lifecycleService.getLifecycle(
                        organizationId,
                        replacement.id()
                ).status()
        );

        completeVerification(replacement);

        assertConflict(
                "DISPATCH_AUTHORIZATION_STALE",
                () -> authorizationService
                        .requireCurrentAuthorization(
                                organizationId,
                                movement.id()
                        )
        );

        assertEquals(
                originalAuthorization,
                authorizationRepository.findById(
                        organizationId,
                        originalAuthorization.id()
                ).orElseThrow()
        );

        assertEquals(
                1L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 7: Restoring operational values does not
    // restore an earlier authorization
    // ========================================================

    @Test
    void restoringOperationalValuesDoesNotRestoreAuthorization() {

        prepareDispatchReadyMovement();

        MovementDispatchAuthorization originalAuthorization =
                authorize();

        long authorizedRevision =
                currentOperationalRevision();

        changeDestination("Houston, TX");

        changeDestination("Dallas, TX");

        assertEquals(
                authorizedRevision + 2,
                currentOperationalRevision()
        );

        assertTrue(
                manifestService.assessFreshness(
                        organizationId,
                        manifest.id()
                ).isCurrent()
        );

        // Reverification alone cannot restore authorization.

        completeVerification(manifest);

        assertConflict(
                "DISPATCH_AUTHORIZATION_STALE",
                () -> authorizationService
                        .requireCurrentAuthorization(
                                organizationId,
                                movement.id()
                        )
        );

        assertEquals(
                originalAuthorization,
                authorizationRepository.findById(
                        organizationId,
                        originalAuthorization.id()
                ).orElseThrow()
        );
    }

    // ========================================================
    // Test 8: Reverification and reauthorization
    // ========================================================

    @Test
    void newAuthorizationRestoresEligibilityAfterOperationalChanges() {

        prepareDispatchReadyMovement();

        MovementDispatchAuthorization originalAuthorization =
                authorize();

        changeDestination("Houston, TX");

        changeDestination("Dallas, TX");

        completeVerification(manifest);

        MovementDispatchAuthorization replacementAuthorization =
                authorize();

        assertNotEquals(
                originalAuthorization.id(),
                replacementAuthorization.id()
        );

        assertEquals(
                originalAuthorization.operationalRevision() + 2,
                replacementAuthorization.operationalRevision()
        );

        assertEquals(
                replacementAuthorization,
                authorizationService.requireCurrentAuthorization(
                        organizationId,
                        movement.id()
                )
        );

        assertEquals(
                2L,
                authorizationCount()
        );

        var history =
                authorizationService.getHistory(
                        organizationId,
                        movement.id()
                );

        assertTrue(
                history.contains(originalAuthorization)
        );

        assertTrue(
                history.contains(replacementAuthorization)
        );
    }

    // ========================================================
    // Test 9: Unrelated catalog modifications
    // ========================================================

    @Test
    void unrelatedCatalogModificationPreservesAuthorization() {

        prepareDispatchReadyMovement();

        MovementDispatchAuthorization authorization =
                authorize();

        long originalRevision =
                currentOperationalRevision();

        UUID unrelatedEquipmentId =
                registerEquipment(
                        "Unrelated Authorization Trailer"
                );

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE equipment
                        SET name = ?
                        WHERE id = ?
                        """,
                        "Modified Unrelated Trailer",
                        unrelatedEquipmentId
                )
        );

        assertEquals(
                originalRevision,
                currentOperationalRevision()
        );

        assertEquals(
                authorization,
                authorizationService.requireCurrentAuthorization(
                        organizationId,
                        movement.id()
                )
        );
    }

    // ========================================================
    // Test 10: Authorization transaction rollback
    // ========================================================

    @Test
    void rolledBackAuthorizationDoesNotPersist() {

        prepareDispatchReadyMovement();

        long originalRevision =
                currentOperationalRevision();

        transaction().executeWithoutResult(status -> {

            authorize();

            assertEquals(
                    1L,
                    authorizationCount()
            );

            status.setRollbackOnly();
        });

        assertEquals(
                0L,
                authorizationCount()
        );

        assertEquals(
                originalRevision,
                currentOperationalRevision()
        );

        assertEquals(
                MovementStatus.PLANNED,
                currentMovementStatus()
        );

        assertConflict(
                "DISPATCH_AUTHORIZATION_REQUIRED",
                () -> authorizationService
                        .requireCurrentAuthorization(
                                organizationId,
                                movement.id()
                        )
        );
    }

    // ========================================================
    // Test 11: V29 invalidates authorization eligibility
    // while preserving historical authorization records
    // ========================================================

    @Test
    void legacyEligibilityResetPreservesAuthorizationHistory() {

        prepareDispatchReadyMovement();

        MovementDispatchAuthorization authorization =
                authorize();

        long originalRevision =
                currentOperationalRevision();

        transaction().executeWithoutResult(status -> {

            Connection connection =
                    DataSourceUtils.getConnection(dataSource);

            try {

                assertTrue(
                        DataSourceUtils.isConnectionTransactional(
                                connection,
                                dataSource
                        )
                );

                ScriptUtils.executeSqlScript(
                        connection,
                        new ClassPathResource(
                                "db/migration/"
                                        + "V29__reset_legacy_verification_eligibility.sql"
                        )
                );

                assertEquals(
                        originalRevision + 1,
                        currentOperationalRevision()
                );

                assertEquals(
                        authorization,
                        authorizationRepository.findById(
                                organizationId,
                                authorization.id()
                        ).orElseThrow()
                );

                assertEquals(
                        1L,
                        authorizationCount()
                );

                assertTrue(
                        authorizationRepository
                                .findForOperationalRevision(
                                        organizationId,
                                        movement.id(),
                                        manifest.id(),
                                        currentOperationalRevision()
                                ).isEmpty()
                );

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

            } finally {

                DataSourceUtils.releaseConnection(
                        connection,
                        dataSource
                );
            }

            // Do not permanently reset eligibility for
            // records belonging to other integration tests.

            status.setRollbackOnly();
        });

        assertEquals(
                originalRevision,
                currentOperationalRevision()
        );

        assertEquals(
                authorization,
                authorizationService.requireCurrentAuthorization(
                        organizationId,
                        movement.id()
                )
        );
    }

    // ========================================================
    // Test 12: Authorization review context
    // ========================================================

    @Test
    void reviewContextReflectsActualDispatchReadiness() {

        DispatchAuthorizationContext beforeVerification =
                authorizationService.getReviewContext(
                        organizationId,
                        movement.id()
                );

        assertFalse(
                beforeVerification.eligibleForAuthorization()
        );

        completeVerification(manifest);

        DispatchAuthorizationContext afterVerification =
                authorizationService.getReviewContext(
                        organizationId,
                        movement.id()
                );

        assertTrue(
                afterVerification.eligibleForAuthorization(),
                () -> "Unexpected findings: "
                        + afterVerification.assessment().findings()
        );

        assertEquals(
                movement.id(),
                afterVerification.movementId()
        );

        assertEquals(
                manifest.id(),
                afterVerification.manifestId()
        );

        assertEquals(
                currentOperationalRevision(),
                afterVerification.operationalRevision()
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 13: Concurrent operational modification
    // invalidates an outstanding authorization review
    // ========================================================

    @Test
    void concurrentOperationalChangeRejectsOutdatedAuthorization()
            throws Exception {

        prepareDispatchReadyMovement();

        long reviewedRevision =
                currentOperationalRevision();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch modificationExecuted =
                new CountDownLatch(1);

        CountDownLatch releaseModification =
                new CountDownLatch(1);

        CompletableFuture<Integer> authorizationBackend =
                new CompletableFuture<>();

        try {

            Future<?> modification = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                changeDestination("Houston, TX");

                                modificationExecuted.countDown();

                                await(releaseModification);
                            })
            );

            await(modificationExecuted);

            Future<?> authorization = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                authorizationBackend.complete(
                                        jdbcTemplate.queryForObject(
                                                "SELECT pg_backend_pid()",
                                                Integer.class
                                        )
                                );

                                authorizationService.authorize(
                                        organizationId,
                                        movement.id(),
                                        manifest.id(),
                                        authorizedBy,
                                        reviewedRevision,
                                        "Concurrent authorization review"
                                );
                            })
            );

            awaitDatabaseLock(
                    authorizationBackend.get(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            assertFalse(
                    authorization.isDone()
            );

            releaseModification.countDown();

            modification.get(
                    30,
                    TimeUnit.SECONDS
            );

            ExecutionException failure = assertThrows(
                    ExecutionException.class,
                    () -> authorization.get(
                            30,
                            TimeUnit.SECONDS
                    )
            );

            DispatchAuthorizationConflictException conflict =
                    assertInstanceOf(
                            DispatchAuthorizationConflictException.class,
                            failure.getCause()
                    );

            assertEquals(
                    "OPERATIONAL_REVISION_CHANGED",
                    conflict.getCode()
            );

            assertEquals(
                    reviewedRevision + 1,
                    currentOperationalRevision()
            );

            assertEquals(
                    0L,
                    authorizationCount()
            );

        } finally {

            releaseModification.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Concurrent authorization workers failed to terminate"
            );
        }
    }
}
