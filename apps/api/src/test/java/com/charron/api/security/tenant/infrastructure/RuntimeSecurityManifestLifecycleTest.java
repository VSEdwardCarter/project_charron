package com.charron.api.security.tenant.infrastructure;

import com.charron.api.movement.application.ManifestLifecycleConflictException;
import com.charron.api.movement.application.ManifestLifecycleEventRepository;
import com.charron.api.movement.application.ManifestLifecycleService;
import com.charron.api.movement.application.MovementManifestRepository;
import com.charron.api.movement.application.MovementManifestService;
import com.charron.api.movement.application.MovementRepository;
import com.charron.api.movement.domain.ManifestLifecycleEvent;
import com.charron.api.movement.domain.ManifestStatus;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementManifest;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test"
})
class RuntimeSecurityManifestLifecycleTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementManifestRepository manifestRepository;

    @Autowired
    private ManifestLifecycleEventRepository eventRepository;

    @Autowired
    private MovementManifestService manifestService;

    @Autowired
    private ManifestLifecycleService lifecycleService;

    private JdbcTemplate adminJdbcTemplate;

    private UUID organizationId;
    private UUID actorId;

    private TenantContext tenantContext;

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
                OrganizationTestFixture.create(
                        adminJdbcTemplate
                );

        actorId = UUID.randomUUID();

        tenantContext = new TenantContext(
                actorId,
                organizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbcTemplate == null
                || organizationId == null) {

            return;
        }

        // Operational fixtures must have been rolled back.
        // Do not attempt to delete immutable history.

        for (String table : new String[]{
                "manifest_lifecycle_events",
                "movement_manifests",
                "movements"
        }) {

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
                    "Unexpected committed records in " + table
            );
        }

        OrganizationTestFixture.delete(
                adminJdbcTemplate,
                organizationId
        );
    }

    // ========================================================
    // Manifest generation
    // ========================================================

    @Test
    void runtimeCanGenerateAndPersistManifest() {

        inRollbackTransaction(() -> {

            Movement movement = createMovement();

            MovementManifest manifest =
                    generateManifest(movement);

            assertEquals(1, manifest.version());

            assertEquals(
                    movement.id(),
                    manifest.movementId()
            );

            assertTrue(
                    manifestRepository.findById(
                            organizationId,
                            manifest.id()
                    ).isPresent()
            );

            assertEquals(
                    ManifestStatus.DRAFT,
                    lifecycleService.getLifecycle(
                            organizationId,
                            manifest.id()
                    ).status()
            );

            assertEquals(
                    organizationId,
                    jdbcTemplate.queryForObject("""
                            SELECT organization_id
                            FROM movement_manifests
                            WHERE id = ?
                            """,
                            UUID.class,
                            manifest.id()
                    )
            );
        });
    }

    // ========================================================
    // Manifest review
    // ========================================================

    @Test
    void runtimeCanReviewManifest() {

        inRollbackTransaction(() -> {

            Movement movement = createMovement();

            MovementManifest manifest =
                    generateManifest(movement);

            assertEquals(
                    ManifestStatus.REVIEWED,
                    lifecycleService.review(
                            organizationId,
                            manifest.id(),
                            actorId,
                            "Restricted-runtime review"
                    ).status()
            );

            assertEquals(
                    1,
                    eventRepository.findByManifestId(
                            organizationId,
                            manifest.id()
                    ).size()
            );

            assertEquals(
                    ManifestStatus.REVIEWED,
                    lifecycleService.getLifecycle(
                            organizationId,
                            manifest.id()
                    ).status()
            );

            assertEquals(
                    organizationId,
                    jdbcTemplate.queryForObject("""
                            SELECT organization_id
                            FROM manifest_lifecycle_events
                            WHERE manifest_id = ?
                            """,
                            UUID.class,
                            manifest.id()
                    )
            );
        });
    }

    // ========================================================
    // Manifest issuance
    // ========================================================

    @Test
    void runtimeCanIssueReviewedManifest() {

        inRollbackTransaction(() -> {

            Movement movement = createMovement();

            MovementManifest manifest =
                    generateReviewedManifest(movement);

            assertEquals(
                    ManifestStatus.ISSUED,
                    lifecycleService.issue(
                            organizationId,
                            manifest.id(),
                            actorId,
                            "Restricted-runtime issuance"
                    ).status()
            );

            assertEquals(
                    2,
                    eventRepository.findByManifestId(
                            organizationId,
                            manifest.id()
                    ).size()
            );

            assertEquals(
                    ManifestStatus.ISSUED,
                    lifecycleService.getLifecycle(
                            organizationId,
                            manifest.id()
                    ).status()
            );
        });
    }

    // ========================================================
    // Version supersession
    // ========================================================

    @Test
    void runtimeCanSupersedePreviouslyIssuedManifest() {

        inRollbackTransaction(() -> {

            Movement movement = createMovement();

            MovementManifest first =
                    generateIssuedManifest(movement);

            MovementManifest second =
                    generateReviewedManifest(movement);

            assertEquals(1, first.version());
            assertEquals(2, second.version());

            assertEquals(
                    ManifestStatus.ISSUED,
                    lifecycleService.issue(
                            organizationId,
                            second.id(),
                            actorId,
                            "Issue replacement manifest"
                    ).status()
            );

            assertEquals(
                    ManifestStatus.SUPERSEDED,
                    lifecycleService.getLifecycle(
                            organizationId,
                            first.id()
                    ).status()
            );

            assertEquals(
                    ManifestStatus.ISSUED,
                    lifecycleService.getLifecycle(
                            organizationId,
                            second.id()
                    ).status()
            );

            assertEquals(
                    3,
                    eventRepository.findByManifestId(
                            organizationId,
                            first.id()
                    ).size()
            );

            assertEquals(
                    2,
                    eventRepository.findByManifestId(
                            organizationId,
                            second.id()
                    ).size()
            );

            long issuedCount =
                    manifestRepository.findByMovementId(
                                    organizationId,
                                    movement.id()
                            )
                            .stream()
                            .filter(manifest ->
                                    lifecycleService.getLifecycle(
                                            organizationId,
                                            manifest.id()
                                    ).isIssued()
                            )
                            .count();

            assertEquals(1L, issuedCount);
        });
    }

    // ========================================================
    // Application lifecycle constraints
    // ========================================================

    @Test
    void runtimeCannotIssueUnreviewedManifest() {

        inRollbackTransaction(() -> {

            Movement movement = createMovement();

            MovementManifest manifest =
                    generateManifest(movement);

            assertThrows(
                    ManifestLifecycleConflictException.class,
                    () -> lifecycleService.issue(
                            organizationId,
                            manifest.id(),
                            actorId,
                            "Invalid issuance"
                    )
            );

            assertEquals(
                    0,
                    eventRepository.findByManifestId(
                            organizationId,
                            manifest.id()
                    ).size()
            );
        });
    }

    @Test
    void runtimeCannotReviewManifestTwice() {

        inRollbackTransaction(() -> {

            Movement movement = createMovement();

            MovementManifest manifest =
                    generateReviewedManifest(movement);

            assertThrows(
                    ManifestLifecycleConflictException.class,
                    () -> lifecycleService.review(
                            organizationId,
                            manifest.id(),
                            actorId,
                            "Duplicate review"
                    )
            );

            assertEquals(
                    1,
                    eventRepository.findByManifestId(
                            organizationId,
                            manifest.id()
                    ).size()
            );
        });
    }

    @Test
    void runtimeCannotIssueManifestTwice() {

        inRollbackTransaction(() -> {

            Movement movement = createMovement();

            MovementManifest manifest =
                    generateIssuedManifest(movement);

            assertThrows(
                    ManifestLifecycleConflictException.class,
                    () -> lifecycleService.issue(
                            organizationId,
                            manifest.id(),
                            actorId,
                            "Duplicate issuance"
                    )
            );

            assertEquals(
                    2,
                    eventRepository.findByManifestId(
                            organizationId,
                            manifest.id()
                    ).size()
            );
        });
    }

    // ========================================================
    // Database lifecycle constraints
    // ========================================================

    @Test
    void databaseRejectsDuplicateIssuance() {

        assertSqlState("23514", () ->
                inRollbackTransaction(() -> {

                    Movement movement = createMovement();

                    MovementManifest manifest =
                            generateIssuedManifest(movement);

                    eventRepository.save(
                            organizationId,
                            new ManifestLifecycleEvent(
                                    UUID.randomUUID(),
                                    manifest.id(),
                                    ManifestStatus.REVIEWED,
                                    ManifestStatus.ISSUED,
                                    actorId,
                                    Instant.now().truncatedTo(
                                            ChronoUnit.MICROS
                                    ),
                                    "Direct duplicate issuance"
                            )
                    );
                })
        );
    }

    @Test
    void databaseRejectsCompetingActiveIssuedManifest() {

        assertSqlState("23514", () ->
                inRollbackTransaction(() -> {

                    Movement movement = createMovement();

                    generateIssuedManifest(movement);

                    MovementManifest second =
                            generateReviewedManifest(movement);

                    eventRepository.save(
                            organizationId,
                            new ManifestLifecycleEvent(
                                    UUID.randomUUID(),
                                    second.id(),
                                    ManifestStatus.REVIEWED,
                                    ManifestStatus.ISSUED,
                                    actorId,
                                    Instant.now().truncatedTo(
                                            ChronoUnit.MICROS
                                    ),
                                    "Direct competing issuance"
                            )
                    );
                })
        );
    }

    // ========================================================
    // Historical record privileges
    // ========================================================

    @Test
    void runtimeCannotUpdateManifestSnapshot() {

        assertSqlState("42501", () ->
                inRollbackTransaction(() -> {

                    Movement movement = createMovement();

                    MovementManifest manifest =
                            generateManifest(movement);

                    jdbcTemplate.update("""
                            UPDATE movement_manifests
                            SET snapshot = '{}'::jsonb
                            WHERE id = ?
                            """,
                            manifest.id()
                    );
                })
        );
    }

    @Test
    void runtimeCannotDeleteManifestSnapshot() {

        assertSqlState("42501", () ->
                inRollbackTransaction(() -> {

                    Movement movement = createMovement();

                    MovementManifest manifest =
                            generateManifest(movement);

                    jdbcTemplate.update("""
                            DELETE FROM movement_manifests
                            WHERE id = ?
                            """,
                            manifest.id()
                    );
                })
        );
    }

    @Test
    void runtimeCannotUpdateLifecycleEvent() {

        assertSqlState("42501", () ->
                inRollbackTransaction(() -> {

                    Movement movement = createMovement();

                    MovementManifest manifest =
                            generateReviewedManifest(movement);

                    jdbcTemplate.update("""
                            UPDATE manifest_lifecycle_events
                            SET remarks = 'Unauthorized mutation'
                            WHERE manifest_id = ?
                            """,
                            manifest.id()
                    );
                })
        );
    }

    @Test
    void runtimeCannotDeleteLifecycleEvent() {

        assertSqlState("42501", () ->
                inRollbackTransaction(() -> {

                    Movement movement = createMovement();

                    MovementManifest manifest =
                            generateReviewedManifest(movement);

                    jdbcTemplate.update("""
                            DELETE FROM manifest_lifecycle_events
                            WHERE manifest_id = ?
                            """,
                            manifest.id()
                    );
                })
        );
    }

    // ========================================================
    // Operational helpers
    // ========================================================

    private Movement createMovement() {

        Movement movement = Movement.plan(
                "TEST-RUNTIME-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2027-01-01T08:00:00Z"),
                Instant.parse("2027-01-02T08:00:00Z")
        );

        movementRepository.save(
                organizationId,
                movement
        );

        return movement;
    }

    private MovementManifest generateManifest(
            Movement movement
    ) {

        return manifestService.generateAndPersist(
                organizationId,
                movement.id()
        );
    }

    private MovementManifest generateReviewedManifest(
            Movement movement
    ) {

        MovementManifest manifest =
                generateManifest(movement);

        lifecycleService.review(
                organizationId,
                manifest.id(),
                actorId,
                "Test review"
        );

        return manifest;
    }

    private MovementManifest generateIssuedManifest(
            Movement movement
    ) {

        MovementManifest manifest =
                generateReviewedManifest(movement);

        lifecycleService.issue(
                organizationId,
                manifest.id(),
                actorId,
                "Test issuance"
        );

        return manifest;
    }

    // ========================================================
    // Rollback-only transaction boundary
    // ========================================================

    private void inRollbackTransaction(
            Runnable operation
    ) {

        TenantContextHolder.establish(tenantContext);

        try {

            TransactionTemplate template =
                    new TransactionTemplate(
                            transactionManager
                    );

            template.setIsolationLevel(
                    TransactionDefinition.ISOLATION_READ_COMMITTED
            );

            template.executeWithoutResult(status -> {

                status.setRollbackOnly();

                operation.run();
            });

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // SQL error validation
    // ========================================================

    private void assertSqlState(
            String expectedState,
            Runnable operation
    ) {

        DataAccessException exception = assertThrows(
                DataAccessException.class,
                operation::run
        );

        Throwable cause = exception;

        while (cause != null) {

            if (cause instanceof SQLException sqlException) {

                assertEquals(
                        expectedState,
                        sqlException.getSQLState(),
                        sqlException.getMessage()
                );

                return;
            }

            cause = cause.getCause();
        }

        fail("Expected underlying SQLException", exception);
    }
}