package com.charron.api.movement.application;

import com.charron.api.movement.domain.ManifestFreshnessAssessment;
import com.charron.api.movement.domain.ManifestLifecycle;
import com.charron.api.movement.domain.ManifestLifecycleEvent;
import com.charron.api.movement.domain.ManifestStatus;
import com.charron.api.movement.domain.MovementManifest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class ManifestLifecycleService {

    private final MovementManifestRepository manifestRepository;
    private final ManifestLifecycleEventRepository eventRepository;
    private final MovementRepository movementRepository;
    private final MovementManifestService manifestService;

    public ManifestLifecycleService(
            MovementManifestRepository manifestRepository,
            ManifestLifecycleEventRepository eventRepository,
            MovementRepository movementRepository,
            MovementManifestService manifestService
    ) {
        this.manifestRepository = Objects.requireNonNull(manifestRepository);
        this.eventRepository = Objects.requireNonNull(eventRepository);
        this.movementRepository = Objects.requireNonNull(movementRepository);
        this.manifestService = Objects.requireNonNull(manifestService);
    }

    @Transactional(readOnly = true)
    public ManifestLifecycle getLifecycle(
            UUID organizationId,
            UUID manifestId
    ) {

        MovementManifest manifest = requireManifest(
                organizationId,
                manifestId
        );

        return reconstruct(organizationId, manifest);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManifestLifecycle review(
            UUID organizationId,
            UUID manifestId,
            UUID actorId,
            String remarks
    ) {

        Objects.requireNonNull(actorId, "Actor ID is required");

        MovementManifest manifest = requireManifest(
                organizationId,
                manifestId
        );

        lockMovement(organizationId, manifest.movementId());

        ManifestLifecycle lifecycle =
                reconstruct(organizationId, manifest);

        requireTransition(lifecycle, ManifestStatus.REVIEWED);

        requireCurrentManifest(organizationId, manifestId);

        return recordTransition(
                organizationId,
                manifest,
                lifecycle,
                ManifestStatus.REVIEWED,
                actorId,
                currentTimestamp(),
                remarks
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManifestLifecycle issue(
            UUID organizationId,
            UUID manifestId,
            UUID actorId,
            String remarks
    ) {

        Objects.requireNonNull(actorId, "Actor ID is required");

        MovementManifest manifest = requireManifest(
                organizationId,
                manifestId
        );

        lockMovement(organizationId, manifest.movementId());

        ManifestLifecycle lifecycle =
                reconstruct(organizationId, manifest);

        requireTransition(lifecycle, ManifestStatus.ISSUED);

        requireCurrentManifest(organizationId, manifestId);

        List<MovementManifest> history =
                manifestRepository.findByMovementId(
                        organizationId,
                        manifest.movementId()
                );

        MovementManifest previouslyIssued = null;
        ManifestLifecycle previousLifecycle = null;

        for (MovementManifest candidate : history) {

            if (candidate.id().equals(manifest.id())) {
                continue;
            }

            ManifestLifecycle candidateLifecycle =
                    reconstruct(organizationId, candidate);

            if (candidate.version() > manifest.version()
                    && (
                    candidateLifecycle.status() == ManifestStatus.ISSUED
                            || candidateLifecycle.status()
                            == ManifestStatus.SUPERSEDED
            )) {

                throw new ManifestLifecycleConflictException(
                        manifestId,
                        "Cannot issue an older manifest version "
                                + "after a newer version has been issued"
                );
            }

            if (!candidateLifecycle.isIssued()) {
                continue;
            }

            if (previouslyIssued != null) {

                throw new ManifestLifecycleConflictException(
                        manifestId,
                        "Multiple active issued manifests exist "
                                + "for this movement"
                );
            }

            previouslyIssued = candidate;
            previousLifecycle = candidateLifecycle;
        }

        Instant recordedAt = currentTimestamp();

        requireValidTimestamp(lifecycle, recordedAt);

        if (previouslyIssued != null) {

            requireValidTimestamp(previousLifecycle, recordedAt);

            recordTransition(
                    organizationId,
                    previouslyIssued,
                    previousLifecycle,
                    ManifestStatus.SUPERSEDED,
                    actorId,
                    recordedAt,
                    "Superseded by manifest version "
                            + manifest.version()
                            + " (" + manifest.id() + ")"
            );
        }

        return recordTransition(
                organizationId,
                manifest,
                lifecycle,
                ManifestStatus.ISSUED,
                actorId,
                recordedAt,
                remarks
        );
    }

    private ManifestLifecycle recordTransition(
            UUID organizationId,
            MovementManifest manifest,
            ManifestLifecycle lifecycle,
            ManifestStatus targetStatus,
            UUID actorId,
            Instant recordedAt,
            String remarks
    ) {

        requireTransition(lifecycle, targetStatus);
        requireValidTimestamp(lifecycle, recordedAt);

        ManifestLifecycleEvent event =
                new ManifestLifecycleEvent(
                        UUID.randomUUID(),
                        manifest.id(),
                        lifecycle.status(),
                        targetStatus,
                        actorId,
                        recordedAt,
                        remarks
                );

        List<ManifestLifecycleEvent> updatedEvents =
                new ArrayList<>(lifecycle.events());

        updatedEvents.add(event);

        ManifestLifecycle updatedLifecycle =
                ManifestLifecycle.reconstruct(
                        manifest,
                        updatedEvents
                );

        eventRepository.save(organizationId, event);

        return updatedLifecycle;
    }

    private void requireCurrentManifest(
            UUID organizationId,
            UUID manifestId
    ) {

        ManifestFreshnessAssessment assessment =
                manifestService.assessFreshness(
                        organizationId,
                        manifestId
                );

        if (!assessment.isCurrent()) {
            throw new ManifestFreshnessConflictException(assessment);
        }
    }

    private void requireTransition(
            ManifestLifecycle lifecycle,
            ManifestStatus targetStatus
    ) {

        if (!lifecycle.canTransitionTo(targetStatus)) {

            throw new ManifestLifecycleConflictException(
                    lifecycle.manifestId(),
                    "Manifest cannot transition from "
                            + lifecycle.status()
                            + " to "
                            + targetStatus
            );
        }
    }

    private void requireValidTimestamp(
            ManifestLifecycle lifecycle,
            Instant recordedAt
    ) {

        if (recordedAt.isBefore(lifecycle.lastTransitionAt())) {

            throw new ManifestLifecycleConflictException(
                    lifecycle.manifestId(),
                    "Transition timestamp cannot precede "
                            + "the previous lifecycle timestamp"
            );
        }
    }

    private void lockMovement(
            UUID organizationId,
            UUID movementId
    ) {

        movementRepository
                .findByIdForUpdate(organizationId, movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(movementId)
                );
    }

    private Instant currentTimestamp() {

        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private MovementManifest requireManifest(
            UUID organizationId,
            UUID manifestId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(manifestId, "Manifest ID is required");

        return manifestRepository
                .findById(organizationId, manifestId)
                .orElseThrow(
                        () -> new ManifestNotFoundException(manifestId)
                );
    }

    private ManifestLifecycle reconstruct(
            UUID organizationId,
            MovementManifest manifest
    ) {

        return ManifestLifecycle.reconstruct(
                manifest,
                eventRepository.findByManifestId(
                        organizationId,
                        manifest.id()
                )
        );
    }
}