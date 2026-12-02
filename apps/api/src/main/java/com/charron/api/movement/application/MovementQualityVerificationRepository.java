package com.charron.api.movement.application;

import com.charron.api.movement.domain.MovementQualityVerification;

import java.util.List;
import java.util.UUID;

public interface MovementQualityVerificationRepository {

    void save(
            UUID organizationId,
            MovementQualityVerification verification
    );

    List<MovementQualityVerification> findByManifestId(
            UUID organizationId,
            UUID manifestId
    );

    List<MovementQualityVerification> findByReviewerId(
            UUID organizationId,
            UUID reviewerId
    );

    boolean existsByManifestId(
            UUID organizationId,
            UUID manifestId
    );

    boolean existsForCurrentOperationalRevision(
            UUID organizationId,
            UUID manifestId
    );
}