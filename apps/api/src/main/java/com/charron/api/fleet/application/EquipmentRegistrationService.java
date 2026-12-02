package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentCategory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class EquipmentRegistrationService {

    private final EquipmentRepository equipmentRepository;
    private final VehicleVinDecoder vinDecoder;
    private final VinDecodeSnapshotRepository snapshotRepository;

    public EquipmentRegistrationService(
            EquipmentRepository equipmentRepository,
            VehicleVinDecoder vinDecoder,
            VinDecodeSnapshotRepository snapshotRepository
    ) {
        this.equipmentRepository = equipmentRepository;
        this.vinDecoder = vinDecoder;
        this.snapshotRepository = snapshotRepository;
    }

    @Transactional
    public Equipment register(
            UUID organizationId,
            String name,
            EquipmentCategory category,
            String vin
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Equipment equipment = new Equipment(
                UUID.randomUUID(),
                name,
                category,
                vin
        );

        VinDecodeSnapshot snapshot = null;

        if (equipment.getVin() != null) {
            snapshot = vinDecoder.decodeSnapshot(
                    equipment.getVin()
            );
        }

        equipmentRepository.insertIdentity(
                organizationId,
                equipment
        );

        if (snapshot != null) {
            snapshotRepository.save(
                    organizationId,
                    equipment.getId(),
                    snapshot
            );
        }

        return equipment;
    }
}