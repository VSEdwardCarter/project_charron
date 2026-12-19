package com.charron.api.planning.web;

import com.charron.api.common.measurement.Weight;

import com.charron.api.fleet.domain.CargoSpaceType;

import com.charron.api.loading.domain.CargoSpatialFeasibility;
import com.charron.api.loading.domain.LoadCargoPlacement;
import com.charron.api.loading.domain.LoadWeightFeasibility;

import com.charron.api.planning.application.TransportationEquipmentAssessmentService;

import com.charron.api.planning.domain.ShipmentPlanningSequence;
import com.charron.api.planning.domain.ShipmentSequenceCargoContext;
import com.charron.api.planning.domain.ShipmentSequenceEquipmentAssessment;
import com.charron.api.planning.domain.ShipmentSequenceHandlingResolver;
import com.charron.api.planning.domain.ShipmentSequenceLoadingTransitionAssessment;
import com.charron.api.planning.domain.ShipmentSequencePayloadAssessment;
import com.charron.api.planning.domain.ShipmentSequenceSpatialAssessment;

import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import com.charron.api.shipment.web.GeographicCompatibilityPolicyResponse;
import com.charron.api.shipment.web.ShipmentGeographicDiscoveryResponse;

import java.time.Instant;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

public record TransportationEquipmentAssessmentResponse(

        ShipmentGeographicDiscoveryResponse.ShipmentSnapshotResponse
        referenceShipment,

        ShipmentGeographicDiscoveryResponse.ShipmentSnapshotResponse
        candidateShipment,

        ShipmentGeographicSequence sequence,

        Instant initialArrivalAt,

        String scenarioBasisReference,

        ShipmentSequenceHandlingResolver.CargoScope cargoScope,

        EquipmentResponse equipment,

        GeographicCompatibilityPolicyResponse geographicPolicy,

        TransportationOpportunityAssessmentResponse.TravelPolicyResponse
        travelPolicy,

        long organizationHandlingProfileRevision,

        Map<UUID, Long> locationHandlingProfileRevisions,

        ShipmentSequenceEquipmentAssessment.ModeledCapacityStatus
        modeledCapacityStatus,

        PayloadSummaryResponse payload,

        ShipmentSequenceSpatialAssessment.Status spatialStatus,

        TransportationOpportunityAssessmentResponse.SequenceResponse
        preliminaryAssessment,

        TransportationOpportunityAssessmentResponse.SequenceResponse
        equipmentAssessment,

        CargoStateResponse initialCargoState,

        List<StopResponse> stops

) {

    // ========================================================
    // Integrated response mapping
    // ========================================================

    public static TransportationEquipmentAssessmentResponse from(

            TransportationEquipmentAssessmentService.Result result

    ) {

        Objects.requireNonNull(result);

        var assessment = result.assessment();

        var sequence = assessment.sequence();

        var payload = assessment.payloadAssessment();

        var spatial = assessment.spatialAssessment();

        var transitions = assessment.transitionAssessment();

        var equipmentTemporal =
                assessment.equipmentTemporalAssessment();

        Map<UUID, Long> locationRevisions =
                new TreeMap<>();

        for (var stop : sequence.stops()) {

            UUID locationId = stop.locationId();

            var profile =
                    result.locationHandlingProfiles()
                            .get(locationId);

            locationRevisions.put(

                    locationId,

                    profile == null
                            ? 0L
                            : profile.profileRevision()
            );
        }

        List<StopResponse> stops =
                sequence.stops()
                        .stream()
                        .map(stop -> {

                            var action = stop.action();

                            var applicability =
                                    equipmentTemporal.inputs()
                                            .handlingAssumptions()
                                            .reconfigurationByAction()
                                            .getOrDefault(

                                                    action,

                                                    ShipmentSequenceHandlingResolver
                                                            .Applicability
                                                            .UNDETERMINED
                                            );

                            return new StopResponse(

                                    stop.reference(),

                                    action,

                                    stop.operation(),

                                    stop.shipmentId(),

                                    stop.locationId(),

                                    CargoStateResponse.from(

                                            payload.stop(action).after(),

                                            spatial.stop(action).after()
                                    ),

                                    TransitionResponse.from(

                                            transitions.stop(action),

                                            applicability
                                    )
                            );
                        })
                        .toList();

        var firstAction =
                sequence.stops().getFirst().action();

        return new TransportationEquipmentAssessmentResponse(

                ShipmentGeographicDiscoveryResponse
                        .ShipmentSnapshotResponse.from(
                                sequence.firstShipment()
                        ),

                ShipmentGeographicDiscoveryResponse
                        .ShipmentSnapshotResponse.from(
                                sequence.secondShipment()
                        ),

                sequence.geographicSequence(),

                assessment.preliminaryAssessment()
                        .inputs()
                        .initialArrivalAt(),

                assessment.basisReference(),

                equipmentTemporal.inputs()
                        .handlingAssumptions()
                        .cargoScope(),

                EquipmentResponse.from(result),

                GeographicCompatibilityPolicyResponse.from(
                        result.geographicPolicy()
                ),

                new TransportationOpportunityAssessmentResponse
                        .TravelPolicyResponse(

                        result.travelPolicy().policyRevision(),

                        result.travelPolicy().isPersisted(),

                        result.travelPolicy()
                                .effectiveModel()
                                .basisReference()
                ),

                result.organizationHandlingProfile()
                        .profileRevision(),

                Map.copyOf(locationRevisions),

                assessment.modeledCapacityStatus(),

                PayloadSummaryResponse.from(payload),

                spatial.status(),

                TransportationOpportunityAssessmentResponse
                        .SequenceResponse.from(
                                assessment.preliminaryAssessment()
                        ),

                TransportationOpportunityAssessmentResponse
                        .SequenceResponse.from(
                                equipmentTemporal
                        ),

                CargoStateResponse.from(

                        payload.stop(firstAction).before(),

                        spatial.stop(firstAction).before()
                ),

                stops
        );
    }

    // ========================================================
    // Equipment scenario
    // ========================================================

    public enum EquipmentCapacityBasis {

        BASELINE_EQUIPMENT
    }

    public record EquipmentResponse(

            UUID equipmentId,

            String equipmentName,

            EquipmentCapacityBasis capacityBasis,

            String availablePayloadGrams,

            CargoSpaceResponse cargoSpace

    ) {

        public static EquipmentResponse from(

                TransportationEquipmentAssessmentService.Result result

        ) {

            var scenario =
                    result.assessment().equipmentScenario();

            var specifications = scenario.cargoSpace();

            return new EquipmentResponse(

                    scenario.equipmentId(),

                    result.equipmentName(),

                    EquipmentCapacityBasis.BASELINE_EQUIPMENT,

                    grams(scenario.availablePayload()),

                    new CargoSpaceResponse(

                            scenario.cargoSpaceId(),

                            result.cargoSpaceName(),

                            specifications == null
                                    ? null
                                    : specifications.type(),

                            specifications == null
                                    ? null
                                    : Long.toString(
                                    specifications.usableLengthMm()
                            ),

                            specifications == null
                                    ? null
                                    : Long.toString(
                                    specifications.usableWidthMm()
                            ),

                            specifications == null
                                    || specifications.usableHeightMm() == null
                                    ? null
                                    : specifications.usableHeightMm()
                                    .toString()
                    )
            );
        }
    }

    public record CargoSpaceResponse(

            UUID cargoSpaceId,

            String cargoSpaceName,

            CargoSpaceType type,

            String usableLengthMm,

            String usableWidthMm,

            String usableHeightMm

    ) {
    }

    // ========================================================
    // Sequence-level payload summary
    // ========================================================

    public record PayloadSummaryResponse(

            LoadWeightFeasibility.Status status,

            String peakKnownWeightGrams,

            String peakTotalWeightGrams,

            String minimumRemainingPayloadGrams,

            List<String> overloadedStops

    ) {

        public static PayloadSummaryResponse from(

                ShipmentSequencePayloadAssessment assessment

        ) {

            return new PayloadSummaryResponse(

                    assessment.status(),

                    assessment.peakKnownWeightGrams()
                            .toString(),

                    assessment.peakTotalWeightGrams()
                            .map(Object::toString)
                            .orElse(null),

                    assessment.minimumRemainingPayload()
                            .map(TransportationEquipmentAssessmentResponse
                                    ::grams)
                            .orElse(null),

                    assessment.overloadedStops()
                            .stream()
                            .map(stop -> stop.stop().reference())
                            .toList()
            );
        }
    }

    // ========================================================
    // Operational stop assessment
    // ========================================================

    public record StopResponse(

            String stopReference,

            ShipmentPlanningSequence.Action action,

            ShipmentPlanningSequence.Operation operation,

            UUID shipmentId,

            UUID locationId,

            CargoStateResponse cargoAfter,

            TransitionResponse transition

    ) {
    }

    // ========================================================
    // Combined cargo state
    // ========================================================

    public record CargoStateResponse(

            Set<UUID> shipmentsAboard,

            Set<UUID> shipmentsWithoutCargoComposition,

            boolean completeCargoComposition,

            String knownCargoQuantity,

            List<CargoLineResponse> cargoLines,

            PayloadStateResponse payload,

            SpatialStateResponse spatial

    ) {

        public static CargoStateResponse from(

                ShipmentSequencePayloadAssessment.PayloadState payload,

                ShipmentSequenceSpatialAssessment.SpatialState spatial

        ) {

            if (!payload.cargoState().equals(
                    spatial.cargoState()
            )) {

                throw new IllegalStateException(
                        "Payload and spatial cargo states do not match"
                );
            }

            var cargo = payload.cargoState();

            return new CargoStateResponse(

                    cargo.shipmentsAboard(),

                    cargo.shipmentsWithoutCargoComposition(),

                    cargo.hasCompleteCargoComposition(),

                    Long.toString(cargo.knownCargoQuantity()),

                    cargo.cargoLines()
                            .stream()
                            .map(CargoLineResponse::from)
                            .toList(),

                    PayloadStateResponse.from(payload),

                    SpatialStateResponse.from(spatial)
            );
        }
    }

    // ========================================================
    // Shipment-specific cargo identity
    // ========================================================

    public record CargoLineResponse(

            UUID shipmentId,

            UUID shipmentCargoId,

            UUID cargoId,

            long quantity

    ) {

        public static CargoLineResponse from(

                ShipmentSequenceCargoContext.CargoLine line

        ) {

            return new CargoLineResponse(

                    line.shipmentId(),

                    line.shipmentCargoId(),

                    line.cargoId(),

                    line.quantity()
            );
        }
    }

    // ========================================================
    // Stop-specific payload evidence
    // ========================================================

    public record PayloadStateResponse(

            LoadWeightFeasibility.Status status,

            String knownWeightGrams,

            String totalWeightGrams,

            String remainingPayloadGrams,

            boolean completeWeightInformation,

            List<UUID> cargoLinesWithoutWeight

    ) {

        public static PayloadStateResponse from(

                ShipmentSequencePayloadAssessment.PayloadState state

        ) {

            return new PayloadStateResponse(

                    state.status(),

                    state.knownWeightGrams().toString(),

                    state.totalWeightGrams()
                            .map(Object::toString)
                            .orElse(null),

                    state.remainingPayload()
                            .map(TransportationEquipmentAssessmentResponse
                                    ::grams)
                            .orElse(null),

                    state.hasCompleteWeightInformation(),

                    state.cargoLinesWithoutWeight()
                            .stream()
                            .map(ShipmentSequenceCargoContext.CargoLine
                                    ::shipmentCargoId)
                            .toList()
            );
        }
    }

    // ========================================================
    // Stop-specific spatial evidence
    // ========================================================

    public record SpatialStateResponse(

            ShipmentSequenceSpatialAssessment.Status status,

            ShipmentSequenceSpatialAssessment.Reason reason,

            String explanation,

            String knownCargoVolumeCubicMm,

            String availableVolumeCubicMm,

            boolean completeCargoDimensions,

            List<UUID> cargoLinesWithoutDimensions,

            List<PlacementResponse> placements

    ) {

        public static SpatialStateResponse from(

                ShipmentSequenceSpatialAssessment.SpatialState state

        ) {

            return new SpatialStateResponse(

                    state.status(),

                    state.reason(),

                    state.explanation(),

                    state.knownCargoVolumeCubicMm().toString(),

                    state.availableVolumeCubicMm() == null
                            ? null
                            : state.availableVolumeCubicMm()
                            .toString(),

                    state.hasCompleteCargoDimensions(),

                    state.cargoLinesWithoutDimensions()
                            .stream()
                            .map(ShipmentSequenceCargoContext.CargoLine
                                    ::shipmentCargoId)
                            .toList(),

                    state.placements()
                            .stream()
                            .map(PlacementResponse::from)
                            .toList()
            );
        }
    }

    // ========================================================
    // Validated modeled arrangement
    // ========================================================

    public record PlacementResponse(

            UUID shipmentCargoId,

            UUID cargoId,

            UUID cargoSpaceId,

            long unitIndex,

            String xMm,

            String yMm,

            String zMm,

            CargoSpatialFeasibility.Orientation orientation

    ) {

        public static PlacementResponse from(

                LoadCargoPlacement loadPlacement

        ) {

            var placement = loadPlacement.placement();

            return new PlacementResponse(

                    loadPlacement.loadCargoLineId(),

                    placement.cargoId(),

                    placement.cargoSpaceId(),

                    placement.unitIndex(),

                    Long.toString(placement.xMm()),

                    Long.toString(placement.yMm()),

                    Long.toString(placement.zMm()),

                    placement.orientation()
            );
        }
    }

    // ========================================================
    // Loading arrangement transition evidence
    // ========================================================

    public record TransitionResponse(

            ShipmentSequenceLoadingTransitionAssessment.Status status,

            Set<UUID> retainedShipmentIds,

            Long changedRetainedPositions,

            Long unchangedRetainedPositions,

            ShipmentSequenceHandlingResolver.Applicability
            reconfigurationAssumption,

            List<RetainedLineResponse> retainedLines

    ) {

        public static TransitionResponse from(

                ShipmentSequenceLoadingTransitionAssessment
                        .StopTransition transition,

                ShipmentSequenceHandlingResolver.Applicability
                        applicability

        ) {

            return new TransitionResponse(

                    transition.status(),

                    transition.retainedShipmentIds(),

                    nullableLong(
                            transition.changedRetainedPositionCount()
                    ),

                    nullableLong(
                            transition.unchangedRetainedPositionCount()
                    ),

                    applicability,

                    transition.retainedLines()
                            .stream()
                            .map(RetainedLineResponse::from)
                            .toList()
            );
        }
    }

    public record RetainedLineResponse(

            UUID shipmentId,

            UUID shipmentCargoId,

            UUID cargoId,

            long quantity,

            long unchangedPositions,

            long changedPositions

    ) {

        public static RetainedLineResponse from(

                ShipmentSequenceLoadingTransitionAssessment
                        .RetainedLineComparison comparison

        ) {

            return new RetainedLineResponse(

                    comparison.shipmentId(),

                    comparison.shipmentCargoId(),

                    comparison.cargoId(),

                    comparison.quantity(),

                    comparison.unchangedPositions(),

                    comparison.changedPositions()
            );
        }
    }

    // ========================================================
    // Exact canonical measurement representation
    // ========================================================

    private static String grams(Weight weight) {

        return weight == null

                ? null

                : Long.toString(weight.grams());
    }

    private static Long nullableLong(OptionalLong value) {

        return value.isPresent()

                ? value.getAsLong()

                : null;
    }
}