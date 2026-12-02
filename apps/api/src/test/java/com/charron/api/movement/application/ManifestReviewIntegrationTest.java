package com.charron.api.movement.application;

import com.charron.api.support.OrganizationTestFixture;
import org.springframework.jdbc.core.JdbcTemplate;

import com.charron.api.movement.domain.ManifestLifecycle;
import com.charron.api.movement.domain.ManifestLifecycleEvent;
import com.charron.api.movement.domain.ManifestStatus;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementManifest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class ManifestReviewIntegrationTest {

    private UUID organizationId;

    @Autowired
    private JdbcTemplate jdbcTemplate;


    @Autowired
    private MovementManifestService manifestService;

    @Autowired
    private ManifestLifecycleService lifecycleService;

    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementManifestRepository manifestRepository;

    @Autowired
    private ManifestLifecycleEventRepository eventRepository;

    private Movement movement;
    private MovementManifest manifest;

    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        organizationId = OrganizationTestFixture.create(jdbcTemplate);

        movement = Movement.plan(
                "TEST-REVIEW-" + UUID.randomUUID(),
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
    void generatedManifestInitiallyHasDraftStatus() {

        ManifestLifecycle lifecycle =
                lifecycleService.getLifecycle(organizationId, manifest.id());

        assertEquals(
                ManifestStatus.DRAFT,
                lifecycle.status()
        );

        assertTrue(lifecycle.events().isEmpty());
    }

    @Test
    void reviewsPersistedManifest() {

        ManifestLifecycle reviewed =
                lifecycleService.review(
                        organizationId,
                        manifest.id(),
                        actorId,
                        "Manifest verified"
                );

        assertEquals(
                ManifestStatus.REVIEWED,
                reviewed.status()
        );

        assertEquals(1, reviewed.events().size());
    }

    @Test
    void persistsCompleteReviewEvent() {

        ManifestLifecycle reviewed =
                lifecycleService.review(
                        organizationId,
                        manifest.id(),
                        actorId,
                        "Cargo and equipment verified"
                );

        ManifestLifecycleEvent expected =
                reviewed.events().getFirst();

        ManifestLifecycleEvent persisted =
                eventRepository.findById(organizationId, expected.id())
                        .orElseThrow();

        assertEquals(expected, persisted);
        assertEquals(actorId, persisted.actorId());
        assertEquals(manifest.id(), persisted.manifestId());

        assertEquals(
                ManifestStatus.DRAFT,
                persisted.previousStatus()
        );

        assertEquals(
                ManifestStatus.REVIEWED,
                persisted.newStatus()
        );

        assertEquals(
                "Cargo and equipment verified",
                persisted.remarks()
        );
    }

    @Test
    void reconstructsReviewedStatusFromDatabase() {

        ManifestLifecycle reviewed =
                lifecycleService.review(
                        organizationId,
                        manifest.id(),
                        actorId,
                        null
                );

        ManifestLifecycle restored =
                lifecycleService.getLifecycle(organizationId, manifest.id());

        assertEquals(
                ManifestStatus.REVIEWED,
                restored.status()
        );

        assertEquals(
                reviewed.events(),
                restored.events()
        );

        assertEquals(
                reviewed.lastTransitionAt(),
                restored.lastTransitionAt()
        );
    }

    @Test
    void reviewPreservesOriginalManifestSnapshot() {

        lifecycleService.review(
                organizationId,
                manifest.id(),
                actorId,
                "Verified"
        );

        MovementManifest restored =
                manifestRepository.findById(organizationId, manifest.id())
                        .orElseThrow();

        assertEquals(manifest, restored);
    }

    @Test
    void reviewDoesNotConsumeManifestVersion() {

        lifecycleService.review(
                organizationId,
                manifest.id(),
                actorId,
                null
        );

        assertEquals(
                1,
                manifestRepository.findLatestVersion(
                        organizationId,
                        movement.id()
                )
        );

        assertEquals(
                1,
                manifestRepository.findByMovementId(
                        organizationId,
                        movement.id()
                ).size()
        );
    }

    @Test
    void rejectsRepeatedReview() {

        lifecycleService.review(
                organizationId,
                manifest.id(),
                actorId,
                null
        );

        assertThrows(
                ManifestLifecycleConflictException.class,
                () -> lifecycleService.review(
                        organizationId,
                        manifest.id(),
                        actorId,
                        "Repeated review"
                )
        );
    }

    @Test
    void maintainsIndependentLifecycleForEachVersion() {

        MovementManifest second =
                manifestService.generateAndPersist(
                        organizationId,
                        movement.id()
                );

        lifecycleService.review(
                organizationId,
                manifest.id(),
                actorId,
                null
        );

        assertEquals(
                ManifestStatus.REVIEWED,
                lifecycleService.getLifecycle(
                        organizationId,
                        manifest.id()
                ).status()
        );

        assertEquals(
                ManifestStatus.DRAFT,
                lifecycleService.getLifecycle(
                        organizationId,
                        second.id()
                ).status()
        );

        assertTrue(
                eventRepository.findByManifestId(
                        organizationId,
                        second.id()
                ).isEmpty()
        );
    }

    @Test
    void reviewDoesNotChangeMovementStatus() {

        lifecycleService.review(
                organizationId,
                manifest.id(),
                actorId,
                null
        );

        Movement restored =
                movementRepository.findById(organizationId, movement.id())
                        .orElseThrow();

        assertEquals(movement, restored);
    }

    @Test
    void preservesOptionalReviewRemarks() {

        lifecycleService.review(
                organizationId,
                manifest.id(),
                actorId,
                null
        );

        List<ManifestLifecycleEvent> events =
                eventRepository.findByManifestId(
                        organizationId,
                        manifest.id()
                );

        assertEquals(1, events.size());
        assertNull(events.getFirst().remarks());
    }
}
