package com.charron.api.movement.application;

import com.charron.api.movement.domain.ManifestStatus;
import com.charron.api.movement.domain.MovementManifest;
import com.charron.api.movement.domain.MovementQualityVerification;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class MovementQualityVerificationService {

    public enum VerificationStatus {
        NOT_ELIGIBLE,
        VERIFICATION_REQUIRED,
        REVERIFICATION_REQUIRED,
        VERIFIED
    }

    private final MovementRepository movementRepository;
    private final MovementManifestRepository manifestRepository;
    private final ManifestLifecycleService lifecycleService;
    private final MovementManifestService manifestService;
    private final MovementQualityVerificationRepository verificationRepository;

    public MovementQualityVerificationService(
            MovementRepository movementRepository,
            MovementManifestRepository manifestRepository,
            ManifestLifecycleService lifecycleService,
            MovementManifestService manifestService,
            MovementQualityVerificationRepository verificationRepository
    ) {
        this.movementRepository = Objects.requireNonNull(movementRepository);
        this.manifestRepository = Objects.requireNonNull(manifestRepository);
        this.lifecycleService = Objects.requireNonNull(lifecycleService);
        this.manifestService = Objects.requireNonNull(manifestService);
        this.verificationRepository = Objects.requireNonNull(verificationRepository);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MovementQualityVerification complete(
            UUID organizationId,
            UUID movementId,
            UUID manifestId,
            UUID reviewerId,
            long expectedOperationalRevision,
            boolean equipmentAssignmentVerified,
            boolean equipmentInspectionCompleted,
            boolean cargoReconciliationVerified,
            boolean loadingArrangementVerified,
            boolean cargoSecurementVerified,
            boolean documentationVerified,
            String remarks
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(reviewerId, "Reviewer ID is required");

        if (expectedOperationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected operational revision cannot be negative"
            );
        }

        movementRepository
                .findByIdForUpdate(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        long currentRevision = movementRepository
                .findOperationalRevision(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        if (currentRevision != expectedOperationalRevision) {

            throw new QualityVerificationRevisionConflictException(
                    movementId,
                    expectedOperationalRevision,
                    currentRevision
            );
        }

        requireManifest(organizationId, movementId, manifestId);

        var lifecycle = lifecycleService.getLifecycle(
                organizationId,
                manifestId
        );

        if (lifecycle.status() != ManifestStatus.ISSUED) {

            throw new ManifestLifecycleConflictException(
                    manifestId,
                    "Quality verification requires an issued manifest"
            );
        }

        var freshness = manifestService.assessFreshness(
                organizationId,
                manifestId
        );

        if (!freshness.isCurrent()) {

            throw new ManifestFreshnessConflictException(freshness);
        }

        MovementQualityVerification verification =
                new MovementQualityVerification(
                        UUID.randomUUID(),
                        manifestId,
                        reviewerId,
                        equipmentAssignmentVerified,
                        equipmentInspectionCompleted,
                        cargoReconciliationVerified,
                        loadingArrangementVerified,
                        cargoSecurementVerified,
                        documentationVerified,
                        Instant.now().truncatedTo(ChronoUnit.MICROS),
                        remarks
                );

        verificationRepository.save(
                organizationId,
                verification
        );

        return verification;
    }

    @Transactional(readOnly = true)
    public List<MovementQualityVerification> getHistory(
            UUID organizationId,
            UUID movementId,
            UUID manifestId
    ) {

        requireManifest(organizationId, movementId, manifestId);

        return verificationRepository.findByManifestId(
                organizationId,
                manifestId
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public QualityVerificationContext getReviewContext(
            UUID organizationId,
            UUID movementId,
            UUID manifestId
    ) {

        movementRepository
                .findByIdForUpdate(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        requireManifest(organizationId, movementId, manifestId);

        long operationalRevision = movementRepository
                .findOperationalRevision(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        VerificationStatus status = getVerificationStatus(
                organizationId,
                movementId,
                manifestId
        );

        return new QualityVerificationContext(
                movementId,
                manifestId,
                operationalRevision,
                status
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VerificationStatus getVerificationStatus(
            UUID organizationId,
            UUID movementId,
            UUID manifestId
    ) {

        movementRepository
                .findByIdForUpdate(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );

        requireManifest(organizationId, movementId, manifestId);

        var lifecycle = lifecycleService.getLifecycle(
                organizationId,
                manifestId
        );

        if (lifecycle.status() != ManifestStatus.ISSUED) {

            return VerificationStatus.NOT_ELIGIBLE;
        }

        var freshness = manifestService.assessFreshness(
                organizationId,
                manifestId
        );

        if (!freshness.isCurrent()) {

            return VerificationStatus.NOT_ELIGIBLE;
        }

        if (verificationRepository.existsForCurrentOperationalRevision(
                organizationId,
                manifestId
        )) {

            return VerificationStatus.VERIFIED;
        }

        if (verificationRepository.existsByManifestId(
                organizationId,
                manifestId
        )) {

            return VerificationStatus.REVERIFICATION_REQUIRED;
        }

        return VerificationStatus.VERIFICATION_REQUIRED;
    }

    private MovementManifest requireManifest(
            UUID organizationId,
            UUID movementId,
            UUID manifestId
    ) {

        Objects.requireNonNull(organizationId);

        return manifestRepository
                .findById(organizationId, manifestId)
                .filter(manifest ->
                        manifest.movementId().equals(movementId)
                )
                .orElseThrow(
                        () -> new ManifestNotFoundException(manifestId)
                );
    }
}