package com.charron.api.movement.application;

import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.loading.application.LoadingPlanCargoService;
import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;

import com.charron.api.movement.domain.*;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test"
})
class RuntimeSecurityDispatchWorkflowTest {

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
    private MovementQualityVerificationRepository
            verificationRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private JdbcTemplate adminJdbcTemplate;

    private UUID organizationId;
    private UUID otherOrganizationId;

    private TenantContext tenantContext;
    private TenantContext otherTenantContext;

    private Movement movement;
    private MovementManifest manifest;

    // ========================================================
    // Fixture lifecycle
    // ========================================================

    @BeforeEach
    void setUp() {

        assertTrue(TenantContextHolder.current().isEmpty());

        assertEquals(
                "charron_test_runtime",
                jdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        DriverManagerDataSource adminDataSource =
                new DriverManagerDataSource();

        adminDataSource.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/charron_test"
        );

        adminDataSource.setUsername("charron_test");
        adminDataSource.setPassword("charron_test_only");

        adminJdbcTemplate = new JdbcTemplate(adminDataSource);

        assertEquals(
                "charron_test",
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

        tenantContext = createContext(organizationId);

        otherTenantContext =
                createContext(otherOrganizationId);
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbcTemplate == null) {
            return;
        }

        deleteFixture(organizationId);
        deleteFixture(otherOrganizationId);
    }

    private TenantContext createContext(UUID organizationId) {

        return new TenantContext(
                UUID.randomUUID(),
                organizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );
    }

    private void deleteFixture(UUID organizationId) {

        if (organizationId == null) {
            return;
        }

        for (String table : List.of(
                "movement_manifests",
                "manifest_lifecycle_events",
                "movement_quality_verifications",
                "movement_dispatch_authorizations"
        )) {

            assertEquals(
                    0,
                    adminJdbcTemplate.queryForObject(
                            """
                            SELECT COUNT(*)
                            FROM public.%s
                            WHERE organization_id = ?
                            """.formatted(table),
                            Integer.class,
                            organizationId
                    ),
                    "Unexpected committed history in " + table
            );
        }

        OrganizationTestFixture.deleteOperationalFixtures(
                adminJdbcTemplate,
                organizationId
        );
    }

    // ========================================================
    // Successful quality verification
    // ========================================================

    @Test
    void runtimeCanCompleteQualityVerification() {

        inRollbackTransaction(tenantContext, () -> {

            createDispatchFixture();

            assertEquals(
                    MovementQualityVerificationService
                            .VerificationStatus.VERIFICATION_REQUIRED,
                    verificationStatus()
            );

            MovementQualityVerification verification =
                    completeVerification(manifest);

            assertEquals(
                    MovementQualityVerificationService
                            .VerificationStatus.VERIFIED,
                    verificationStatus()
            );

            assertEquals(
                    List.of(verification),
                    verificationService.getHistory(
                            organizationId,
                            movement.id(),
                            manifest.id()
                    )
            );

            assertTrue(
                    verificationRepository
                            .existsForCurrentOperationalRevision(
                                    organizationId,
                                    manifest.id()
                            )
            );

            assertEquals(
                    currentOperationalRevision(),
                    jdbcTemplate.queryForObject("""
                            SELECT operational_revision
                            FROM movement_quality_verifications
                            WHERE id = ?
                            """,
                            Long.class,
                            verification.id()
                    )
            );
        });
    }

    // ========================================================
    // Successful dispatch authorization
    // ========================================================

    @Test
    void runtimeCanAuthorizeDispatchReadyMovement() {

        inRollbackTransaction(tenantContext, () -> {

            createDispatchFixture();

            assertFalse(
                    authorizationService.getReviewContext(
                            organizationId,
                            movement.id()
                    ).eligibleForAuthorization()
            );

            prepareDispatchReadyMovement();

            long revision = currentOperationalRevision();

            var reviewContext =
                    authorizationService.getReviewContext(
                            organizationId,
                            movement.id()
                    );

            assertTrue(
                    reviewContext.eligibleForAuthorization()
            );

            assertEquals(
                    manifest.id(),
                    reviewContext.manifestId()
            );

            assertEquals(
                    revision,
                    reviewContext.operationalRevision()
            );

            MovementDispatchAuthorization authorization =
                    authorize();

            assertEquals(
                    revision,
                    authorization.operationalRevision()
            );

            assertEquals(
                    manifest.id(),
                    authorization.manifestId()
            );

            assertEquals(
                    authorization,
                    authorizationRepository.findById(
                            organizationId,
                            authorization.id()
                    ).orElseThrow()
            );

            assertEquals(
                    authorization,
                    authorizationService.requireCurrentAuthorization(
                            organizationId,
                            movement.id()
                    )
            );

            assertEquals(
                    authorization,
                    authorizationService.requireCurrentAuthorization(
                            organizationId,
                            movement.id(),
                            authorization.id(),
                            revision
                    )
            );

            assertEquals(
                    MovementStatus.PLANNED,
                    movementRepository.findById(
                            organizationId,
                            movement.id()
                    ).orElseThrow().status()
            );

            assertEquals(
                    revision,
                    currentOperationalRevision()
            );
        });
    }

    // ========================================================
    // Missing quality verification
    // ========================================================

    @Test
    void runtimeRejectsAuthorizationWithoutVerification() {

        inRollbackTransaction(tenantContext, () -> {

            createDispatchFixture();

            var exception = assertConflict(
                    "DISPATCH_READINESS_BLOCKED",
                    this::authorize
            );

            assertTrue(
                    exception.getMessage().contains(
                            "QUALITY_VERIFICATION_REQUIRED"
                    )
            );

            assertEquals(0, authorizationCount());
        });
    }

    // ========================================================
    // Outdated quality verification revision
    // ========================================================

    @Test
    void runtimeRejectsOutdatedVerificationRevision() {

        inRollbackTransaction(tenantContext, () -> {

            createDispatchFixture();

            long reviewedRevision =
                    currentOperationalRevision();

            changeDestination("Houston, TX");

            assertThrows(
                    QualityVerificationRevisionConflictException.class,
                    () -> verificationService.complete(
                            organizationId,
                            movement.id(),
                            manifest.id(),
                            tenantContext.userId(),
                            reviewedRevision,
                            true, true, true,
                            true, true, true,
                            "Outdated verification"
                    )
            );

            assertFalse(
                    verificationRepository.existsByManifestId(
                            organizationId,
                            manifest.id()
                    )
            );
        });
    }

    // ========================================================
    // Outdated authorization revision
    // ========================================================

    @Test
    void runtimeRejectsOutdatedAuthorizationRevision() {

        inRollbackTransaction(tenantContext, () -> {

            createDispatchFixture();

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
                            tenantContext.userId(),
                            reviewedRevision,
                            "Outdated authorization"
                    )
            );

            assertEquals(
                    reviewedRevision + 1,
                    currentOperationalRevision()
            );

            assertEquals(0, authorizationCount());
        });
    }

    // ========================================================
    // Operational changes invalidate authorization
    // ========================================================

    @Test
    void operationalChangeInvalidatesAuthorization() {

        inRollbackTransaction(tenantContext, () -> {

            createDispatchFixture();

            prepareDispatchReadyMovement();

            var original = authorize();

            changeDestination("Houston, TX");

            assertConflict(
                    "DISPATCH_AUTHORIZATION_STALE",
                    () -> authorizationService
                            .requireCurrentAuthorization(
                                    organizationId,
                                    movement.id()
                            )
            );

            assertEquals(
                    original,
                    authorizationRepository.findById(
                            organizationId,
                            original.id()
                    ).orElseThrow()
            );

            assertEquals(1, authorizationCount());
        });
    }

    // ========================================================
    // Reverification and reauthorization
    // ========================================================

    @Test
    void runtimeCanReverifyAndReauthorizeMovement() {

        inRollbackTransaction(tenantContext, () -> {

            createDispatchFixture();

            var originalVerification =
                    completeVerification(manifest);

            var originalAuthorization = authorize();

            long originalRevision =
                    currentOperationalRevision();

            changeDestination("Houston, TX");
            changeDestination("Dallas, TX");

            assertEquals(
                    originalRevision + 2,
                    currentOperationalRevision()
            );

            assertTrue(
                    manifestService.assessFreshness(
                            organizationId,
                            manifest.id()
                    ).isCurrent()
            );

            assertEquals(
                    MovementQualityVerificationService
                            .VerificationStatus.REVERIFICATION_REQUIRED,
                    verificationStatus()
            );

            var replacementVerification =
                    completeVerification(manifest);

            assertEquals(
                    MovementQualityVerificationService
                            .VerificationStatus.VERIFIED,
                    verificationStatus()
            );

            var replacementAuthorization = authorize();

            assertNotEquals(
                    originalAuthorization.id(),
                    replacementAuthorization.id()
            );

            assertEquals(
                    originalRevision + 2,
                    replacementAuthorization.operationalRevision()
            );

            assertEquals(
                    replacementAuthorization,
                    authorizationService.requireCurrentAuthorization(
                            organizationId,
                            movement.id()
                    )
            );

            var verificationHistory =
                    verificationService.getHistory(
                            organizationId,
                            movement.id(),
                            manifest.id()
                    );

            assertEquals(2, verificationHistory.size());

            assertTrue(
                    verificationHistory.contains(
                            originalVerification
                    )
            );

            assertTrue(
                    verificationHistory.contains(
                            replacementVerification
                    )
            );

            var authorizationHistory =
                    authorizationService.getHistory(
                            organizationId,
                            movement.id()
                    );

            assertEquals(2, authorizationHistory.size());

            assertTrue(
                    authorizationHistory.contains(
                            originalAuthorization
                    )
            );

            assertTrue(
                    authorizationHistory.contains(
                            replacementAuthorization
                    )
            );
        });
    }

    // ========================================================
    // Manifest replacement
    // ========================================================

    @Test
    void replacementManifestPreservesHistoricalRecords() {

        inRollbackTransaction(tenantContext, () -> {

            createDispatchFixture();

            MovementManifest originalManifest = manifest;

            var originalVerification =
                    completeVerification(originalManifest);

            var originalAuthorization = authorize();

            MovementManifest replacement =
                    generateIssuedManifest();

            assertEquals(
                    ManifestStatus.SUPERSEDED,
                    lifecycleService.getLifecycle(
                            organizationId,
                            originalManifest.id()
                    ).status()
            );

            assertEquals(
                    ManifestStatus.ISSUED,
                    lifecycleService.getLifecycle(
                            organizationId,
                            replacement.id()
                    ).status()
            );

            assertFalse(
                    verificationRepository.existsByManifestId(
                            organizationId,
                            replacement.id()
                    )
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
                    List.of(originalVerification),
                    verificationService.getHistory(
                            organizationId,
                            movement.id(),
                            originalManifest.id()
                    )
            );

            assertEquals(
                    List.of(originalAuthorization),
                    authorizationService.getHistory(
                            organizationId,
                            movement.id()
                    )
            );
        });
    }

    // ========================================================
    // Cross-tenant workflow protection
    // ========================================================

    @Test
    void runtimeCannotVerifyAnotherTenantsMovement() {

        Movement foreignMovement =
                createCommittedMovement();

        inRollbackTransaction(otherTenantContext, () -> {

            assertThrows(
                    MovementNotFoundException.class,
                    () -> verificationService.complete(
                            organizationId,
                            foreignMovement.id(),
                            UUID.randomUUID(),
                            otherTenantContext.userId(),
                            0,
                            true, true, true,
                            true, true, true,
                            "Cross-tenant verification"
                    )
            );
        });
    }

    @Test
    void runtimeCannotAuthorizeAnotherTenantsMovement() {

        Movement foreignMovement =
                createCommittedMovement();

        inRollbackTransaction(otherTenantContext, () -> {

            assertThrows(
                    MovementNotFoundException.class,
                    () -> authorizationService.authorize(
                            organizationId,
                            foreignMovement.id(),
                            UUID.randomUUID(),
                            otherTenantContext.userId(),
                            0,
                            "Cross-tenant authorization"
                    )
            );
        });
    }

    @Test
    void runtimeCannotReadAnotherTenantsAuthorizationHistory() {

        Movement foreignMovement =
                createCommittedMovement();

        inRollbackTransaction(otherTenantContext, () -> {

            assertThrows(
                    MovementNotFoundException.class,
                    () -> authorizationService.getHistory(
                            organizationId,
                            foreignMovement.id()
                    )
            );
        });
    }

    // ========================================================
    // Dispatch-ready fixture
    // ========================================================

    private void createDispatchFixture() {

        movement = newMovement();

        movementRepository.save(
                organizationId,
                movement
        );

        UUID equipmentId = UUID.randomUUID();
        UUID cargoSpaceId = UUID.randomUUID();
        UUID cargoId = UUID.randomUUID();

        assertEquals(
                1,
                jdbcTemplate.update("""
                        INSERT INTO equipment (
                            organization_id,
                            id,
                            name,
                            category
                        )
                        VALUES (?, ?, ?, 'TRAILER')
                        """,
                        organizationId,
                        equipmentId,
                        "Restricted Runtime Trailer"
                )
        );

        // Establish explicit baseline equipment payload capacity.
        assertEquals(
                1,
                jdbcTemplate.update("""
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
                jdbcTemplate.update("""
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

        assertEquals(
                1,
                jdbcTemplate.update("""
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
                        "Restricted Runtime Cargo",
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
                "Fixture requires a valid loading arrangement"
        );

        manifest = generateIssuedManifest();

        assertTrue(
                manifestService.assessFreshness(
                        organizationId,
                        manifest.id()
                ).isCurrent()
        );
    }

    private Movement newMovement() {

        return Movement.plan(
                "TEST-RUNTIME-DISPATCH-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2027-01-01T08:00:00Z"),
                Instant.parse("2027-01-02T08:00:00Z")
        );
    }

    private Movement createCommittedMovement() {

        Movement result = newMovement();

        TenantContextHolder.establish(tenantContext);

        try {

            transaction().executeWithoutResult(status ->
                    movementRepository.save(
                            organizationId,
                            result
                    )
            );

            return result;

        } finally {

            TenantContextHolder.clear();
        }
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
                tenantContext.userId(),
                "Restricted-runtime review"
        );

        lifecycleService.issue(
                organizationId,
                generated.id(),
                tenantContext.userId(),
                "Restricted-runtime issuance"
        );

        return generated;
    }

    private MovementQualityVerification completeVerification(
            MovementManifest target
    ) {

        return verificationService.complete(
                organizationId,
                movement.id(),
                target.id(),
                tenantContext.userId(),
                currentOperationalRevision(),
                true, true, true,
                true, true, true,
                "Restricted-runtime physical verification"
        );
    }

    private void prepareDispatchReadyMovement() {

        completeVerification(manifest);

        DispatchAssessment assessment =
                assessmentService.assess(
                        organizationId,
                        movement.id()
                );

        assertFalse(
                assessment.hasBlockingFindings(),
                () -> "Dispatch blockers: "
                        + assessment.findings()
        );
    }

    private MovementDispatchAuthorization authorize() {

        return authorizationService.authorize(
                organizationId,
                movement.id(),
                manifest.id(),
                tenantContext.userId(),
                currentOperationalRevision(),
                "Restricted-runtime dispatch authorization"
        );
    }

    private MovementQualityVerificationService.VerificationStatus
    verificationStatus() {

        return verificationService.getVerificationStatus(
                organizationId,
                movement.id(),
                manifest.id()
        );
    }

    private long currentOperationalRevision() {

        return movementRepository.findOperationalRevision(
                organizationId,
                movement.id()
        ).orElseThrow();
    }

    private int authorizationCount() {

        return authorizationRepository.findByMovementId(
                organizationId,
                movement.id()
        ).size();
    }

    private void changeDestination(String destination) {

        assertEquals(
                1,
                jdbcTemplate.update("""
                        UPDATE movements
                        SET destination = ?,
                            updated_at = GREATEST(
                                clock_timestamp(),
                                created_at,
                                updated_at
                            )
                        WHERE id = ?
                        """,
                        destination,
                        movement.id()
                )
        );
    }

    private DispatchAuthorizationConflictException assertConflict(
            String expectedCode,
            Runnable operation
    ) {

        var exception = assertThrows(
                DispatchAuthorizationConflictException.class,
                operation::run
        );

        assertEquals(
                expectedCode,
                exception.getCode()
        );

        assertEquals(
                movement.id(),
                exception.getMovementId()
        );

        return exception;
    }

    // ========================================================
    // Transaction boundaries
    // ========================================================

    private TransactionTemplate transaction() {

        TransactionTemplate template =
                new TransactionTemplate(transactionManager);

        template.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        template.setTimeout(30);

        return template;
    }

    private void inRollbackTransaction(
            TenantContext context,
            Runnable operation
    ) {

        TenantContextHolder.establish(context);

        try {

            transaction().executeWithoutResult(status -> {

                status.setRollbackOnly();

                operation.run();
            });

        } finally {

            TenantContextHolder.clear();
        }
    }
}