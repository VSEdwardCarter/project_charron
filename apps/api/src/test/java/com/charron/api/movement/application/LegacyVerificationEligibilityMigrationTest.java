package com.charron.api.movement.application;

import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementManifest;
import com.charron.api.movement.domain.MovementQualityVerification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import java.sql.Connection;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
@Rollback
class LegacyVerificationEligibilityMigrationTest {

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
    private MovementQualityVerificationRepository verificationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    private final UUID reviewerId = UUID.randomUUID();

    private final UUID manifestActorId = UUID.randomUUID();

    private static final String MIGRATION_RESOURCE =
            "db/migration/"
                    + "V29__reset_legacy_verification_eligibility.sql";

    // ========================================================
    // Test database protection
    // ========================================================

    @BeforeEach
    void verifyIsolatedDatabase() {
        organizationId = OrganizationTestFixture.create(jdbcTemplate);

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertTrue(
                new ClassPathResource(
                        MIGRATION_RESOURCE
                ).exists(),
                "V29 migration resource must exist"
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private Movement createMovement() {

        Movement movement = Movement.plan(
                "TEST-LEGACY-QAQC-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        return movement;
    }

    private MovementManifest createIssuedManifest(
            Movement movement
    ) {

        MovementManifest manifest =
                manifestService.generateAndPersist(
                        organizationId,
                        movement.id()
                );

        lifecycleService.review(
                organizationId,
                manifest.id(),
                manifestActorId,
                "Legacy eligibility migration review"
        );

        lifecycleService.issue(
                organizationId,
                manifest.id(),
                manifestActorId,
                "Legacy eligibility migration issuance"
        );

        return manifest;
    }

    private long currentOperationalRevision(
            Movement movement
    ) {

        return movementRepository
                .findOperationalRevision(organizationId, movement.id())
                .orElseThrow(
                        () -> new MovementNotFoundException(
                                movement.id()
                        )
                );
    }

    private MovementQualityVerification completeVerification(
            Movement movement,
            MovementManifest manifest
    ) {

        return verificationService.complete(
                organizationId,
                movement.id(),
                manifest.id(),
                reviewerId,
                currentOperationalRevision(movement),
                true, true, true,
                true, true, true,
                "Legacy eligibility migration verification"
        );
    }

    private boolean isVerificationCurrent(
            MovementManifest manifest
    ) {

        return verificationRepository
                .existsForCurrentOperationalRevision(
                        organizationId,
                        manifest.id()
                );
    }

    private Long recordedVerificationRevision(
            MovementQualityVerification verification
    ) {

        return jdbcTemplate.queryForObject(
                """
                SELECT operational_revision
                FROM movement_quality_verifications
                WHERE id = ?
                """,
                Long.class,
                verification.id()
        );
    }

    private long verificationCount(
            MovementManifest manifest
    ) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM movement_quality_verifications
                WHERE manifest_id = ?
                """,
                Long.class,
                manifest.id()
        );
    }

    private void changeDestination(
            Movement movement,
            String destination
    ) {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE movements
                        SET destination = ?
                        WHERE id = ?
                        """,
                        destination,
                        movement.id()
                )
        );
    }

    // ========================================================
    // Execute actual migration resource
    //
    // Use the transaction-bound connection so that all
    // migration effects are rolled back after each test.
    // ========================================================

    private void executeMigration() {

        Connection connection =
                DataSourceUtils.getConnection(dataSource);

        try {

            assertTrue(
                    DataSourceUtils.isConnectionTransactional(
                            connection,
                            dataSource
                    ),
                    "Migration must execute within the test transaction"
            );

            ScriptUtils.executeSqlScript(
                    connection,
                    new ClassPathResource(
                            MIGRATION_RESOURCE
                    )
            );

        } finally {

            DataSourceUtils.releaseConnection(
                    connection,
                    dataSource
            );
        }
    }

    // ========================================================
    // Test 1: Current verification becomes outdated
    // ========================================================

    @Test
    void migrationInvalidatesCurrentVerification() {

        Movement movement = createMovement();

        MovementManifest manifest =
                createIssuedManifest(movement);

        MovementQualityVerification verification =
                completeVerification(
                        movement,
                        manifest
                );

        long originalRevision =
                currentOperationalRevision(movement);

        assertTrue(
                isVerificationCurrent(manifest)
        );

        assertEquals(
                originalRevision,
                recordedVerificationRevision(verification)
        );

        executeMigration();

        assertEquals(
                originalRevision + 1,
                currentOperationalRevision(movement)
        );

        assertFalse(
                isVerificationCurrent(manifest)
        );

        assertTrue(
                verificationRepository.existsByManifestId(
                        organizationId,
                        manifest.id()
                )
        );

        assertEquals(
                originalRevision,
                recordedVerificationRevision(verification)
        );
    }

    // ========================================================
    // Test 2: Movement without verification remains unchanged
    // ========================================================

    @Test
    void movementWithoutVerificationRemainsUnchanged() {

        Movement movement = createMovement();

        MovementManifest manifest =
                createIssuedManifest(movement);

        long originalRevision =
                currentOperationalRevision(movement);

        assertFalse(
                verificationRepository.existsByManifestId(
                        organizationId,
                        manifest.id()
                )
        );

        executeMigration();

        assertEquals(
                originalRevision,
                currentOperationalRevision(movement)
        );

        assertEquals(
                0L,
                verificationCount(manifest)
        );
    }

    // ========================================================
    // Test 3: Already outdated verification remains unchanged
    // ========================================================

    @Test
    void movementWithOutdatedVerificationRemainsUnchanged() {

        Movement movement = createMovement();

        MovementManifest manifest =
                createIssuedManifest(movement);

        MovementQualityVerification verification =
                completeVerification(
                        movement,
                        manifest
                );

        long verifiedRevision =
                currentOperationalRevision(movement);

        changeDestination(
                movement,
                "Houston, TX"
        );

        long outdatedRevision =
                currentOperationalRevision(movement);

        assertEquals(
                verifiedRevision + 1,
                outdatedRevision
        );

        assertFalse(
                isVerificationCurrent(manifest)
        );

        executeMigration();

        assertEquals(
                outdatedRevision,
                currentOperationalRevision(movement)
        );

        assertEquals(
                verifiedRevision,
                recordedVerificationRevision(verification)
        );

        assertEquals(
                1L,
                verificationCount(manifest)
        );

        assertFalse(
                isVerificationCurrent(manifest)
        );
    }

    // ========================================================
    // Test 4: Multiple current verification records cause
    // only one movement revision increment
    // ========================================================

    @Test
    void multipleCurrentVerificationsIncrementRevisionOnlyOnce() {

        Movement movement = createMovement();

        MovementManifest manifest =
                createIssuedManifest(movement);

        MovementQualityVerification firstVerification =
                completeVerification(
                        movement,
                        manifest
                );

        MovementQualityVerification secondVerification =
                completeVerification(
                        movement,
                        manifest
                );

        long originalRevision =
                currentOperationalRevision(movement);

        assertNotEquals(
                firstVerification.id(),
                secondVerification.id()
        );

        assertEquals(
                2L,
                verificationCount(manifest)
        );

        assertEquals(
                originalRevision,
                recordedVerificationRevision(
                        firstVerification
                )
        );

        assertEquals(
                originalRevision,
                recordedVerificationRevision(
                        secondVerification
                )
        );

        executeMigration();

        assertEquals(
                originalRevision + 1,
                currentOperationalRevision(movement)
        );

        assertEquals(
                2L,
                verificationCount(manifest)
        );

        assertFalse(
                isVerificationCurrent(manifest)
        );

        assertEquals(
                originalRevision,
                recordedVerificationRevision(
                        firstVerification
                )
        );

        assertEquals(
                originalRevision,
                recordedVerificationRevision(
                        secondVerification
                )
        );
    }

    // ========================================================
    // Test 5: Historical records and manifest are preserved
    // ========================================================

    @Test
    void migrationPreservesHistoricalVerificationAndManifest() {

        Movement movement = createMovement();

        MovementManifest manifest =
                createIssuedManifest(movement);

        MovementQualityVerification verification =
                completeVerification(
                        movement,
                        manifest
                );

        var originalHistory =
                verificationService.getHistory(
                        organizationId,
                        movement.id(),
                        manifest.id()
                );

        var originalLifecycleStatus =
                lifecycleService.getLifecycle(
                        organizationId,
                        manifest.id()
                ).status();

        var originalDatabaseRecord =
                jdbcTemplate.queryForMap(
                        """
                        SELECT *
                        FROM movement_quality_verifications
                        WHERE id = ?
                        """,
                        verification.id()
                );

        assertTrue(
                manifestService.assessFreshness(
                        organizationId,
                        manifest.id()
                ).isCurrent()
        );

        executeMigration();

        var updatedHistory =
                verificationService.getHistory(
                        organizationId,
                        movement.id(),
                        manifest.id()
                );

        var updatedDatabaseRecord =
                jdbcTemplate.queryForMap(
                        """
                        SELECT *
                        FROM movement_quality_verifications
                        WHERE id = ?
                        """,
                        verification.id()
                );

        assertEquals(
                originalHistory,
                updatedHistory
        );

        assertEquals(
                originalDatabaseRecord,
                updatedDatabaseRecord
        );

        assertEquals(
                originalLifecycleStatus,
                lifecycleService.getLifecycle(
                        organizationId,
                        manifest.id()
                ).status()
        );

        assertTrue(
                manifestService.assessFreshness(
                        organizationId,
                        manifest.id()
                ).isCurrent()
        );

        assertFalse(
                isVerificationCurrent(manifest)
        );
    }

    // ========================================================
    // Test 6: New physical verification restores eligibility
    // ========================================================

    @Test
    void newVerificationRestoresEligibilityAfterMigration() {

        Movement movement = createMovement();

        MovementManifest manifest =
                createIssuedManifest(movement);

        MovementQualityVerification historicalVerification =
                completeVerification(
                        movement,
                        manifest
                );

        long originalRevision =
                currentOperationalRevision(movement);

        executeMigration();

        long revisedOperationalRevision =
                currentOperationalRevision(movement);

        assertEquals(
                originalRevision + 1,
                revisedOperationalRevision
        );

        assertFalse(
                isVerificationCurrent(manifest)
        );

        MovementQualityVerification newVerification =
                completeVerification(
                        movement,
                        manifest
                );

        assertNotEquals(
                historicalVerification.id(),
                newVerification.id()
        );

        assertEquals(
                revisedOperationalRevision,
                recordedVerificationRevision(
                        newVerification
                )
        );

        assertEquals(
                originalRevision,
                recordedVerificationRevision(
                        historicalVerification
                )
        );

        assertEquals(
                2L,
                verificationCount(manifest)
        );

        assertTrue(
                isVerificationCurrent(manifest)
        );
    }

    // ========================================================
    // Test 7: Repeated execution without new verification
    // does not increment the revision again
    // ========================================================

    @Test
    void repeatedMigrationDoesNotIncrementAlreadyResetRevision() {

        Movement movement = createMovement();

        MovementManifest manifest =
                createIssuedManifest(movement);

        completeVerification(
                movement,
                manifest
        );

        long originalRevision =
                currentOperationalRevision(movement);

        executeMigration();

        long resetRevision =
                currentOperationalRevision(movement);

        assertEquals(
                originalRevision + 1,
                resetRevision
        );

        executeMigration();

        assertEquals(
                resetRevision,
                currentOperationalRevision(movement)
        );

        assertEquals(
                1L,
                verificationCount(manifest)
        );

        assertFalse(
                isVerificationCurrent(manifest)
        );
    }
}
