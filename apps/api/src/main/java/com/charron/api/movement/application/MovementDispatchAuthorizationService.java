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
    private final MovementDispatchAuthorizationRepository authorizationRepository;

    public MovementDispatchAuthorizationService(
            MovementRepository movementRepository,
            MovementManifestRepository manifestRepository,
            ManifestLifecycleService lifecycleService,
            DispatchAssessmentService assessmentService,
            MovementDispatchAuthorizationRepository authorizationRepository
    ) {
        this.movementRepository = Objects.requireNonNull(movementRepository);
        this.manifestRepository = Objects.requireNonNull(manifestRepository);
        this.lifecycleService = Objects.requireNonNull(lifecycleService);
        this.assessmentService = Objects.requireNonNull(assessmentService);
        this.authorizationRepository = Objects.requireNonNull(authorizationRepository);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MovementDispatchAuthorization authorize(
            UUID organizationId,
            UUID movementId,
            UUID expectedManifestId,
            UUID authorizedBy,
            long expectedOperationalRevision,
            String remarks
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId, "Movement ID is required");
        Objects.requireNonNull(expectedManifestId, "Expected manifest ID is required");
        Objects.requireNonNull(authorizedBy, "Authorizing individual is required");

        validateExpectedRevision(expectedOperationalRevision);

        Movement movement = lockMovement(
                organizationId,
                movementId
        );

        requirePlanned(movement);

        long currentRevision = getOperationalRevision(
                organizationId,
                movementId
        );

        if (currentRevision != expectedOperationalRevision) {

            throw conflict(
                    movementId,
                    "OPERATIONAL_REVISION_CHANGED",
                    "Operational data changed during authorization review"
            );
        }

        MovementManifest manifest = requireIssuedManifest(
                organizationId,
                movementId
        );

        if (!manifest.id().equals(expectedManifestId)) {

            throw conflict(
                    movementId,
                    "ISSUED_MANIFEST_CHANGED",
                    "The issued manifest changed during authorization review"
            );
        }

        requireDispatchReadiness(organizationId, movementId);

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

        authorizationRepository.save(
                organizationId,
                authorization
        );

        return authorization;
    }

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public List<MovementDispatchAuthorization> getHistory(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId, "Movement ID is required");

        movementRepository
                .findById(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        return authorizationRepository.findByMovementId(
                organizationId,
                movementId
        );
    }

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public DispatchAuthorizationContext getReviewContext(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId, "Movement ID is required");

        movementRepository
                .findById(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        long operationalRevision = getOperationalRevision(
                organizationId,
                movementId
        );

        List<MovementManifest> issuedManifests =
                findIssuedManifests(
                        organizationId,
                        movementId
                );

        UUID manifestId = issuedManifests.size() == 1
                ? issuedManifests.getFirst().id()
                : null;

        DispatchAssessment assessment =
                assessmentService.assess(
                        organizationId,
                        movementId
                );

        return new DispatchAuthorizationContext(
                movementId,
                manifestId,
                operationalRevision,
                assessment
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MovementDispatchAuthorization requireCurrentAuthorization(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId, "Movement ID is required");

        Movement movement = lockMovement(
                organizationId,
                movementId
        );

        requirePlanned(movement);

        MovementManifest manifest = requireIssuedManifest(
                organizationId,
                movementId
        );

        long currentRevision = getOperationalRevision(
                organizationId,
                movementId
        );

        var authorization =
                authorizationRepository.findForOperationalRevision(
                        organizationId,
                        movementId,
                        manifest.id(),
                        currentRevision
                );

        if (authorization.isEmpty()) {

            throw missingCurrentAuthorization(
                    organizationId,
                    movementId
            );
        }

        requireDispatchReadiness(organizationId, movementId);

        return authorization.orElseThrow();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MovementDispatchAuthorization requireCurrentAuthorization(
            UUID organizationId,
            UUID movementId,
            UUID expectedAuthorizationId,
            long expectedOperationalRevision
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId, "Movement ID is required");
        Objects.requireNonNull(
                expectedAuthorizationId,
                "Expected authorization ID is required"
        );

        validateExpectedRevision(expectedOperationalRevision);

        Movement movement = lockMovement(
                organizationId,
                movementId
        );

        requirePlanned(movement);

        MovementManifest manifest = requireIssuedManifest(
                organizationId,
                movementId
        );

        long currentRevision = getOperationalRevision(
                organizationId,
                movementId
        );

        if (currentRevision != expectedOperationalRevision) {

            throw conflict(
                    movementId,
                    "OPERATIONAL_REVISION_CHANGED",
                    "Operational data changed during dispatch execution review"
            );
        }

        MovementDispatchAuthorization authorization =
                authorizationRepository
                        .findById(
                                organizationId,
                                expectedAuthorizationId
                        )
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

        if (!authorization.manifestId().equals(manifest.id())) {

            throw conflict(
                    movementId,
                    "DISPATCH_AUTHORIZATION_STALE",
                    "The selected authorization does not match "
                            + "the currently issued manifest"
            );
        }

        if (authorization.operationalRevision() != currentRevision) {

            throw conflict(
                    movementId,
                    "DISPATCH_AUTHORIZATION_STALE",
                    "The selected authorization does not match "
                            + "the current operational revision"
            );
        }

        requireDispatchReadiness(organizationId, movementId);

        return authorization;
    }

    private Movement lockMovement(
            UUID organizationId,
            UUID movementId
    ) {

        return movementRepository
                .findByIdForUpdate(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );
    }

    private void requirePlanned(Movement movement) {

        if (movement.status() != MovementStatus.PLANNED) {

            throw conflict(
                    movement.id(),
                    "MOVEMENT_NOT_PLANNED",
                    "Dispatch authorization requires a PLANNED movement"
            );
        }
    }

    private void validateExpectedRevision(
            long expectedOperationalRevision
    ) {

        if (expectedOperationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected operational revision cannot be negative"
            );
        }
    }

    private long getOperationalRevision(
            UUID organizationId,
            UUID movementId
    ) {

        return movementRepository
                .findOperationalRevision(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );
    }

    private List<MovementManifest> findIssuedManifests(
            UUID organizationId,
            UUID movementId
    ) {

        return manifestRepository
                .findByMovementId(organizationId, movementId)
                .stream()
                .filter(manifest ->
                        lifecycleService
                                .getLifecycle(
                                        organizationId,
                                        manifest.id()
                                )
                                .status() == ManifestStatus.ISSUED
                )
                .toList();
    }

    private MovementManifest requireIssuedManifest(
            UUID organizationId,
            UUID movementId
    ) {

        List<MovementManifest> issuedManifests =
                findIssuedManifests(
                        organizationId,
                        movementId
                );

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

    private DispatchAuthorizationConflictException missingCurrentAuthorization(
            UUID organizationId,
            UUID movementId
    ) {

        boolean hasHistory =
                !authorizationRepository
                        .findByMovementId(organizationId, movementId)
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

    private void requireDispatchReadiness(
            UUID organizationId,
            UUID movementId
    ) {

        DispatchAssessment assessment = assessmentService.assess(
                organizationId,
                movementId
        );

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