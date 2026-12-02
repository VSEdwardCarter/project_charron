package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.EquipmentCapability;
import com.charron.api.fleet.domain.EquipmentConfiguration;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface EquipmentConfigurationRepository {

    void insert(
            UUID organizationId,
            EquipmentConfiguration configuration
    );

    Optional<EquipmentConfiguration> findById(
            UUID organizationId,
            UUID configurationId
    );

    void insertCapability(
            UUID organizationId,
            UUID configurationId,
            EquipmentCapability capability
    );

    Set<EquipmentCapability> findCapabilitiesByConfigurationId(
            UUID organizationId,
            UUID configurationId
    );

    boolean removeCapability(
            UUID organizationId,
            UUID configurationId,
            EquipmentCapability capability
    );

    boolean updateDetails(
            UUID organizationId,
            EquipmentConfiguration configuration
    );

    boolean updateWeightAdjustment(
            UUID organizationId,
            EquipmentConfiguration configuration
    );

    List<EquipmentConfiguration> findByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    );
}