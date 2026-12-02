package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.EquipmentModification;
import com.charron.api.fleet.domain.EquipmentModificationEvent;

import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import java.util.List;

public interface EquipmentModificationRepository {

    void insert(
            UUID organizationId,
            EquipmentModification modification
    );

    Optional<EquipmentModification> findById(
            UUID organizationId,
            UUID modificationId
    );

    void insertEvent(
            UUID organizationId,
            EquipmentModificationEvent event
    );

    List<EquipmentModificationEvent> findEventsByModificationId(
            UUID organizationId,
            UUID modificationId
    );

    List<EquipmentModification> findByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    );

    boolean markRemoved(
            UUID organizationId,
            UUID modificationId,
            Instant removedAt
    );
}