package com.charron.api.fleet.application;

import java.util.Optional;
import java.util.UUID;

public interface VinDecodeSnapshotRepository {

    void save(
            UUID organizationId,
            UUID equipmentId,
            VinDecodeSnapshot snapshot
    );

    Optional<VinDecodeSnapshot> findLatestByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    );
}