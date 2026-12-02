package com.charron.api.movement.application;

import com.charron.api.movement.domain.ManifestLifecycleEvent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ManifestLifecycleEventRepository {

    /**
     * Persists a new immutable lifecycle event within
     * the specified organization.
     *
     * Existing events must never be overwritten.
     */
    void save(
            UUID organizationId,
            ManifestLifecycleEvent event
    );

    /**
     * Retrieves an individual organization-owned
     * lifecycle event.
     */
    Optional<ManifestLifecycleEvent> findById(
            UUID organizationId,
            UUID eventId
    );

    /**
     * Retrieves the complete lifecycle history
     * for an organization-owned manifest in chronological order.
     *
     * Returns an empty list when no matching events exist.
     */
    List<ManifestLifecycleEvent> findByManifestId(
            UUID organizationId,
            UUID manifestId
    );
}