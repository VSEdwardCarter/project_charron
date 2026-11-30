package com.charron.api.movement.application;

import com.charron.api.movement.domain.ManifestStatus;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementDispatchAuthorization;
import com.charron.api.movement.domain.MovementManifest;
import com.charron.api.movement.domain.MovementStatus;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class MovementDispatchAuthorizationService {

    private final MovementRepository movementRepository;

    private final MovementManifestRepository manifestRepository;

    private final ManifestLifecycleService lifecycleService;

    private final DispatchAssessmentService assessmentService;

    private final MovementDispatchAuthorizationRepository
            authorizationRepository;

    public MovementDispatchAuthorizationService(
            MovementRepository movementRepository,
            MovementManifestRepository manifestRepository,
            ManifestLifecycleService lifecycleService,
            DispatchAssessmentService assessmentService,
            MovementDispatchAuthorizationRepository authorizationRepository
    ) {

        this.movementRepository =
                Objects.requireNonNull(movementRepository);

        this.manifestRepository =
                Objects.requireNonNull(manifestRepository);

        this.lifecycleService =
                Objects.requireNonNull(lifecycleService);

        this.assessmentService =
                Objects.requireNonNull(assessmentService);

        this.authorizationRepository =
                Objects.requireNonNull(authorizationRepository);
    }

    // ========================================================
    // Grant dispatch authorization
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MovementDispatchAuthorization authorize(
            UUID movementId,
            UUID expectedManifestId,
            UUID authorizedBy,
            long expectedOperationalRevision,
            String remarks
    ) {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                expectedManifestId,
                "Expected manifest ID is required"
        );

        Objects.requireNonNull(
                authorizedBy,
                "Authorizing individual is required"
        );

        validateExpectedRevision(expectedOperationalRevision);

        Movement movement = lockMovement(movementId);

        requirePlanned(movement);

        long currentRevision =
                getOperationalRevision(movementId);

        if (currentRevision != expectedOperationalRevision) {

            throw conflict(
                    movementId,
                    "OPERATIONAL_REVISION_CHANGED",
                    "Operational data changed during authorization review"
            );
        }

        MovementManifest manifest =
                requireIssuedManifest(movementId);

        if (!manifest.id().equals(expectedManifestId)) {

            throw conflict(
                    movementId,
                    "ISSUED_MANIFEST_CHANGED",
                    "The issued manifest changed during authorization review"
            );
        }

        requireDispatchReadiness(movementId);

        MovementDispatchAuthorization authorization =
                new MovementDispatchAuthorization(
                        UUID.randomUUID(),
                        movementId,
                        manifest.id(),
                        authorizedBy,
                        currentRevision,
                        Instant.now().truncatedTo(ChronoUnit.MICROS),
                        remarks
                );

        authorizationRepository.save(authorization);

        return authorization;
    }

    // ========================================================
    // Authorization history
    // ========================================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public List<MovementDispatchAuthorization> getHistory(
            UUID movementId
    ) {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        movementRepository.findById(movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        return authorizationRepository
                .findByMovementId(movementId);
    }

    // ========================================================
    // Authorization review context
    // ========================================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public DispatchAuthorizationContext getReviewContext(
            UUID movementId
    ) {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        movementRepository.findById(movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        long operationalRevision =
                getOperationalRevision(movementId);

        List<MovementManifest> issuedManifests =
                findIssuedManifests(movementId);

        UUID manifestId = issuedManifests.size() == 1
                ? issuedManifests.getFirst().id()
                : null;

        DispatchAssessment assessment =
                assessmentService.assess(movementId);

        return new DispatchAuthorizationContext(
                movementId,
                manifestId,
                operationalRevision,
                assessment
        );
    }

    // ========================================================
    // Validate current dispatch authorization
    //
    // Retained for current authorization assessment and
    // existing application compatibility.
    //
    // Dispatch execution must ultimately use the explicitly
    // bound overload below.
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MovementDispatchAuthorization requireCurrentAuthorization(
            UUID movementId
    ) {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Movement movement = lockMovement(movementId);

        requirePlanned(movement);

        MovementManifest manifest =
                requireIssuedManifest(movementId);

        long currentRevision =
                getOperationalRevision(movementId);

        var authorization =
                authorizationRepository.findForOperationalRevision(
                        movementId,
                        manifest.id(),
                        currentRevision
                );

        if (authorization.isEmpty()) {

            throw missingCurrentAuthorization(movementId);
        }

        requireDispatchReadiness(movementId);

        return authorization.orElseThrow();
    }

    // ========================================================
    // Validate explicitly reviewed dispatch authorization
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MovementDispatchAuthorization requireCurrentAuthorization(
            UUID movementId,
            UUID expectedAuthorizationId,
            long expectedOperationalRevision
    ) {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                expectedAuthorizationId,
                "Expected authorization ID is required"
        );

        validateExpectedRevision(expectedOperationalRevision);

        // Acquire the movement lock before examining any
        // operational state or authorization records.

        Movement movement = lockMovement(movementId);

        requirePlanned(movement);

        MovementManifest manifest =
                requireIssuedManifest(movementId);

        long currentRevision =
                getOperationalRevision(movementId);

        // Reject execution against an outdated review context.

        if (currentRevision != expectedOperationalRevision) {

            throw conflict(
                    movementId,
                    "OPERATIONAL_REVISION_CHANGED",
                    "Operational data changed during dispatch execution review"
            );
        }

        // Retrieve the exact authorization reviewed by
        // the operator. Never substitute another record.

        MovementDispatchAuthorization authorization =
                authorizationRepository
                        .findById(expectedAuthorizationId)
                        .filter(record ->
                                record.movementId().equals(movementId)
                        )
                        .orElseThrow(
                                () -> conflict(
                                        movementId,
                                        "DISPATCH_AUTHORIZATION_NOT_FOUND",
                                        "The selected authorization is not "
                                                + "available for this movement"
                                )
                        );

        // Ensure the selected authorization applies to the
        // currently issued manifest.

        if (!authorization.manifestId().equals(manifest.id())) {

            throw conflict(
                    movementId,
                    "DISPATCH_AUTHORIZATION_STALE",
                    "The selected authorization does not match "
                            + "the currently issued manifest"
            );
        }

        // Ensure the selected authorization applies to the
        // current operational revision.

        if (authorization.operationalRevision() != currentRevision) {

            throw conflict(
                    movementId,
                    "DISPATCH_AUTHORIZATION_STALE",
                    "The selected authorization does not match "
                            + "the current operational revision"
            );
        }

        // Authorization alone is insufficient. Readiness
        // must still be valid at the point of execution.

        requireDispatchReadiness(movementId);

        return authorization;
    }

    // ========================================================
    // Movement locking
    // ========================================================

    private Movement lockMovement(UUID movementId) {

        return movementRepository.findByIdForUpdate(movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );
    }

    // ========================================================
    // Movement lifecycle validation
    // ========================================================

    private void requirePlanned(Movement movement) {

        if (movement.status() != MovementStatus.PLANNED) {

            throw conflict(
                    movement.id(),
                    "MOVEMENT_NOT_PLANNED",
                    "Dispatch authorization requires a PLANNED movement"
            );
        }
    }

    // ========================================================
    // Operational revision validation
    // ========================================================

    private void validateExpectedRevision(
            long expectedOperationalRevision
    ) {

        if (expectedOperationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected operational revision cannot be negative"
            );
        }
    }

    private long getOperationalRevision(UUID movementId) {

        return movementRepository
                .findOperationalRevision(movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );
    }

    // ========================================================
    // Issued manifest resolution
    // ========================================================

    private List<MovementManifest> findIssuedManifests(
            UUID movementId
    ) {

        return manifestRepository
                .findByMovementId(movementId)
                .stream()
                .filter(manifest ->
                        lifecycleService
                                .getLifecycle(manifest.id())
                                .status() == ManifestStatus.ISSUED
                )
                .toList();
    }

    private MovementManifest requireIssuedManifest(
            UUID movementId
    ) {

        List<MovementManifest> issuedManifests =
                findIssuedManifests(movementId);

        if (issuedManifests.isEmpty()) {

            throw conflict(
                    movementId,
                    "MANIFEST_NOT_ISSUED",
                    "No currently issued manifest exists"
            );
        }

        if (issuedManifests.size() > 1) {

            throw conflict(
                    movementId,
                    "MANIFEST_ISSUANCE_CONFLICT",
                    "Multiple currently issued manifests exist"
            );
        }

        return issuedManifests.getFirst();
    }

    // ========================================================
    // Missing or outdated authorization
    // ========================================================

    private DispatchAuthorizationConflictException
    missingCurrentAuthorization(UUID movementId) {

        boolean hasHistory =
                !authorizationRepository
                        .findByMovementId(movementId)
                        .isEmpty();

        if (hasHistory) {

            return conflict(
                    movementId,
                    "DISPATCH_AUTHORIZATION_STALE",
                    "Previous authorization does not match the "
                            + "current manifest and operational revision"
            );
        }

        return conflict(
                movementId,
                "DISPATCH_AUTHORIZATION_REQUIRED",
                "Movement requires dispatch authorization"
        );
    }

    // ========================================================
    // Dispatch readiness validation
    // ========================================================

    private void requireDispatchReadiness(UUID movementId) {

        DispatchAssessment assessment =
                assessmentService.assess(movementId);

        if (assessment.hasBlockingFindings()) {

            List<String> blockers = assessment.findings()
                    .stream()
                    .filter(finding ->
                            finding.severity()
                                    == DispatchAssessment.Severity.BLOCKER
                    )
                    .map(DispatchAssessment.Finding::code)
                    .toList();

            throw conflict(
                    movementId,
                    "DISPATCH_READINESS_BLOCKED",
                    "Movement has outstanding dispatch blockers: "
                            + String.join(", ", blockers)
            );
        }
    }

    // ========================================================
    // Conflict construction
    // ========================================================

    private DispatchAuthorizationConflictException conflict(
            UUID movementId,
            String code,
            String message
    ) {

        return new DispatchAuthorizationConflictException(
                movementId,
                code,
                message
        );
    }
}