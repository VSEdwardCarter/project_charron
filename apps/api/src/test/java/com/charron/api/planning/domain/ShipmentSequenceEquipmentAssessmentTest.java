package com.charron.api.planning.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.loading.domain.LoadWeightFeasibility;
import com.charron.api.loading.domain.PlacementComputationBudget;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentGeographicCandidateAssessment;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;
import com.charron.api.shipment.domain.ShipmentStatus;
import com.charron.api.travel.domain.GeographicTravelTimeRangeModel;
import com.charron.api.travel.domain.SystemGeographicTravelTimeDefaults;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentSequenceEquipmentAssessment.ModeledCapacityStatus.*;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Applicability.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceEquipmentAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID EQUIPMENT_ID =
            UUID.randomUUID();

    private static final UUID SPACE_ID =
            UUID.randomUUID();

    private static final UUID CARGO_A =
            UUID.randomUUID();

    private static final UUID CARGO_B =
            UUID.randomUUID();

    private static final ShipmentGeographicSequence
            CONSOLIDATED =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private static final ShipmentGeographicSequence
            SEQUENTIAL =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY;

    private static final Optional<GeographicTravelTimeRangeModel>
            TRAVEL_MODEL =

            Optional.of(
                    SystemGeographicTravelTimeDefaults.model()
            );

    // ========================================================
    // Integrated modeled capacity
    // ========================================================

    @Test
    void evaluatesFeasibleConsolidatedTransportation() {

        var fixture = fixture(480);

        var assessment = assess(

                fixture,

                CONSOLIDATED,

                catalog(),

                scenario(
                        new Weight(12_000_000L),
                        space(3000)
                )
        );

        assertEquals(

                SATISFIES_MODELED_CONSTRAINTS,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                LoadWeightFeasibility.Status.FEASIBLE,

                assessment.payloadAssessment().status()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment.Status.FITS,

                assessment.spatialAssessment().status()
        );

        assertEquals(

                GeographicCompatibilityEvaluation
                        .Status.SATISFIES_POLICY,

                assessment.preliminaryAssessment()
                        .geographicStatus()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                assessment.equipmentTemporalAssessment()
                        .temporalStatus()
        );

        assertEquals(

                BigInteger.valueOf(11_000_000L),

                assessment.payloadAssessment()
                        .peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertEquals(

                new Weight(1_000_000L),

                assessment.payloadAssessment()
                        .minimumRemainingPayload()
                        .orElseThrow()
        );

        assertEquals(

                EQUIPMENT_ID,

                assessment.equipmentScenario()
                        .equipmentId()
        );

        assertEquals(

                SPACE_ID,

                assessment.spatialAssessment()
                        .cargoSpaceId()
        );
    }

    // ========================================================
    // Independent physical constraints
    // ========================================================

    @Test
    void geographicAndTemporalFeasibilityDoNotConcealOverload() {

        var assessment = assess(

                fixture(480),

                CONSOLIDATED,

                catalog(),

                scenario(
                        new Weight(10_000_000L),
                        space(3000)
                )
        );

        assertEquals(

                GeographicCompatibilityEvaluation
                        .Status.SATISFIES_POLICY,

                assessment.preliminaryAssessment()
                        .geographicStatus()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                assessment.equipmentTemporalAssessment()
                        .temporalStatus()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment.Status.FITS,

                assessment.spatialAssessment().status()
        );

        assertEquals(

                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,

                assessment.payloadAssessment().status()
        );

        assertEquals(

                EXCEEDS_MODELED_CONSTRAINTS,

                assessment.modeledCapacityStatus()
        );
    }

    @Test
    void payloadFeasibilityDoesNotConcealSpatialInfeasibility() {

        var assessment = assess(

                fixture(480),

                CONSOLIDATED,

                catalog(),

                scenario(
                        new Weight(12_000_000L),
                        space(2000)
                )
        );

        assertEquals(

                LoadWeightFeasibility.Status.FEASIBLE,

                assessment.payloadAssessment().status()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment
                        .Status.DOES_NOT_FIT,

                assessment.spatialAssessment().status()
        );

        assertEquals(

                EXCEEDS_MODELED_CONSTRAINTS,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment
                        .Reason.KNOWN_CARGO_VOLUME_EXCEEDS_SPACE,

                assessment.spatialAssessment()

                        .stop(SECOND_PICKUP)

                        .after()

                        .reason()
        );
    }

    // ========================================================
    // Sequence-dependent equipment suitability
    // ========================================================

    @Test
    void sequentialTransportationCanFitWhenConsolidationCannot() {

        var fixture = fixture(480);

        var equipment = scenario(

                new Weight(10_000_000L),

                space(2000)
        );

        var consolidated = assess(

                fixture,

                CONSOLIDATED,

                catalog(),

                equipment
        );

        var sequential = assess(

                fixture,

                SEQUENTIAL,

                catalog(),

                equipment
        );

        assertEquals(

                EXCEEDS_MODELED_CONSTRAINTS,

                consolidated.modeledCapacityStatus()
        );

        assertEquals(

                SATISFIES_MODELED_CONSTRAINTS,

                sequential.modeledCapacityStatus()
        );

        assertEquals(

                BigInteger.valueOf(6_000_000L),

                sequential.payloadAssessment()
                        .peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertTrue(

                sequential.transitionAssessment()
                        .reconfigurationStops()
                        .isEmpty()
        );

        for (var stop :
                sequential.transitionAssessment().stops()) {

            assertEquals(

                    ShipmentSequenceLoadingTransitionAssessment
                            .Status.NO_RETAINED_CARGO,

                    stop.status()
            );
        }
    }

    // ========================================================
    // Unknown equipment and cargo information
    // ========================================================

    @Test
    void unknownPayloadDoesNotEstablishModeledCapacity() {

        var assessment = assess(

                fixture(480),

                CONSOLIDATED,

                catalog(),

                scenario(
                        null,
                        space(3000)
                )
        );

        assertEquals(

                INDETERMINATE,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                LoadWeightFeasibility.Status.INDETERMINATE,

                assessment.payloadAssessment().status()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment.Status.FITS,

                assessment.spatialAssessment().status()
        );
    }

    @Test
    void unknownSpaceDoesNotEstablishModeledCapacity() {

        var assessment = assess(

                fixture(480),

                CONSOLIDATED,

                catalog(),

                scenario(
                        new Weight(12_000_000L),
                        null
                )
        );

        assertEquals(

                LoadWeightFeasibility.Status.FEASIBLE,

                assessment.payloadAssessment().status()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment
                        .Status.INDETERMINATE,

                assessment.spatialAssessment().status()
        );

        assertEquals(

                INDETERMINATE,

                assessment.modeledCapacityStatus()
        );
    }

    @Test
    void missingCargoWeightRemainsIndeterminate() {

        var cargo = Map.of(

                CARGO_A,

                cargo(
                        CARGO_A,
                        new Weight(3_000_000L),
                        new Dimensions(1000, 1000, 1000)
                ),

                CARGO_B,

                cargo(
                        CARGO_B,
                        null,
                        new Dimensions(1000, 1000, 1000)
                )
        );

        var assessment = assess(

                fixture(480),

                CONSOLIDATED,

                cargo,

                scenario(
                        new Weight(12_000_000L),
                        space(3000)
                )
        );

        assertEquals(

                INDETERMINATE,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                LoadWeightFeasibility.Status.INDETERMINATE,

                assessment.payloadAssessment().status()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment.Status.FITS,

                assessment.spatialAssessment().status()
        );

        assertEquals(

                BigInteger.valueOf(6_000_000L),

                assessment.payloadAssessment()
                        .peakKnownWeightGrams()
        );

        assertTrue(

                assessment.payloadAssessment()
                        .peakTotalWeightGrams()
                        .isEmpty()
        );
    }

    @Test
    void missingCargoDimensionsRemainIndeterminate() {

        var cargo = Map.of(

                CARGO_A,

                cargo(
                        CARGO_A,
                        new Weight(3_000_000L),
                        new Dimensions(1000, 1000, 1000)
                ),

                CARGO_B,

                cargo(
                        CARGO_B,
                        new Weight(5_000_000L),
                        null
                )
        );

        var assessment = assess(

                fixture(480),

                CONSOLIDATED,

                cargo,

                scenario(
                        new Weight(12_000_000L),
                        space(3000)
                )
        );

        assertEquals(

                INDETERMINATE,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                LoadWeightFeasibility.Status.FEASIBLE,

                assessment.payloadAssessment().status()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment
                        .Status.INDETERMINATE,

                assessment.spatialAssessment().status()
        );
    }

    @Test
    void knownPhysicalViolationTakesPrecedenceOverUncertainty() {

        var assessment = assess(

                fixture(480),

                CONSOLIDATED,

                catalog(),

                scenario(
                        new Weight(5_000_000L),
                        null
                )
        );

        assertEquals(

                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,

                assessment.payloadAssessment().status()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment
                        .Status.INDETERMINATE,

                assessment.spatialAssessment().status()
        );

        assertEquals(

                EXCEEDS_MODELED_CONSTRAINTS,

                assessment.modeledCapacityStatus()
        );
    }

    // ========================================================
    // Geographic and temporal independence
    // ========================================================

    @Test
    void physicalFeasibilityDoesNotConcealTemporalInfeasibility() {

        var assessment = assess(

                fixture(5),

                CONSOLIDATED,

                catalog(),

                scenario(
                        new Weight(12_000_000L),
                        space(3000)
                )
        );

        assertEquals(

                SATISFIES_MODELED_CONSTRAINTS,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.INFEASIBLE,

                assessment.equipmentTemporalAssessment()
                        .temporalStatus()
        );
    }

    @Test
    void physicalFeasibilityDoesNotConcealGeographicViolation() {

        var policy = new GeographicCompatibilityPolicy(

                ORGANIZATION,

                OptionalDouble.empty(),

                OptionalDouble.empty(),

                OptionalDouble.empty(),

                OptionalDouble.of(0.0)
        );

        var fixture = fixture(

                480,

                new GeographicCompatibilityPolicySnapshot(
                        policy,
                        1L
                )
        );

        var assessment = assess(

                fixture,

                SEQUENTIAL,

                catalog(),

                scenario(
                        new Weight(12_000_000L),
                        space(3000)
                )
        );

        assertEquals(

                SATISFIES_MODELED_CONSTRAINTS,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                GeographicCompatibilityEvaluation
                        .Status.VIOLATES_POLICY,

                assessment.equipmentTemporalAssessment()
                        .geographicStatus()
        );
    }

    // ========================================================
    // Preservation of preliminary assessment
    // ========================================================

    @Test
    void retainsOriginalPreliminaryAssessmentAndEstimationEvidence() {

        var fixture = fixture(480);

        var preliminary =
                fixture.preliminary()

                        .assessmentFor(CONSOLIDATED);

        var assessment = assess(

                fixture,

                CONSOLIDATED,

                catalog(),

                scenario(
                        new Weight(12_000_000L),
                        space(3000)
                )
        );

        assertSame(

                preliminary,

                assessment.preliminaryAssessment()
        );

        assertNotSame(

                preliminary,

                assessment.equipmentTemporalAssessment()
        );

        assertSame(

                preliminary.geographicEvaluation(),

                assessment.equipmentTemporalAssessment()
                        .geographicEvaluation()
        );

        assertEquals(

                preliminary.inputs().initialArrivalAt(),

                assessment.equipmentTemporalAssessment()
                        .inputs()
                        .initialArrivalAt()
        );

        assertEquals(

                preliminary.inputs().fallbackHandlingProfiles(),

                assessment.equipmentTemporalAssessment()
                        .inputs()
                        .fallbackHandlingProfiles()
        );

        assertEquals(

                preliminary.inputs()
                        .availableTransferEstimates(),

                assessment.equipmentTemporalAssessment()
                        .inputs()
                        .availableTransferEstimates()
        );

        assertEquals(

                preliminary.temporalAssessment()

                        .scheduleAssessment()

                        .orElseThrow()

                        .elapsedDurationRange(),

                assessment.equipmentTemporalAssessment()

                        .temporalAssessment()

                        .scheduleAssessment()

                        .orElseThrow()

                        .elapsedDurationRange()
        );

        assertEquals(

                ShipmentSequenceEquipmentAssessment
                        .BASIS_REFERENCE,

                assessment.basisReference()
        );
    }

    @Test
    void retainsConservativeHandlingAtIntermediateStops() {

        var assessment = assess(

                fixture(480),

                CONSOLIDATED,

                catalog(),

                scenario(
                        new Weight(12_000_000L),
                        space(3000)
                )
        );

        var assumptions =

                assessment.equipmentTemporalAssessment()

                        .inputs()

                        .handlingAssumptions()

                        .reconfigurationByAction();

        assertEquals(
                NOT_REQUIRED,
                assumptions.get(FIRST_PICKUP)
        );

        assertEquals(
                REQUIRED,
                assumptions.get(SECOND_PICKUP)
        );

        assertEquals(
                REQUIRED,
                assumptions.get(FIRST_DELIVERY)
        );

        assertEquals(
                NOT_REQUIRED,
                assumptions.get(SECOND_DELIVERY)
        );
    }

    // ========================================================
    // Organization and catalog validation
    // ========================================================

    @Test
    void rejectsEquipmentScenarioFromAnotherOrganization() {

        var foreignScenario =
                new ShipmentSequenceEquipmentAssessment
                        .EquipmentScenario(

                        UUID.randomUUID(),

                        EQUIPMENT_ID,

                        SPACE_ID,

                        new Weight(12_000_000L),

                        space(3000)
                );

        assertThrows(

                IllegalArgumentException.class,

                () -> assess(

                        fixture(480),

                        CONSOLIDATED,

                        catalog(),

                        foreignScenario
                )
        );
    }

    @Test
    void rejectsMismatchedCargoCatalogIdentity() {

        var mismatched = Map.of(

                CARGO_A,

                cargo(
                        CARGO_B,
                        new Weight(1000L),
                        new Dimensions(1000, 1000, 1000)
                )
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> assess(

                        fixture(480),

                        CONSOLIDATED,

                        mismatched,

                        scenario(
                                new Weight(12_000_000L),
                                space(3000)
                        )
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private record Fixture(

            ShipmentTransportationOpportunityAssessment
            preliminary,

            Shipment first,

            Shipment second

    ) {}

    private static ShipmentSequenceEquipmentAssessment assess(

            Fixture fixture,

            ShipmentGeographicSequence geographicSequence,

            Map<UUID, Cargo> catalog,

            ShipmentSequenceEquipmentAssessment
                    .EquipmentScenario scenario

    ) {

        return ShipmentSequenceEquipmentAssessment.assess(

                fixture.preliminary()
                        .assessmentFor(geographicSequence),

                fixture.first(),

                fixture.second(),

                catalog,

                scenario,

                HandlingDurationProfile.empty(),

                Map.of(),

                TRAVEL_MODEL,

                1000,

                PlacementComputationBudget.limited(
                        500_000_000L
                )
        );
    }

    private static Fixture fixture(long deadlineMinutes) {

        return fixture(

                deadlineMinutes,

                GeographicCompatibilityPolicySnapshot
                        .unconfigured(ORGANIZATION)
        );
    }

    private static Fixture fixture(

            long deadlineMinutes,

            GeographicCompatibilityPolicySnapshot policy

    ) {

        var first = snapshot(

                "SHIPMENT-A",

                2L,

                39.70,

                39.72,

                deadlineMinutes
        );

        var second = snapshot(

                "SHIPMENT-B",

                3L,

                39.71,

                39.73,

                deadlineMinutes
        );

        var candidate =
                new ShipmentGeographicCandidateAssessment(

                        first,

                        second,

                        policy
                );

        var preliminary =
                ShipmentTransportationOpportunityAssessment
                        .evaluate(

                                candidate,

                                HandlingDurationProfile.empty(),

                                Map.of(),

                                TRAVEL_MODEL,

                                PreliminaryTransportationScenario
                                        .inputsFor(candidate, START)
                        );

        return new Fixture(

                preliminary,

                shipment(

                        first,

                        List.of(
                                new ShipmentCargo(
                                        UUID.randomUUID(),
                                        CARGO_A,
                                        2
                                )
                        )
                ),

                shipment(

                        second,

                        List.of(
                                new ShipmentCargo(
                                        UUID.randomUUID(),
                                        CARGO_B,
                                        1
                                )
                        )
                )
        );
    }

    private static Map<UUID, Cargo> catalog() {

        return Map.of(

                CARGO_A,

                cargo(

                        CARGO_A,

                        new Weight(3_000_000L),

                        new Dimensions(1000, 1000, 1000)
                ),

                CARGO_B,

                cargo(

                        CARGO_B,

                        new Weight(5_000_000L),

                        new Dimensions(1000, 1000, 1000)
                )
        );
    }

    private static Cargo cargo(

            UUID id,

            Weight weight,

            Dimensions dimensions

    ) {

        Cargo cargo = new Cargo(

                id,

                "Test cargo",

                null,

                null
        );

        cargo.setMeasurements(

                new CargoMeasurements(

                        weight,

                        dimensions
                )
        );

        cargo.setHandlingConstraints(

                new CargoHandlingConstraints(

                        false,

                        null,

                        true,

                        CargoOrientationPolicy.FIXED_UPRIGHT
                )
        );

        return cargo;
    }

    private static ShipmentSequenceEquipmentAssessment
            .EquipmentScenario scenario(

            Weight availablePayload,

            CargoSpaceSpecifications space

    ) {

        return new ShipmentSequenceEquipmentAssessment
                .EquipmentScenario(

                ORGANIZATION,

                EQUIPMENT_ID,

                SPACE_ID,

                availablePayload,

                space
        );
    }

    private static CargoSpaceSpecifications space(
            long lengthMm
    ) {

        return new CargoSpaceSpecifications(

                CargoSpaceType.ENCLOSED,

                lengthMm,

                1000,

                1000L
        );
    }

    private static PendingShipmentGeographicSnapshot snapshot(

            String reference,

            long revision,

            double originLatitude,

            double destinationLatitude,

            long deadlineMinutes

    ) {

        return new PendingShipmentGeographicSnapshot(

                ORGANIZATION,

                UUID.randomUUID(),

                reference,

                revision,

                endpoint(originLatitude),

                endpoint(destinationLatitude),

                START,

                START,

                START.plus(
                        Duration.ofMinutes(deadlineMinutes)
                )
        );
    }

    private static Shipment shipment(

            PendingShipmentGeographicSnapshot snapshot,

            List<ShipmentCargo> cargo

    ) {

        return new Shipment(

                snapshot.shipmentId(),

                snapshot.organizationId(),

                snapshot.reference(),

                snapshot.origin().locationId(),

                snapshot.destination().locationId(),

                snapshot.availableForPickupAt(),

                snapshot.deliveryWindowStart(),

                snapshot.deliveryWindowEnd(),

                ShipmentStatus.PENDING,

                snapshot.demandRevision(),

                cargo,

                START,

                START
        );
    }

    private static PendingShipmentGeographicSnapshot.Endpoint
    endpoint(double latitude) {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        latitude,
                        -104.90
                ),

                START
        );
    }
}