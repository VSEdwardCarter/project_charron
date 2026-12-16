package com.charron.api.loading.application;

import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentWeightResolver;
import com.charron.api.common.measurement.Weight;
import com.charron.api.loading.domain.Load;
import com.charron.api.loading.domain.LoadWeightFeasibility;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class LoadingEquipmentPayloadService {

    private final EquipmentRepository equipmentRepository;

    private final LoadingEquipmentCargoWeightLookup cargoWeightLookup;

    public LoadingEquipmentPayloadService(
            EquipmentRepository equipmentRepository,
            LoadingEquipmentCargoWeightLookup cargoWeightLookup
    ) {

        this.equipmentRepository =
                Objects.requireNonNull(equipmentRepository);

        this.cargoWeightLookup =
                Objects.requireNonNull(cargoWeightLookup);
    }

    @Transactional(readOnly = true)
    public LoadWeightFeasibility.Result evaluate(
            UUID organizationId,
            UUID equipmentId,
            Load load
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                equipmentId,
                "Equipment ID is required"
        );

        Objects.requireNonNull(
                load,
                "Load is required"
        );

        Equipment equipment = resolveEquipment(
                organizationId,
                equipmentId
        );

        return LoadWeightFeasibility.evaluate(
                load,
                equipment,
                null
        );
    }

    @Transactional(readOnly = true)
    public LoadWeightFeasibility.AggregateResult evaluateMovementEquipment(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                equipmentId,
                "Equipment ID is required"
        );

        Equipment equipment = resolveEquipment(
                organizationId,
                equipmentId
        );

        Weight availablePayload =
                resolveBaselinePayload(equipment);

        var summary = cargoWeightLookup.summarize(
                organizationId,
                movementId,
                equipmentId
        );

        return LoadWeightFeasibility.evaluateAggregate(
                summary.knownWeightGrams(),
                summary.unknownWeightLines(),
                availablePayload
        );
    }

    private Weight resolveBaselinePayload(
            Equipment equipment
    ) {

        var specifications =
                equipment.getSpecifications();

        var weights = specifications == null
                ? null
                : specifications.weightSpecifications();

        if (weights == null
                || weights.emptyWeight() == null
                || (weights.grossWeightRating() == null
                    && weights.ratedPayloadCapacity() == null)) {

            return null;
        }

        return EquipmentWeightResolver.resolveAvailablePayload(
                equipment,
                null
        );
    }

    private Equipment resolveEquipment(
            UUID organizationId,
            UUID equipmentId
    ) {

        Equipment equipment =
                equipmentRepository.findIdentityById(
                        organizationId,
                        equipmentId
                ).orElseThrow(
                        () -> new LoadingPlanNotFoundException(
                                "Equipment does not exist: "
                                        + equipmentId
                        )
                );

        equipmentRepository
                .findSpecificationsByEquipmentId(
                        organizationId,
                        equipmentId
                )
                .ifPresent(equipment::updateSpecifications);

        return equipment;
    }
}