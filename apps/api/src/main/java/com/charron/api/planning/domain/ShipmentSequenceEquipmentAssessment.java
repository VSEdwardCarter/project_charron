package com.charron.api.planning.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.loading.domain.LoadWeightFeasibility;
import com.charron.api.loading.domain.PlacementComputationBudget;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.travel.domain.GeographicTravelTimeRangeModel;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Applicability;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Assumptions;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.CargoScope;

import com.charron.api.planning.domain
        .ShipmentTransportationOpportunityAssessment.SequenceAssessment;

import com.charron.api.planning.domain
        .ShipmentTransportationOpportunityAssessment.SequenceInputs;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class ShipmentSequenceEquipmentAssessment {

    public static final String BASIS_REFERENCE =
            "charron:equipment-specific-transportation-scenario:v1";

    // ========================================================
    // Modeled equipment constraints
    //
    // Does not establish operational readiness, availability,
    // legal compliance, unloading access, or dispatch authority.
    // ========================================================

    public enum ModeledCapacityStatus {

        SATISFIES_MODELED_CONSTRAINTS,

        EXCEEDS_MODELED_CONSTRAINTS,

        INDETERMINATE
    }

    // ========================================================
    // Hypothetical equipment scenario
    // ========================================================

    public record EquipmentScenario(

            UUID organizationId,

            UUID equipmentId,

            UUID cargoSpaceId,

            Weight availablePayload,

            CargoSpaceSpecifications cargoSpace

    ) {

        public EquipmentScenario {

            Objects.requireNonNull(
                    organizationId,
                    "Organization ID is required"
            );

            Objects.requireNonNull(
                    equipmentId,
                    "Equipment ID is required"
            );

            Objects.requireNonNull(
                    cargoSpaceId,
                    "Cargo space ID is required"
            );
        }
    }

    // ========================================================
    // Integrated assessment
    // ========================================================

    private final SequenceAssessment preliminaryAssessment;

    private final EquipmentScenario equipmentScenario;

    private final ShipmentSequenceCargoContext cargoContext;

    private final ShipmentSequencePayloadAssessment
            payloadAssessment;

    private final ShipmentSequenceSpatialAssessment
            spatialAssessment;

    private final ShipmentSequenceLoadingTransitionAssessment
            transitionAssessment;

    private final SequenceAssessment equipmentTemporalAssessment;

    private ShipmentSequenceEquipmentAssessment(

            SequenceAssessment preliminaryAssessment,

            EquipmentScenario equipmentScenario,

            ShipmentSequenceCargoContext cargoContext,

            ShipmentSequencePayloadAssessment payloadAssessment,

            ShipmentSequenceSpatialAssessment spatialAssessment,

            ShipmentSequenceLoadingTransitionAssessment
                    transitionAssessment,

            SequenceAssessment equipmentTemporalAssessment

    ) {

        this.preliminaryAssessment =
                Objects.requireNonNull(
                        preliminaryAssessment
                );

        this.equipmentScenario =
                Objects.requireNonNull(
                        equipmentScenario
                );

        this.cargoContext =
                Objects.requireNonNull(
                        cargoContext
                );

        this.payloadAssessment =
                Objects.requireNonNull(
                        payloadAssessment
                );

        this.spatialAssessment =
                Objects.requireNonNull(
                        spatialAssessment
                );

        this.transitionAssessment =
                Objects.requireNonNull(
                        transitionAssessment
                );

        this.equipmentTemporalAssessment =
                Objects.requireNonNull(
                        equipmentTemporalAssessment
                );
    }

    // ========================================================
    // Equipment-specific sequence assessment
    // ========================================================

    public static ShipmentSequenceEquipmentAssessment assess(

            SequenceAssessment preliminaryAssessment,

            Shipment firstShipment,

            Shipment secondShipment,

            Map<UUID, Cargo> cargoCatalog,

            EquipmentScenario equipmentScenario,

            HandlingDurationProfile organizationProfile,

            Map<UUID, HandlingDurationProfile> locationProfiles,

            Optional<GeographicTravelTimeRangeModel>
                    geographicTravelModel,

            int maxModeledUnits,

            PlacementComputationBudget budget

    ) {

        Objects.requireNonNull(preliminaryAssessment);

        Objects.requireNonNull(equipmentScenario);

        Objects.requireNonNull(organizationProfile);

        Objects.requireNonNull(geographicTravelModel);

        Objects.requireNonNull(budget);

        Map<UUID, Cargo> catalog = Map.copyOf(
                Objects.requireNonNull(cargoCatalog)
        );

        Map<UUID, HandlingDurationProfile> locations =
                Map.copyOf(
                        Objects.requireNonNull(locationProfiles)
                );

        var sequence = preliminaryAssessment

                .operationalContext()

                .sequence();

        if (!sequence.organizationId().equals(
                equipmentScenario.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Equipment scenario organization does not "
                            + "match the transportation sequence"
            );
        }

        validateCatalogIdentities(catalog);

        // ====================================================
        // Resolve shipment-specific cargo composition
        // ====================================================

        var cargoContext =
                ShipmentSequenceCargoContext.derive(

                        sequence,

                        firstShipment,

                        secondShipment
                );

        // ====================================================
        // Assess dynamic payload
        // ====================================================

        var payload =
                ShipmentSequencePayloadAssessment.assess(

                        cargoContext,

                        resolveCargoUnitWeights(catalog),

                        equipmentScenario.availablePayload()
                );

        // ====================================================
        // Assess spatial compatibility
        // ====================================================

        var spatial =
                ShipmentSequenceSpatialAssessment.assess(

                        cargoContext,

                        catalog,

                        equipmentScenario.cargoSpaceId(),

                        equipmentScenario.cargoSpace(),

                        maxModeledUnits,

                        budget
                );

        // ====================================================
        // Compare retained cargo arrangements
        // ====================================================

        var transitions =
                ShipmentSequenceLoadingTransitionAssessment
                        .assess(spatial);

        // ====================================================
        // Equipment-specific temporal scenario
        // ====================================================

        var equipmentInputs = resolveEquipmentInputs(

                preliminaryAssessment.inputs(),

                transitions
        );

        var operationalContext =
                cargoContext.operationalContext();

        var handling =
                ShipmentSequenceHandlingResolver.resolve(

                        operationalContext,

                        organizationProfile,

                        locations,

                        equipmentInputs.fallbackHandlingProfiles(),

                        equipmentInputs.handlingAssumptions()
                );

        var transfers =
                ShipmentSequenceTransferResolver.resolve(

                        operationalContext,

                        equipmentInputs.availableTransferEstimates(),

                        geographicTravelModel
                );

        var temporal =
                ShipmentSequenceTemporalPlanner.evaluate(

                        sequence,

                        equipmentInputs.initialArrivalAt(),

                        handling,

                        transfers
                );

        var equipmentTemporalAssessment =
                new SequenceAssessment(

                        preliminaryAssessment.geographicEvaluation(),

                        operationalContext,

                        equipmentInputs,

                        temporal
                );

        return new ShipmentSequenceEquipmentAssessment(

                preliminaryAssessment,

                equipmentScenario,

                cargoContext,

                payload,

                spatial,

                transitions,

                equipmentTemporalAssessment
        );
    }

    // ========================================================
    // Cargo unit weight resolution
    // ========================================================

    private static Map<UUID, Weight> resolveCargoUnitWeights(

            Map<UUID, Cargo> catalog

    ) {

        Map<UUID, Weight> weights =
                new HashMap<>();

        catalog.forEach((cargoId, cargo) -> {

            var measurements =
                    cargo.getMeasurements();

            if (measurements != null
                    && measurements.hasWeight()) {

                weights.put(

                        cargoId,

                        measurements.weight()
                );
            }
        });

        return Map.copyOf(weights);
    }

    private static void validateCatalogIdentities(

            Map<UUID, Cargo> catalog

    ) {

        catalog.forEach((id, cargo) -> {

            if (!id.equals(cargo.getId())) {

                throw new IllegalArgumentException(
                        "Cargo catalog identity does not "
                                + "match its lookup key"
                );
            }
        });
    }

    // ========================================================
    // Equipment-specific reconfiguration assumptions
    //
    // Consider the selected arrangement evidence without
    // treating unchanged positions as proven accessibility.
    // ========================================================

    private static SequenceInputs resolveEquipmentInputs(

            SequenceInputs preliminaryInputs,

            ShipmentSequenceLoadingTransitionAssessment
                    transitions

    ) {

        var previousAssumptions =
                preliminaryInputs.handlingAssumptions();

        CargoScope cargoScope =
                previousAssumptions.cargoScope();

        var arrangementEvidence =
                transitions
                        .selectedArrangementReconfigurationAssumptions(
                                cargoScope
                        );

        Map<Action, Applicability> reconfiguration =
                new EnumMap<>(Action.class);

        arrangementEvidence.forEach((action, applicability) -> {

            if (

                    applicability ==
                            Applicability.UNDETERMINED

                            && cargoScope ==
                            CargoScope.PLANNED_SHIPMENTS_ONLY

            ) {

                // Retain the conservative planning
                // assumption that reconfiguration duration
                // should be included when accessibility
                // remains unverified.
                //
                // This is a planning assumption, not proof
                // that physical repositioning is required.

                reconfiguration.put(

                        action,

                        Applicability.REQUIRED
                );

            } else {

                reconfiguration.put(

                        action,

                        applicability
                );
            }
        });

        var assumptions = new Assumptions(

                cargoScope,

                previousAssumptions
                        .visitContinuityByAction(),

                reconfiguration
        );

        return new SequenceInputs(

                preliminaryInputs.initialArrivalAt(),

                assumptions,

                preliminaryInputs.fallbackHandlingProfiles(),

                preliminaryInputs.availableTransferEstimates()
        );
    }

    // ========================================================
    // Modeled capacity outcome
    // ========================================================

    public ModeledCapacityStatus modeledCapacityStatus() {

        if (

                payloadAssessment.status() ==
                        LoadWeightFeasibility.Status
                                .EXCEEDS_CAPACITY

                        || spatialAssessment.status() ==
                        ShipmentSequenceSpatialAssessment
                                .Status.DOES_NOT_FIT

        ) {

            return ModeledCapacityStatus
                    .EXCEEDS_MODELED_CONSTRAINTS;
        }

        if (

                payloadAssessment.status() ==
                        LoadWeightFeasibility.Status
                                .INDETERMINATE

                        || spatialAssessment.status() ==
                        ShipmentSequenceSpatialAssessment
                                .Status.INDETERMINATE

        ) {

            return ModeledCapacityStatus.INDETERMINATE;
        }

        return ModeledCapacityStatus
                .SATISFIES_MODELED_CONSTRAINTS;
    }

    // ========================================================
    // Assessment access
    // ========================================================

    public ShipmentPlanningSequence sequence() {

        return cargoContext.sequence();
    }

    public SequenceAssessment preliminaryAssessment() {

        return preliminaryAssessment;
    }

    public EquipmentScenario equipmentScenario() {

        return equipmentScenario;
    }

    public ShipmentSequenceCargoContext cargoContext() {

        return cargoContext;
    }

    public ShipmentSequencePayloadAssessment
    payloadAssessment() {

        return payloadAssessment;
    }

    public ShipmentSequenceSpatialAssessment
    spatialAssessment() {

        return spatialAssessment;
    }

    public ShipmentSequenceLoadingTransitionAssessment
    transitionAssessment() {

        return transitionAssessment;
    }

    public SequenceAssessment equipmentTemporalAssessment() {

        return equipmentTemporalAssessment;
    }

    public String basisReference() {

        return BASIS_REFERENCE;
    }
}