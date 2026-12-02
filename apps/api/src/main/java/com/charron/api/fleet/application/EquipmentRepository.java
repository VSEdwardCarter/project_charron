package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentSpecifications;
import com.charron.api.fleet.domain.EquipmentCapability;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface EquipmentRepository {

    List<Equipment> findAllIdentities(UUID organizationId);

    void insertIdentity(
            UUID organizationId,
            Equipment equipment
    );

    Optional<Equipment> findIdentityById(
            UUID organizationId,
            UUID id
    );

    void insertCapability(
            UUID organizationId,
            UUID equipmentId,
            EquipmentCapability capability
    );

    void insertSpecifications(
            UUID organizationId,
            UUID equipmentId,
            EquipmentSpecifications specifications
    );

    Optional<EquipmentSpecifications> findSpecificationsByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    );

    void saveSpecifications(
            UUID organizationId,
            UUID equipmentId,
            EquipmentSpecifications specifications
    );

    Set<EquipmentCapability> findCapabilitiesByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    );

    boolean removeCapability(
            UUID organizationId,
            UUID equipmentId,
            EquipmentCapability capability
    );
}