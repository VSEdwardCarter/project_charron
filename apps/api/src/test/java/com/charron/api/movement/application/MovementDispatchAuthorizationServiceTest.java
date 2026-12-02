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

class MovementDispatchAuthorizationServiceTest {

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

    private UUID movementId;

    private UUID manifestId;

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
        authorizedBy = UUID.randomUUID();

        movement = mock(Movement.class);

        when(movement.id())
                .thenReturn(movementId);

        when(movement.status())
                .thenReturn(MovementStatus.PLANNED);

        manifest = mock(MovementManifest.class);

        when(manifest.id())
                .thenReturn(manifestId);

        configureMovement();
        configureIssuedManifest();
        configureReadyAssessment();
    }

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
                movementRepository.findById(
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

    private MovementDispatchAuthorization authorize() {

        return service.authorize(
                organizationId,
                movementId,
                manifestId,
                authorizedBy,
                OPERATIONAL_REVISION,
                "Dispatch review completed"
        );
    }

    private MovementDispatchAuthorization existingAuthorization(
            long revision
    ) {

        return new MovementDispatchAuthorization(
                UUID.randomUUID(),
                movementId,
                manifestId,
                authorizedBy,
                revision,
                Instant.parse("2026-12-01T08:00:00Z"),
                "Previously authorized"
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

        return exception;
    }

    // ========================================================
    // Successful authorization
    // ========================================================

    @Test
    void authorizesReadyMovementAtExpectedRevision() {

        MovementDispatchAuthorization authorization =
                authorize();

        assertNotNull(authorization.id());

        assertEquals(
                movementId,
                authorization.movementId()
        );

        assertEquals(
                manifestId,
                authorization.manifestId()
        );

        assertEquals(
                authorizedBy,
                authorization.authorizedBy()
        );

        assertEquals(
                OPERATIONAL_REVISION,
                authorization.operationalRevision()
        );

        assertNotNull(authorization.authorizedAt());

        assertEquals(
                "Dispatch review completed",
                authorization.remarks()
        );

        verify(authorizationRepository)
                .save(organizationId, authorization);
    }

    @Test
    void authorizationDoesNotChangeMovementStatus() {

        authorize();

        verify(movementRepository, never())
                .save(eq(organizationId), any());

        verify(movementRepository)
                .findByIdForUpdate(organizationId, movementId);

        verify(movementRepository)
                .findOperationalRevision(organizationId, movementId);

        verifyNoMoreInteractions(movementRepository);
    }

    @Test
    void locksMovementBeforeCheckingRevisionAndReadiness() {

        MovementDispatchAuthorization authorization =
                authorize();

        InOrder order = inOrder(
                movementRepository,
                manifestRepository,
                assessmentService,
                authorizationRepository
        );

        order.verify(movementRepository)
                .findByIdForUpdate(organizationId, movementId);

        order.verify(movementRepository)
                .findOperationalRevision(organizationId, movementId);

        order.verify(manifestRepository)
                .findByMovementId(organizationId, movementId);

        order.verify(assessmentService)
                .assess(organizationId, movementId);

        order.verify(authorizationRepository)
                .save(organizationId, authorization);
    }

    @Test
    void permitsAuthorizationWithNonBlockingFindings() {

        when(
                assessmentService.assess(organizationId, movementId)
        ).thenReturn(
                new DispatchAssessment(
                        movementId,
                        List.of(
                                new DispatchAssessment.Finding(
                                        "ADVISORY_WARNING",
                                        DispatchAssessment.Severity.WARNING,
                                        "Review advisory information"
                                ),
                                new DispatchAssessment.Finding(
                                        "OPERATIONAL_INFORMATION",
                                        DispatchAssessment.Severity.INFO,
                                        "Additional movement information"
                                )
                        )
                )
        );

        MovementDispatchAuthorization authorization =
                authorize();

        verify(authorizationRepository)
                .save(organizationId, authorization);
    }

    // ========================================================
    // Authorization input validation
    // ========================================================

    @Test
    void rejectsMissingMovementId() {

        assertThrows(
                NullPointerException.class,
                () -> service.authorize(
                        organizationId,
                        null,
                        manifestId,
                        authorizedBy,
                        OPERATIONAL_REVISION,
                        null
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsMissingExpectedManifestId() {

        assertThrows(
                NullPointerException.class,
                () -> service.authorize(
                        organizationId,
                        movementId,
                        null,
                        authorizedBy,
                        OPERATIONAL_REVISION,
                        null
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsMissingAuthorizingIndividual() {

        assertThrows(
                NullPointerException.class,
                () -> service.authorize(
                        organizationId,
                        movementId,
                        manifestId,
                        null,
                        OPERATIONAL_REVISION,
                        null
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsNegativeExpectedRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.authorize(
                        organizationId,
                        movementId,
                        manifestId,
                        authorizedBy,
                        -1L,
                        null
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    // ========================================================
    // Movement eligibility
    // ========================================================

    @Test
    void rejectsUnknownMovement() {

        when(
                movementRepository.findByIdForUpdate(
                        organizationId,
                        movementId
                )
        ).thenReturn(Optional.empty());

        assertThrows(
                MovementNotFoundException.class,
                this::authorize
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsMovementThatIsNotPlanned() {

        when(movement.status())
                .thenReturn(MovementStatus.DISPATCHED);

        assertConflict(
                "MOVEMENT_NOT_PLANNED",
                this::authorize
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsMissingOperationalRevision() {

        when(
                movementRepository.findOperationalRevision(
                        organizationId,
                        movementId
                )
        ).thenReturn(Optional.empty());

        assertThrows(
                MovementNotFoundException.class,
                this::authorize
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsChangedOperationalRevision() {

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
                this::authorize
        );

        verifyNoInteractions(
                manifestRepository,
                assessmentService,
                authorizationRepository
        );
    }

    // ========================================================
    // Manifest eligibility
    // ========================================================

    @Test
    void rejectsMovementWithoutManifest() {

        when(
                manifestRepository.findByMovementId(
                        organizationId,
                        movementId
                )
        ).thenReturn(List.of());

        assertConflict(
                "MANIFEST_NOT_ISSUED",
                this::authorize
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsDraftManifest() {

        when(
                lifecycleService
                        .getLifecycle(organizationId, manifestId)
                        .status()
        ).thenReturn(ManifestStatus.DRAFT);

        assertConflict(
                "MANIFEST_NOT_ISSUED",
                this::authorize
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsMultipleIssuedManifests() {

        UUID secondManifestId =
                UUID.randomUUID();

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
        ).thenReturn(ManifestStatus.ISSUED);

        assertConflict(
                "MANIFEST_ISSUANCE_CONFLICT",
                this::authorize
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void rejectsChangedIssuedManifest() {

        UUID differentManifestId =
                UUID.randomUUID();

        assertConflict(
                "ISSUED_MANIFEST_CHANGED",
                () -> service.authorize(
                        organizationId,
                        movementId,
                        differentManifestId,
                        authorizedBy,
                        OPERATIONAL_REVISION,
                        null
                )
        );

        verifyNoInteractions(
                assessmentService,
                authorizationRepository
        );
    }

    // ========================================================
    // Dispatch readiness
    // ========================================================

    @Test
    void rejectsMovementWithBlockingFindings() {

        configureBlockingAssessment();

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

        verifyNoInteractions(authorizationRepository);
    }

    // ========================================================
    // Current authorization enforcement
    // ========================================================

    @Test
    void returnsCurrentAuthorizationWhenMovementIsReady() {

        MovementDispatchAuthorization authorization =
                existingAuthorization(
                        OPERATIONAL_REVISION
                );

        when(
                authorizationRepository
                        .findForOperationalRevision(
                                organizationId,
                                movementId,
                                manifestId,
                                OPERATIONAL_REVISION
                        )
        ).thenReturn(
                Optional.of(authorization)
        );

        assertEquals(
                authorization,
                service.requireCurrentAuthorization(
                        organizationId,
                        movementId
                )
        );

        verify(assessmentService)
                .assess(organizationId, movementId);

        verify(authorizationRepository, never())
                .save(eq(organizationId), any());
    }

    @Test
    void rejectsDispatchWithoutAuthorizationHistory() {

        when(
                authorizationRepository
                        .findForOperationalRevision(
                                organizationId,
                                movementId,
                                manifestId,
                                OPERATIONAL_REVISION
                        )
        ).thenReturn(Optional.empty());

        when(
                authorizationRepository.findByMovementId(
                        organizationId,
                        movementId
                )
        ).thenReturn(List.of());

        assertConflict(
                "DISPATCH_AUTHORIZATION_REQUIRED",
                () -> service.requireCurrentAuthorization(
                        organizationId,
                        movementId
                )
        );

        verifyNoInteractions(assessmentService);
    }

    @Test
    void rejectsAuthorizationFromEarlierOperationalRevision() {

        MovementDispatchAuthorization staleAuthorization =
                existingAuthorization(
                        OPERATIONAL_REVISION - 1
                );

        when(
                authorizationRepository
                        .findForOperationalRevision(
                                organizationId,
                                movementId,
                                manifestId,
                                OPERATIONAL_REVISION
                        )
        ).thenReturn(Optional.empty());

        when(
                authorizationRepository.findByMovementId(
                        organizationId,
                        movementId
                )
        ).thenReturn(
                List.of(staleAuthorization)
        );

        assertConflict(
                "DISPATCH_AUTHORIZATION_STALE",
                () -> service.requireCurrentAuthorization(
                        organizationId,
                        movementId
                )
        );

        verifyNoInteractions(assessmentService);
    }

    @Test
    void currentAuthorizationDoesNotOverrideNewReadinessBlockers() {

        MovementDispatchAuthorization authorization =
                existingAuthorization(
                        OPERATIONAL_REVISION
                );

        when(
                authorizationRepository
                        .findForOperationalRevision(
                                organizationId,
                                movementId,
                                manifestId,
                                OPERATIONAL_REVISION
                        )
        ).thenReturn(
                Optional.of(authorization)
        );

        configureBlockingAssessment();

        assertConflict(
                "DISPATCH_READINESS_BLOCKED",
                () -> service.requireCurrentAuthorization(
                        organizationId,
                        movementId
                )
        );
    }

    @Test
    void rejectsCurrentAuthorizationForNonPlannedMovement() {

        when(movement.status())
                .thenReturn(MovementStatus.DISPATCHED);

        assertConflict(
                "MOVEMENT_NOT_PLANNED",
                () -> service.requireCurrentAuthorization(
                        organizationId,
                        movementId
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    // ========================================================
    // Authorization review context
    // ========================================================

    @Test
    void returnsEligibleAuthorizationReviewContext() {

        DispatchAuthorizationContext context =
                service.getReviewContext(organizationId, movementId);

        assertEquals(
                movementId,
                context.movementId()
        );

        assertEquals(
                manifestId,
                context.manifestId()
        );

        assertEquals(
                OPERATIONAL_REVISION,
                context.operationalRevision()
        );

        assertTrue(
                context.eligibleForAuthorization()
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void reviewContextIsIneligibleWithoutIssuedManifest() {

        when(
                manifestRepository.findByMovementId(
                        organizationId,
                        movementId
                )
        ).thenReturn(List.of());

        DispatchAuthorizationContext context =
                service.getReviewContext(organizationId, movementId);

        assertNull(context.manifestId());

        assertFalse(
                context.eligibleForAuthorization()
        );
    }

    @Test
    void reviewContextIsIneligibleWithBlockingFindings() {

        configureBlockingAssessment();

        DispatchAuthorizationContext context =
                service.getReviewContext(organizationId, movementId);

        assertEquals(
                manifestId,
                context.manifestId()
        );

        assertTrue(
                context.assessment().hasBlockingFindings()
        );

        assertFalse(
                context.eligibleForAuthorization()
        );
    }

    @Test
    void reviewContextIsIneligibleWithMultipleIssuedManifests() {

        UUID secondManifestId =
                UUID.randomUUID();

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
        ).thenReturn(ManifestStatus.ISSUED);

        DispatchAuthorizationContext context =
                service.getReviewContext(organizationId, movementId);

        assertNull(context.manifestId());

        assertFalse(
                context.eligibleForAuthorization()
        );
    }

    @Test
    void rejectsReviewContextForUnknownMovement() {

        when(
                movementRepository.findById(organizationId, movementId)
        ).thenReturn(Optional.empty());

        assertThrows(
                MovementNotFoundException.class,
                () -> service.getReviewContext(organizationId, movementId)
        );

        verifyNoInteractions(
                manifestRepository,
                assessmentService
        );
    }

    // ========================================================
    // Historical authorization retrieval
    // ========================================================

    @Test
    void returnsHistoricalAuthorizations() {

        MovementDispatchAuthorization current =
                existingAuthorization(
                        OPERATIONAL_REVISION
                );

        MovementDispatchAuthorization historical =
                existingAuthorization(
                        OPERATIONAL_REVISION - 1
                );

        when(
                authorizationRepository.findByMovementId(
                        organizationId,
                        movementId
                )
        ).thenReturn(
                List.of(current, historical)
        );

        List<MovementDispatchAuthorization> history =
                service.getHistory(organizationId, movementId);

        assertEquals(
                List.of(current, historical),
                history
        );
    }

    @Test
    void returnsEmptyHistoryForMovementWithoutAuthorizations() {

        when(
                authorizationRepository.findByMovementId(
                        organizationId,
                        movementId
                )
        ).thenReturn(List.of());

        assertTrue(
                service.getHistory(organizationId, movementId).isEmpty()
        );
    }

    @Test
    void rejectsHistoryRequestForUnknownMovement() {

        when(
                movementRepository.findById(organizationId, movementId)
        ).thenReturn(Optional.empty());

        assertThrows(
                MovementNotFoundException.class,
                () -> service.getHistory(organizationId, movementId)
        );

        verifyNoInteractions(authorizationRepository);
    }
}
