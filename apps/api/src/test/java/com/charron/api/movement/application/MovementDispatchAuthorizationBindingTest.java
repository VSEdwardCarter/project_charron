package com.charron.api.movement.application;

import com.charron.api.movement.domain.ManifestStatus;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementDispatchAuthorization;
import com.charron.api.movement.domain.MovementManifest;
import com.charron.api.movement.domain.MovementStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.InOrder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MovementDispatchAuthorizationBindingTest {

    private final UUID organizationId = UUID.randomUUID();

    private MovementRepository movementRepository;

    private MovementManifestRepository manifestRepository;

    private ManifestLifecycleService lifecycleService;

    private DispatchAssessmentService assessmentService;

    private MovementDispatchAuthorizationRepository
            authorizationRepository;

    private MovementDispatchAuthorizationService service;

    private Movement movement;

    private MovementManifest manifest;

    private MovementDispatchAuthorization authorization;

    private UUID movementId;

    private UUID manifestId;

    private UUID authorizationId;

    private UUID authorizedBy;

    private static final long OPERATIONAL_REVISION = 12L;

    // ========================================================
    // Test fixture
    // ========================================================

    @BeforeEach
    void setUp() {

        movementRepository =
                mock(MovementRepository.class);

        manifestRepository =
                mock(MovementManifestRepository.class);

        lifecycleService =
                mock(
                        ManifestLifecycleService.class,
                        RETURNS_DEEP_STUBS
                );

        assessmentService =
                mock(DispatchAssessmentService.class);

        authorizationRepository =
                mock(
                        MovementDispatchAuthorizationRepository.class
                );

        service = new MovementDispatchAuthorizationService(
                movementRepository,
                manifestRepository,
                lifecycleService,
                assessmentService,
                authorizationRepository
        );

        movementId = UUID.randomUUID();
        manifestId = UUID.randomUUID();
        authorizationId = UUID.randomUUID();
        authorizedBy = UUID.randomUUID();

        movement = mock(Movement.class);

        when(movement.id())
                .thenReturn(movementId);

        when(movement.status())
                .thenReturn(MovementStatus.PLANNED);

        manifest = mock(MovementManifest.class);

        when(manifest.id())
                .thenReturn(manifestId);

        authorization = createAuthorization(
                authorizationId,
                movementId,
                manifestId,
                OPERATIONAL_REVISION,
                Instant.parse("2026-12-01T07:00:00Z")
        );

        configureMovement();
        configureIssuedManifest();
        configureReadyAssessment();
        configureAuthorization(authorization);
    }

    // ========================================================
    // Fixture helpers
    // ========================================================

    private void configureMovement() {

        when(
                movementRepository.findByIdForUpdate(
                        organizationId,
                        movementId
                )
        ).thenReturn(
                Optional.of(movement)
        );

        when(
                movementRepository.findOperationalRevision(
                        organizationId,
                        movementId
                )
        ).thenReturn(
                Optional.of(OPERATIONAL_REVISION)
        );
    }

    private void configureIssuedManifest() {

        when(
                manifestRepository.findByMovementId(
                        organizationId,
                        movementId
                )
        ).thenReturn(
                List.of(manifest)
        );

        when(
                lifecycleService
                        .getLifecycle(organizationId, manifestId)
                        .status()
        ).thenReturn(
                ManifestStatus.ISSUED
        );
    }

    private void configureReadyAssessment() {

        when(
                assessmentService.assess(organizationId, movementId)
        ).thenReturn(
                new DispatchAssessment(
                        movementId,
                        List.of()
                )
        );
    }

    private void configureBlockingAssessment() {

        when(
                assessmentService.assess(organizationId, movementId)
        ).thenReturn(
                new DispatchAssessment(
                        movementId,
                        List.of(
                                new DispatchAssessment.Finding(
                                        "QUALITY_VERIFICATION_REQUIRED",
                                        DispatchAssessment.Severity.BLOCKER,
                                        "Physical verification is required"
                                )
                        )
                )
        );
    }

    private MovementDispatchAuthorization createAuthorization(
            UUID id,
            UUID targetMovementId,
            UUID targetManifestId,
            long operationalRevision,
            Instant authorizedAt
    ) {

        return new MovementDispatchAuthorization(
                id,
                targetMovementId,
                targetManifestId,
                authorizedBy,
                operationalRevision,
                authorizedAt,
                "Dispatch execution review"
        );
    }

    private void configureAuthorization(
            MovementDispatchAuthorization record
    ) {

        when(
                authorizationRepository.findById(
                        organizationId,
                        record.id()
                )
        ).thenReturn(
                Optional.of(record)
        );
    }

    private MovementDispatchAuthorization validateAuthorization() {

        return service.requireCurrentAuthorization(
                organizationId,
                movementId,
                authorizationId,
                OPERATIONAL_REVISION
        );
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
                expectedCode,
                exception.getCode()
        );

        assertEquals(
                movementId,
                exception.getMovementId()
        );

        verify(authorizationRepository, never())
                .save(eq(organizationId), any());

        return exception;
    }

    // ========================================================
    // Test 1: Exact current authorization
    // ========================================================

    @Test
    void acceptsExactCurrentAuthorization() {

        MovementDispatchAuthorization result =
                validateAuthorization();

        assertEquals(
                authorization,
                result
        );

        assertEquals(
                authorizationId,
                result.id()
        );

        verify(authorizationRepository)
                .findById(organizationId, authorizationId);

        verify(assessmentService)
                .assess(organizationId, movementId);

        verify(authorizationRepository, never())
                .save(eq(organizationId), any());

        verify(authorizationRepository, never())
                .findForOperationalRevision(
                        eq(organizationId),
                        any(),
                        any(),
                        anyLong()
                );
    }

    // ========================================================
    // Test 2: Do not substitute a newer valid authorization
    // ========================================================

    @Test
    void acceptsSelectedOlderAuthorizationAtCurrentRevision() {

        MovementDispatchAuthorization newerAuthorization =
                createAuthorization(
                        UUID.randomUUID(),
                        movementId,
                        manifestId,
                        OPERATIONAL_REVISION,
                        Instant.parse("2026-12-01T08:00:00Z")
                );

        configureAuthorization(newerAuthorization);

        when(
                authorizationRepository.findForOperationalRevision(
                        organizationId,
                        movementId,
                        manifestId,
                        OPERATIONAL_REVISION
                )
        ).thenReturn(
                Optional.of(newerAuthorization)
        );

        MovementDispatchAuthorization result =
                validateAuthorization();

        assertEquals(
                authorization,
                result
        );

        assertNotEquals(
                newerAuthorization.id(),
                result.id()
        );

        verify(authorizationRepository)
                .findById(organizationId, authorizationId);

        verify(authorizationRepository, never())
                .findById(organizationId, newerAuthorization.id());

        verify(authorizationRepository, never())
                .findForOperationalRevision(
                        eq(organizationId),
                        any(),
                        any(),
                        anyLong()
                );
    }

    // ========================================================
    // Test 3: Unknown authorization identifier
    // ========================================================

    @Test
    void rejectsUnknownAuthorizationIdentifier() {

        when(
                authorizationRepository.findById(
                        organizationId,
                        authorizationId
                )
        ).thenReturn(
                Optional.empty()
        );

        assertConflict(
                "DISPATCH_AUTHORIZATION_NOT_FOUND",
                this::validateAuthorization
        );

        verifyNoInteractions(assessmentService);
    }

    // ========================================================
    // Test 4: Authorization belongs to another movement
    // ========================================================

    @Test
    void rejectsAuthorizationBelongingToAnotherMovement() {

        MovementDispatchAuthorization foreignAuthorization =
                createAuthorization(
                        authorizationId,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        OPERATIONAL_REVISION,
                        Instant.parse("2026-12-01T07:00:00Z")
                );

        configureAuthorization(foreignAuthorization);

        assertConflict(
                "DISPATCH_AUTHORIZATION_NOT_FOUND",
                this::validateAuthorization
        );

        verifyNoInteractions(assessmentService);
    }

    // ========================================================
    // Test 5: Expected operational revision changed
    // ========================================================

    @Test
    void rejectsChangedOperationalRevisionBeforeAuthorizationLookup() {

        when(
                movementRepository.findOperationalRevision(
                        organizationId,
                        movementId
                )
        ).thenReturn(
                Optional.of(OPERATIONAL_REVISION + 1)
        );

        assertConflict(
                "OPERATIONAL_REVISION_CHANGED",
                this::validateAuthorization
        );

        verifyNoInteractions(
                authorizationRepository,
                assessmentService
        );
    }

    // ========================================================
    // Test 6: Selected authorization revision is outdated
    // ========================================================

    @Test
    void rejectsAuthorizationFromEarlierOperationalRevision() {

        MovementDispatchAuthorization staleAuthorization =
                createAuthorization(
                        authorizationId,
                        movementId,
                        manifestId,
                        OPERATIONAL_REVISION - 1,
                        Instant.parse("2026-12-01T07:00:00Z")
                );

        configureAuthorization(staleAuthorization);

        assertConflict(
                "DISPATCH_AUTHORIZATION_STALE",
                this::validateAuthorization
        );

        verifyNoInteractions(assessmentService);
    }

    // ========================================================
    // Test 7: Selected authorization manifest is outdated
    // ========================================================

    @Test
    void rejectsAuthorizationForPreviousManifest() {

        MovementDispatchAuthorization staleAuthorization =
                createAuthorization(
                        authorizationId,
                        movementId,
                        UUID.randomUUID(),
                        OPERATIONAL_REVISION,
                        Instant.parse("2026-12-01T07:00:00Z")
                );

        configureAuthorization(staleAuthorization);

        assertConflict(
                "DISPATCH_AUTHORIZATION_STALE",
                this::validateAuthorization
        );

        verifyNoInteractions(assessmentService);
    }

    // ========================================================
    // Test 8: Readiness blockers override authorization
    // ========================================================

    @Test
    void rejectsSelectedAuthorizationWhenReadinessIsBlocked() {

        configureBlockingAssessment();

        DispatchAuthorizationConflictException exception =
                assertConflict(
                        "DISPATCH_READINESS_BLOCKED",
                        this::validateAuthorization
                );

        assertTrue(
                exception.getMessage().contains(
                        "QUALITY_VERIFICATION_REQUIRED"
                )
        );

        verify(authorizationRepository)
                .findById(organizationId, authorizationId);

        verify(assessmentService)
                .assess(organizationId, movementId);
    }

    // ========================================================
    // Test 9: No currently issued manifest
    // ========================================================

    @Test
    void rejectsExecutionWithoutIssuedManifest() {

        when(
                lifecycleService
                        .getLifecycle(organizationId, manifestId)
                        .status()
        ).thenReturn(
                ManifestStatus.DRAFT
        );

        assertConflict(
                "MANIFEST_NOT_ISSUED",
                this::validateAuthorization
        );

        verifyNoInteractions(
                authorizationRepository,
                assessmentService
        );
    }

    // ========================================================
    // Test 10: Multiple issued manifests
    // ========================================================

    @Test
    void rejectsExecutionWithMultipleIssuedManifests() {

        UUID secondManifestId = UUID.randomUUID();

        MovementManifest secondManifest =
                mock(MovementManifest.class);

        when(secondManifest.id())
                .thenReturn(secondManifestId);

        when(
                manifestRepository.findByMovementId(
                        organizationId,
                        movementId
                )
        ).thenReturn(
                List.of(manifest, secondManifest)
        );

        when(
                lifecycleService
                        .getLifecycle(organizationId, secondManifestId)
                        .status()
        ).thenReturn(
                ManifestStatus.ISSUED
        );

        assertConflict(
                "MANIFEST_ISSUANCE_CONFLICT",
                this::validateAuthorization
        );

        verifyNoInteractions(
                authorizationRepository,
                assessmentService
        );
    }

    // ========================================================
    // Test 11: Movement is not planned
    // ========================================================

    @Test
    void rejectsExecutionForNonPlannedMovement() {

        when(movement.status())
                .thenReturn(MovementStatus.DISPATCHED);

        assertConflict(
                "MOVEMENT_NOT_PLANNED",
                this::validateAuthorization
        );

        verifyNoInteractions(
                manifestRepository,
                authorizationRepository,
                assessmentService
        );
    }

    // ========================================================
    // Test 12: Movement does not exist
    // ========================================================

    @Test
    void rejectsExecutionForUnknownMovement() {

        when(
                movementRepository.findByIdForUpdate(
                        organizationId,
                        movementId
                )
        ).thenReturn(
                Optional.empty()
        );

        assertThrows(
                MovementNotFoundException.class,
                this::validateAuthorization
        );

        verifyNoInteractions(
                manifestRepository,
                authorizationRepository,
                assessmentService
        );
    }

    // ========================================================
    // Test 13: Null authorization identifier
    // ========================================================

    @Test
    void rejectsNullAuthorizationIdentifier() {

        assertThrows(
                NullPointerException.class,
                () -> service.requireCurrentAuthorization(
                        organizationId,
                        movementId,
                        null,
                        OPERATIONAL_REVISION
                )
        );

        verifyNoInteractions(
                movementRepository,
                manifestRepository,
                authorizationRepository,
                assessmentService
        );
    }

    // ========================================================
    // Test 14: Null movement identifier
    // ========================================================

    @Test
    void rejectsNullMovementIdentifier() {

        assertThrows(
                NullPointerException.class,
                () -> service.requireCurrentAuthorization(
                        organizationId,
                        null,
                        authorizationId,
                        OPERATIONAL_REVISION
                )
        );

        verifyNoInteractions(
                movementRepository,
                manifestRepository,
                authorizationRepository,
                assessmentService
        );
    }

    // ========================================================
    // Test 15: Negative operational revision
    // ========================================================

    @Test
    void rejectsNegativeOperationalRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.requireCurrentAuthorization(
                        organizationId,
                        movementId,
                        authorizationId,
                        -1L
                )
        );

        verifyNoInteractions(
                movementRepository,
                manifestRepository,
                authorizationRepository,
                assessmentService
        );
    }

    // ========================================================
    // Test 16: Validation order under movement lock
    // ========================================================

    @Test
    void locksMovementBeforeValidatingSelectedAuthorization() {

        MovementDispatchAuthorization result =
                validateAuthorization();

        assertEquals(
                authorization,
                result
        );

        InOrder order = inOrder(
                movementRepository,
                manifestRepository,
                lifecycleService,
                authorizationRepository,
                assessmentService
        );

        order.verify(movementRepository)
                .findByIdForUpdate(organizationId, movementId);

        order.verify(manifestRepository)
                .findByMovementId(organizationId, movementId);

        order.verify(lifecycleService)
                .getLifecycle(organizationId, manifestId);

        order.verify(movementRepository)
                .findOperationalRevision(organizationId, movementId);

        order.verify(authorizationRepository)
                .findById(organizationId, authorizationId);

        order.verify(assessmentService)
                .assess(organizationId, movementId);

        verify(movementRepository, never())
                .updateStatus(
                        eq(organizationId),
                        any(),
                        any(),
                        any(),
                        any()
                );

        verify(authorizationRepository, never())
                .save(eq(organizationId), any());
    }
}
