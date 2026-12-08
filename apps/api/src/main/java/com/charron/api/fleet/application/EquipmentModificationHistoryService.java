package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.EquipmentModificationLifecycle;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class EquipmentModificationHistoryService {

    private final EquipmentModificationRepository repository;

    public EquipmentModificationHistoryService(
            EquipmentModificationRepository repository
    ) {
        this.repository = Objects.requireNonNull(repository);
    }

    public boolean isEffectiveAt(
            UUID organizationId,
            UUID modificationId,
            Instant effectiveAt
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                modificationId,
                "Modification ID is required"
        );

        Objects.requireNonNull(
                effectiveAt,
                "Effective timestamp is required"
        );

        EquipmentModificationLifecycle lifecycle =
                EquipmentModificationLifecycle.reconstruct(
                        modificationId,
                        repository.findEventsByModificationId(
                                organizationId,
                                modificationId
                        )
                );

        return lifecycle.isEffectiveAt(effectiveAt);
    }

    public boolean isEffectiveAsKnownAt(
            UUID organizationId,
            UUID modificationId,
            Instant effectiveAt,
            Instant knownAt
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                modificationId,
                "Modification ID is required"
        );

        Objects.requireNonNull(
                effectiveAt,
                "Effective timestamp is required"
        );

        Objects.requireNonNull(
                knownAt,
                "Known-at timestamp is required"
        );

        EquipmentModificationLifecycle lifecycle =
                EquipmentModificationLifecycle.reconstructAsKnownAt(
                        modificationId,
                        repository.findEventsByModificationId(
                                organizationId,
                                modificationId
                        ),
                        knownAt
                );

        return lifecycle.isEffectiveAt(effectiveAt);
    }
}