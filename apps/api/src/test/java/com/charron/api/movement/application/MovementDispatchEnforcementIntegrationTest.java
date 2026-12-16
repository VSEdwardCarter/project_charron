package com.charron.api.movement.application;

import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.loading.application.LoadingPlanCargoService;
import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;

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

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class MovementDispatchEnforcementIntegrationTest {

    private UUID organizationId;


    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementService movementService;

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

    private Movement movement;

    private MovementManifest manifest;

    private UUID equipmentId;

    private final UUID reviewerId = UUID.randomUUID();

    private final UUID issuerId = UUID.randomUUID();

    private final UUID authorizedBy = UUID.randomUUID();

    // ========================================================
    // Operational fixture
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

        createOperationalFixture();
    }

    private void createOperationalFixture() {

        movement = Movement.plan(
                "TEST-DISPATCH-ENFORCEMENT-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        equipmentId = registerEquipment(
                "Dispatch Enforcement Trailer"
        );

        UUID cargoSpaceId = UUID.randomUUID();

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

        UUID loadingPlanId =
                loadingPlanService.create(
                        organizationId,
                        movement.id(),
                        equipmentId,
                        cargoSpaceId
                ).id();

        UUID cargoId = UUID.randomUUID();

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
                        "Dispatch Enforcement Cargo",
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
                arrangement.status()
        );

        manifest = generateIssuedManifest();

        assertTrue(
                manifestService.assessFreshness(
                        organizationId,
                        manifest.id()
                ).isCurrent()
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
                            id, name, category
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
                "Dispatch enforcement manifest review"
        );

        lifecycleService.issue(
                organizationId,
                generated.id(),
                issuerId,
                "Dispatch enforcement manifest issuance"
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
                organizationId,
                movement.id(),
                target.id(),
                reviewerId,
                currentOperationalRevision(),
                true, true, true,
                true, true, true,
                "Dispatch enforcement physical verification"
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
                organizationId,
                movement.id(),
                manifest.id(),
                authorizedBy,
                currentOperationalRevision(),
                "Dispatch enforcement authorization"
        );
    }

    private MovementDispatchAuthorization prepareAuthorizedMovement() {

        prepareDispatchReadyMovement();

        return authorize();
    }

    private Movement dispatch(
            MovementDispatchAuthorization authorization
    ) {

        return dispatch(
                authorization.id(),
                authorization.operationalRevision()
        );
    }

    private Movement dispatch(
            UUID expectedAuthorizationId,
            long expectedOperationalRevision
    ) {

        return movementService.dispatch(
                organizationId,
                movement.id(),
                expectedAuthorizationId,
                expectedOperationalRevision
        );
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
                        organizationId,
                        authorization.id()
                ).orElseThrow()
        );
    }

    private void assertMovementRemainsPlanned() {

        assertEquals(
                MovementStatus.PLANNED,
                currentMovement().status()
        );
    }

    private void assertDispatchConflict(
            MovementDispatchAuthorization authorization,
            String expectedCode
    ) {

        assertDispatchConflict(
                authorization.id(),
                authorization.operationalRevision(),
                expectedCode
        );
    }

    private void assertDispatchConflict(
            UUID expectedAuthorizationId,
            long expectedOperationalRevision,
            String expectedCode
    ) {

        Movement before = currentMovement();

        long revisionBefore =
                currentOperationalRevision();

        DispatchAuthorizationConflictException exception =
                assertThrows(
                        DispatchAuthorizationConflictException.class,
                        () -> dispatch(
                                expectedAuthorizationId,
                                expectedOperationalRevision
                        )
                );

        assertEquals(
                expectedCode,
                exception.getCode()
        );

        assertEquals(
                movement.id(),
                exception.getMovementId()
        );

        Movement after = currentMovement();

        assertEquals(
                before.status(),
                after.status()
        );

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

    private void renameEquipment(
            UUID targetEquipmentId,
            String name
    ) {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE equipment
                        SET name = ?
                        WHERE id = ?
                        """,
                        name,
                        targetEquipmentId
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

    // ========================================================
    // Concurrency helpers
    // ========================================================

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

    private void awaitDatabaseLock(int backendPid)
            throws InterruptedException {

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(10);

        while (System.nanoTime() < deadline) {

            Boolean blocked =
                    jdbcTemplate.queryForObject(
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
    // Test 1: Authorized dispatch persists
    // ========================================================

    @Test
    void dispatchesMovementWithCurrentAuthorization() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        assertMovementRemainsPlanned();

        Movement dispatched = dispatch(authorization);

        assertEquals(
                MovementStatus.DISPATCHED,
                dispatched.status()
        );

        assertEquals(
                MovementStatus.DISPATCHED,
                currentMovement().status()
        );

        assertEquals(
                movement.id(),
                dispatched.id()
        );

        assertAuthorizationPreserved(authorization);

        assertEquals(
                1L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 2: Missing dispatch authorization
    // ========================================================

    @Test
    void rejectsDispatchWithoutAuthorization() {

        prepareDispatchReadyMovement();

        assertDispatchConflict(
                UUID.randomUUID(),
                currentOperationalRevision(),
                "DISPATCH_AUTHORIZATION_NOT_FOUND"
        );

        assertMovementRemainsPlanned();

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 3: Missing physical verification
    // ========================================================

    @Test
    void rejectsDispatchWithoutPhysicalVerification() {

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

        assertDispatchConflict(
                UUID.randomUUID(),
                currentOperationalRevision(),
                "DISPATCH_AUTHORIZATION_NOT_FOUND"
        );

        assertMovementRemainsPlanned();

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 4: Missing issued manifest
    // ========================================================

    @Test
    void rejectsDispatchWithoutIssuedManifest() {

        Movement unissuedMovement = Movement.plan(
                "TEST-UNISSUED-DISPATCH-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, unissuedMovement);

        manifestService.generateAndPersist(
                organizationId,
                unissuedMovement.id()
        );

        long revision =
                movementRepository.findOperationalRevision(
                        organizationId,
                        unissuedMovement.id()
                ).orElseThrow();

        DispatchAuthorizationConflictException exception =
                assertThrows(
                        DispatchAuthorizationConflictException.class,
                        () -> movementService.dispatch(
                                organizationId,
                                unissuedMovement.id(),
                                UUID.randomUUID(),
                                revision
                        )
                );

        assertEquals(
                "MANIFEST_NOT_ISSUED",
                exception.getCode()
        );

        assertEquals(
                MovementStatus.PLANNED,
                movementRepository.findById(
                        organizationId,
                        unissuedMovement.id()
                ).orElseThrow().status()
        );
    }

    // ========================================================
    // Test 5: Operational modification invalidates approval
    // ========================================================

    @Test
    void rejectsDispatchAfterOperationalModification() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        long authorizedRevision =
                currentOperationalRevision();

        changeDestination("Houston, TX");

        assertEquals(
                authorizedRevision + 1,
                currentOperationalRevision()
        );

        assertDispatchConflict(
                authorization,
                "OPERATIONAL_REVISION_CHANGED"
        );

        assertMovementRemainsPlanned();

        assertAuthorizationPreserved(authorization);
    }

    // ========================================================
    // Test 6: Restoring values does not restore authorization
    // ========================================================

    @Test
    void rejectsDispatchAfterOperationalValuesAreRestored() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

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

        completeVerification(manifest);

        assertFalse(
                assessmentService.assess(organizationId, movement.id())
                        .hasBlockingFindings()
        );

        assertDispatchConflict(
                authorization,
                "OPERATIONAL_REVISION_CHANGED"
        );

        assertMovementRemainsPlanned();

        assertAuthorizationPreserved(authorization);
    }

    // ========================================================
    // Test 7: Replacement manifest invalidates authorization
    // ========================================================

    @Test
    void rejectsDispatchAfterManifestReplacement() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        MovementManifest replacement =
                generateIssuedManifest();

        completeVerification(replacement);

        assertFalse(
                assessmentService.assess(organizationId, movement.id())
                        .hasBlockingFindings()
        );

        // Supply the current revision to isolate the
        // selected authorization's manifest mismatch.

        assertDispatchConflict(
                authorization.id(),
                currentOperationalRevision(),
                "DISPATCH_AUTHORIZATION_STALE"
        );

        assertMovementRemainsPlanned();

        assertAuthorizationPreserved(authorization);
    }

    // ========================================================
    // Test 8: Reauthorization restores dispatch eligibility
    // ========================================================

    @Test
    void dispatchesAfterReverificationAndReauthorization() {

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

        Movement dispatched = dispatch(replacement);

        assertEquals(
                MovementStatus.DISPATCHED,
                dispatched.status()
        );

        assertEquals(
                MovementStatus.DISPATCHED,
                currentMovement().status()
        );

        assertAuthorizationPreserved(original);

        assertAuthorizationPreserved(replacement);

        assertEquals(
                2L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 9: Assigned equipment changes invalidate approval
    // ========================================================

    @Test
    void rejectsDispatchAfterAssignedEquipmentModification() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        long originalRevision =
                currentOperationalRevision();

        renameEquipment(
                equipmentId,
                "Modified Dispatch Trailer"
        );

        assertTrue(
                currentOperationalRevision() >
                        originalRevision
        );

        assertDispatchConflict(
                authorization,
                "OPERATIONAL_REVISION_CHANGED"
        );

        assertMovementRemainsPlanned();

        assertAuthorizationPreserved(authorization);
    }

    // ========================================================
    // Test 10: Unrelated equipment changes preserve eligibility
    // ========================================================

    @Test
    void permitsDispatchAfterUnrelatedCatalogModification() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        long originalRevision =
                currentOperationalRevision();

        UUID unrelatedEquipmentId =
                registerEquipment(
                        "Unrelated Enforcement Trailer"
                );

        renameEquipment(
                unrelatedEquipmentId,
                "Modified Unrelated Trailer"
        );

        assertEquals(
                originalRevision,
                currentOperationalRevision()
        );

        assertEquals(
                MovementStatus.DISPATCHED,
                dispatch(authorization).status()
        );

        assertAuthorizationPreserved(authorization);
    }

    // ========================================================
    // Test 11: Dispatch rollback restores planned status
    // ========================================================

    @Test
    void rolledBackDispatchPreservesAuthorization() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        Movement before = currentMovement();

        long originalRevision =
                currentOperationalRevision();

        transaction().executeWithoutResult(status -> {

            Movement dispatched =
                    dispatch(authorization);

            assertEquals(
                    MovementStatus.DISPATCHED,
                    dispatched.status()
            );

            assertEquals(
                    MovementStatus.DISPATCHED,
                    currentMovement().status()
            );

            status.setRollbackOnly();
        });

        assertMovementRemainsPlanned();

        assertEquals(
                before.updatedAt(),
                currentMovement().updatedAt()
        );

        assertEquals(
                originalRevision,
                currentOperationalRevision()
        );

        assertAuthorizationPreserved(authorization);

        assertEquals(
                authorization,
                authorizationService.requireCurrentAuthorization(
                        organizationId,
                        movement.id(),
                        authorization.id(),
                        authorization.operationalRevision()
                )
        );

        // The original execution request remains usable
        // because the earlier transaction rolled back.

        assertEquals(
                MovementStatus.DISPATCHED,
                dispatch(authorization).status()
        );
    }

    // ========================================================
    // Test 12: Cancel does not require dispatch authorization
    // ========================================================

    @Test
    void permitsCancellationWithoutAuthorization() {

        assertEquals(
                0L,
                authorizationCount()
        );

        Movement cancelled =
                movementService.transition(
                        organizationId,
                        movement.id(),
                        MovementStatus.CANCELLED
                );

        assertEquals(
                MovementStatus.CANCELLED,
                cancelled.status()
        );

        assertEquals(
                MovementStatus.CANCELLED,
                currentMovement().status()
        );

        assertEquals(
                0L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 13: Complete authorized movement lifecycle
    // ========================================================

    @Test
    void permitsNormalLifecycleAfterAuthorizedDispatch() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        assertEquals(
                MovementStatus.DISPATCHED,
                dispatch(authorization).status()
        );

        Movement inTransit =
                movementService.transition(
                        organizationId,
                        movement.id(),
                        MovementStatus.IN_TRANSIT
                );

        assertEquals(
                MovementStatus.IN_TRANSIT,
                inTransit.status()
        );

        Movement completed =
                movementService.transition(
                        organizationId,
                        movement.id(),
                        MovementStatus.COMPLETED
                );

        assertEquals(
                MovementStatus.COMPLETED,
                completed.status()
        );

        assertEquals(
                MovementStatus.COMPLETED,
                currentMovement().status()
        );

        assertAuthorizationPreserved(authorization);

        assertEquals(
                1L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 14: Concurrent operational modification
    // ========================================================

    @Test
    void concurrentOperationalModificationPreventsDispatch()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        long authorizedRevision =
                authorization.operationalRevision();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch modificationExecuted =
                new CountDownLatch(1);

        CountDownLatch releaseModification =
                new CountDownLatch(1);

        CompletableFuture<Integer> dispatchBackend =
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

            Future<?> dispatchAttempt = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                dispatchBackend.complete(
                                        jdbcTemplate.queryForObject(
                                                "SELECT pg_backend_pid()",
                                                Integer.class
                                        )
                                );

                                dispatch(authorization);
                            })
            );

            awaitDatabaseLock(
                    dispatchBackend.get(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            assertFalse(
                    dispatchAttempt.isDone()
            );

            releaseModification.countDown();

            modification.get(
                    30,
                    TimeUnit.SECONDS
            );

            ExecutionException failure = assertThrows(
                    ExecutionException.class,
                    () -> dispatchAttempt.get(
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
                    authorizedRevision + 1,
                    currentOperationalRevision()
            );

            assertMovementRemainsPlanned();

            assertAuthorizationPreserved(authorization);

        } finally {

            releaseModification.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Concurrent dispatch workers failed to terminate"
            );
        }
    }

    // ========================================================
    // Test 15: Concurrent dispatch attempts
    // ========================================================

    @Test
    void concurrentDispatchAttemptsPermitOnlyOneTransition()
            throws Exception {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch firstDispatchExecuted =
                new CountDownLatch(1);

        CountDownLatch releaseFirstDispatch =
                new CountDownLatch(1);

        CompletableFuture<Integer> secondDispatchBackend =
                new CompletableFuture<>();

        try {

            Future<?> firstDispatch = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                assertEquals(
                                        MovementStatus.DISPATCHED,
                                        dispatch(authorization).status()
                                );

                                firstDispatchExecuted.countDown();

                                await(releaseFirstDispatch);
                            })
            );

            await(firstDispatchExecuted);

            Future<?> secondDispatch = executor.submit(
                    () -> transaction()
                            .executeWithoutResult(status -> {

                                secondDispatchBackend.complete(
                                        jdbcTemplate.queryForObject(
                                                "SELECT pg_backend_pid()",
                                                Integer.class
                                        )
                                );

                                dispatch(authorization);
                            })
            );

            awaitDatabaseLock(
                    secondDispatchBackend.get(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            assertFalse(
                    secondDispatch.isDone()
            );

            releaseFirstDispatch.countDown();

            firstDispatch.get(
                    30,
                    TimeUnit.SECONDS
            );

            ExecutionException failure = assertThrows(
                    ExecutionException.class,
                    () -> secondDispatch.get(
                            30,
                            TimeUnit.SECONDS
                    )
            );

            assertInstanceOf(
                    IllegalStateException.class,
                    failure.getCause()
            );

            assertEquals(
                    MovementStatus.DISPATCHED,
                    currentMovement().status()
            );

            assertAuthorizationPreserved(authorization);

            assertEquals(
                    1L,
                    authorizationCount()
            );

        } finally {

            releaseFirstDispatch.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Concurrent dispatch workers failed to terminate"
            );
        }
    }

    // ========================================================
    // Test 16: Multiple current authorizations
    // ========================================================

    @Test
    void permitsExplicitSelectionOfEarlierCurrentAuthorization() {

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

        assertEquals(
                original,
                authorizationService.requireCurrentAuthorization(
                        organizationId,
                        movement.id(),
                        original.id(),
                        original.operationalRevision()
                )
        );

        assertEquals(
                MovementStatus.DISPATCHED,
                dispatch(original).status()
        );

        assertAuthorizationPreserved(original);

        assertAuthorizationPreserved(additional);

        assertEquals(
                2L,
                authorizationCount()
        );
    }

    // ========================================================
    // Test 17: Authorization belongs to another movement
    // ========================================================

    @Test
    void rejectsAuthorizationBelongingToAnotherMovement() {

        prepareDispatchReadyMovement();

        Movement originalMovement = movement;

        MovementManifest originalManifest = manifest;

        UUID originalEquipmentId = equipmentId;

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

            equipmentId = originalEquipmentId;
        }

        assertDispatchConflict(
                foreignAuthorization.id(),
                currentOperationalRevision(),
                "DISPATCH_AUTHORIZATION_NOT_FOUND"
        );

        assertMovementRemainsPlanned();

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
                        organizationId,
                        foreignAuthorization.movementId()
                ).orElseThrow().status()
        );
    }

    // ========================================================
    // Test 18: New authorization cannot rescue old request
    // ========================================================

    @Test
    void rejectsOutdatedExecutionRequestAfterReauthorization() {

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

        // Replaying the original request must not silently
        // substitute the replacement authorization.

        assertDispatchConflict(
                original,
                "OPERATIONAL_REVISION_CHANGED"
        );

        assertMovementRemainsPlanned();

        assertAuthorizationPreserved(original);

        assertAuthorizationPreserved(replacement);

        assertEquals(
                MovementStatus.DISPATCHED,
                dispatch(replacement).status()
        );
    }

    // ========================================================
    // Test 19: Generic transition cannot bypass binding
    // ========================================================

    @Test
    void rejectsUnboundDispatchEvenWithCurrentAuthorization() {

        MovementDispatchAuthorization authorization =
                prepareAuthorizedMovement();

        Movement before = currentMovement();

        long revisionBefore =
                currentOperationalRevision();

        DispatchAuthorizationConflictException exception =
                assertThrows(
                        DispatchAuthorizationConflictException.class,
                        () -> movementService.transition(
                                organizationId,
                                movement.id(),
                                MovementStatus.DISPATCHED
                        )
                );

        assertEquals(
                "DISPATCH_EXECUTION_CONTEXT_REQUIRED",
                exception.getCode()
        );

        assertEquals(
                movement.id(),
                exception.getMovementId()
        );

        assertMovementRemainsPlanned();

        assertEquals(
                before.updatedAt(),
                currentMovement().updatedAt()
        );

        assertEquals(
                revisionBefore,
                currentOperationalRevision()
        );

        assertAuthorizationPreserved(authorization);

        assertEquals(
                MovementStatus.DISPATCHED,
                dispatch(authorization).status()
        );
    }

    // ========================================================
    // Test 20: Current revision cannot rehabilitate old approval
    // ========================================================

    @Test
    void rejectsStaleAuthorizationWithUpdatedRequestRevision() {

        MovementDispatchAuthorization original =
                prepareAuthorizedMovement();

        changeDestination("Houston, TX");

        changeDestination("Dallas, TX");

        completeVerification(manifest);

        MovementDispatchAuthorization replacement =
                authorize();

        // Supplying a current revision with an old
        // authorization ID must still be rejected.

        assertDispatchConflict(
                original.id(),
                replacement.operationalRevision(),
                "DISPATCH_AUTHORIZATION_STALE"
        );

        assertMovementRemainsPlanned();

        assertAuthorizationPreserved(original);

        assertAuthorizationPreserved(replacement);

        assertEquals(
                2L,
                authorizationCount()
        );
    }
}
