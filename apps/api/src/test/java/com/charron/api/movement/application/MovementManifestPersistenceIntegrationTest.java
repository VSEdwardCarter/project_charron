package com.charron.api.movement.application;

import com.charron.api.support.OrganizationTestFixture;
import org.springframework.jdbc.core.JdbcTemplate;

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
class MovementManifestPersistenceIntegrationTest {

    private UUID organizationId;

    @Autowired
    private JdbcTemplate jdbcTemplate;


    @Autowired
    private MovementManifestService service;

    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementManifestRepository manifestRepository;

    private Movement movement;

    @BeforeEach
    void setUp() {
        organizationId = OrganizationTestFixture.create(jdbcTemplate);

        movement = createMovement();

        movementRepository.save(organizationId, movement);
    }

    private Movement createMovement() {

        return Movement.plan(
                "TEST-MANIFEST-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-02T08:00:00Z")
        );
    }

    @Test
    void generatesAndPersistsFirstManifest() {

        MovementManifest generated =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest persisted =
                manifestRepository.findById(organizationId, generated.id())
                        .orElseThrow();

        assertEquals(1, generated.version());
        assertEquals(generated, persisted);
    }

    @Test
    void allocatesSequentialManifestVersions() {

        MovementManifest first =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest second =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest third =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(1, first.version());
        assertEquals(2, second.version());
        assertEquals(3, third.version());

        assertEquals(
                3,
                manifestRepository.findLatestVersion(
                        organizationId,
                        movement.id()
                )
        );
    }

    @Test
    void preservesPreviouslyGeneratedManifests() {

        MovementManifest first =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest second =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(
                first,
                manifestRepository.findByMovementIdAndVersion(
                        organizationId,
                        movement.id(),
                        1
                ).orElseThrow()
        );

        assertEquals(
                second,
                manifestRepository.findByMovementIdAndVersion(
                        organizationId,
                        movement.id(),
                        2
                ).orElseThrow()
        );

        assertNotEquals(first.id(), second.id());
    }

    @Test
    void retrievesLatestGeneratedManifest() {

        service.generateAndPersist(organizationId, movement.id());

        MovementManifest latest =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(
                latest,
                manifestRepository.findLatestByMovementId(
                        organizationId,
                        movement.id()
                ).orElseThrow()
        );
    }

    @Test
    void retrievesCompleteManifestHistory() {

        MovementManifest first =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest second =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest third =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(
                List.of(third, second, first),
                manifestRepository.findByMovementId(
                        organizationId,
                        movement.id()
                )
        );
    }

    @Test
    void allocatesVersionsIndependentlyForEachMovement() {

        Movement otherMovement = createMovement();

        movementRepository.save(organizationId, otherMovement);

        MovementManifest first =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest second =
                service.generateAndPersist(organizationId, movement.id());

        MovementManifest other =
                service.generateAndPersist(organizationId, otherMovement.id());

        assertEquals(1, first.version());
        assertEquals(2, second.version());
        assertEquals(1, other.version());

        assertEquals(
                2,
                manifestRepository.findLatestVersion(
                        organizationId,
                        movement.id()
                )
        );

        assertEquals(
                1,
                manifestRepository.findLatestVersion(
                        organizationId,
                        otherMovement.id()
                )
        );
    }

    @Test
    void draftGenerationDoesNotConsumeVersion() {

        MovementManifest draft =
                service.generateDraft(organizationId, movement.id());

        assertTrue(
                manifestRepository.findById(
                        organizationId,
                        draft.id()
                ).isEmpty()
        );

        assertEquals(
                0,
                manifestRepository.findLatestVersion(
                        organizationId,
                        movement.id()
                )
        );

        MovementManifest persisted =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(1, persisted.version());
    }

    @Test
    void draftGenerationDoesNotAdvanceExistingVersion() {

        service.generateAndPersist(organizationId, movement.id());

        service.generateDraft(organizationId, movement.id());
        service.generateDraft(organizationId, movement.id());

        assertEquals(
                1,
                manifestRepository.findLatestVersion(
                        organizationId,
                        movement.id()
                )
        );

        MovementManifest next =
                service.generateAndPersist(organizationId, movement.id());

        assertEquals(2, next.version());
    }
}
