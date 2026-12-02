package com.charron.api.movement.application;

import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.movement.domain.ManifestStatus;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementManifest;
import com.charron.api.movement.domain.MovementQualityVerification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class MovementQualityVerificationIntegrationTest {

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

    private Movement movement;

    private MovementManifest manifest;

    private final UUID reviewerId = UUID.randomUUID();

    private final UUID manifestActorId = UUID.randomUUID();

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
                "TEST-QAQC-INT-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        manifest = manifestService.generateAndPersist(
                organizationId,
                movement.id()
        );
    }

    @Test
    void persistsCompletedVerificationForIssuedManifest() {

        issueManifest(manifest);

        MovementQualityVerification verification =
                completeVerification(manifest);

        var history = verificationService.getHistory(
                organizationId,
                movement.id(),
                manifest.id()
        );

        assertEquals(1, history.size());

        assertEquals(
                verification,
                history.getFirst()
        );

        assertEquals(
                reviewerId,
                history.getFirst().reviewerId()
        );

        assertTrue(
                verificationRepository.existsByManifestId(
                        organizationId,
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
    }

    @Test
    void rejectsDraftManifestWithoutPersistingVerification() {

        assertThrows(
                ManifestLifecycleConflictException.class,
                () -> completeVerification(manifest)
        );

        assertFalse(
                verificationRepository.existsByManifestId(
                        organizationId,
                        manifest.id()
                )
        );
    }

    @Test
    void rejectsReviewedButUnissuedManifest() {

        lifecycleService.review(
                organizationId,
                manifest.id(),
                manifestActorId,
                "Reviewed for integration test"
        );

        assertThrows(
                ManifestLifecycleConflictException.class,
                () -> completeVerification(manifest)
        );

        assertFalse(
                verificationRepository.existsByManifestId(
                        organizationId,
                        manifest.id()
                )
        );
    }

    @Test
    void rejectsStaleIssuedManifest() {

        issueManifest(manifest);

        jdbcTemplate.update(
                """
                UPDATE movements
                SET destination = ?
                WHERE id = ?
                """,
                "Houston, TX",
                movement.id()
        );

        assertFalse(
                manifestService.assessFreshness(
                        organizationId,
                        manifest.id()
                ).isCurrent()
        );

        assertThrows(
                ManifestFreshnessConflictException.class,
                () -> completeVerification(manifest)
        );

        assertFalse(
                verificationRepository.existsByManifestId(
                        organizationId,
                        manifest.id()
                )
        );
    }

    @Test
    void preservesVerificationAfterManifestSupersession() {

        issueManifest(manifest);

        var originalVerification =
                completeVerification(manifest);

        var replacement =
                manifestService.generateAndPersist(
                        organizationId,
                        movement.id()
                );

        issueManifest(replacement);

        assertEquals(
                ManifestStatus.SUPERSEDED,
                lifecycleService.getLifecycle(
                        organizationId,
                        manifest.id()
                ).status()
        );

        var history = verificationService.getHistory(
                organizationId,
                movement.id(),
                manifest.id()
        );

        assertEquals(1, history.size());

        assertEquals(
                originalVerification,
                history.getFirst()
        );

        assertThrows(
                ManifestLifecycleConflictException.class,
                () -> completeVerification(manifest)
        );
    }

    @Test
    void replacementManifestRequiresIndependentVerification() {

        issueManifest(manifest);

        completeVerification(manifest);

        var replacement =
                manifestService.generateAndPersist(
                        organizationId,
                        movement.id()
                );

        issueManifest(replacement);

        assertTrue(
                verificationRepository.existsByManifestId(
                        organizationId,
                        manifest.id()
                )
        );

        assertFalse(
                verificationRepository.existsByManifestId(
                        organizationId,
                        replacement.id()
                )
        );

        completeVerification(replacement);

        assertTrue(
                verificationRepository.existsByManifestId(
                        organizationId,
                        replacement.id()
                )
        );
    }

    @Test
    void rejectsIncompleteVerificationWithoutPersistence() {

        issueManifest(manifest);

        long expectedRevision =
                currentOperationalRevision();

        assertThrows(
                IllegalArgumentException.class,
                () -> verificationService.complete(
                        organizationId,
                        movement.id(),
                        manifest.id(),
                        reviewerId,
                        expectedRevision,
                        true,
                        true,
                        true,
                        true,
                        false,
                        true,
                        "Incomplete inspection"
                )
        );

        assertFalse(
                verificationRepository.existsByManifestId(
                        organizationId,
                        manifest.id()
                )
        );
    }

    private void issueManifest(MovementManifest target) {

        lifecycleService.review(
                organizationId,
                target.id(),
                manifestActorId,
                "Integration test review"
        );

        lifecycleService.issue(
                organizationId,
                target.id(),
                manifestActorId,
                "Integration test issuance"
        );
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

    private MovementQualityVerification completeVerification(
            MovementManifest target
    ) {

        long expectedRevision =
                currentOperationalRevision();

        return verificationService.complete(
                organizationId,
                movement.id(),
                target.id(),
                reviewerId,
                expectedRevision,
                true, true, true,
                true, true, true,
                "Integration test verification"
        );
    }
}
