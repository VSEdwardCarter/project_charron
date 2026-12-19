package com.charron.api.planning.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.loading.domain.PlacementComputationBudget;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static com.charron.api.planning.domain
        .ShipmentSequenceSpatialAssessment.Status.*;

import static com.charron.api.planning.domain
        .ShipmentSequenceSpatialAssessment.Reason.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceSpatialAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID ORGANIZATION =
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

    // ========================================================
    // Valid arrangements across transportation sequences
    // ========================================================

    @ParameterizedTest
    @EnumSource(ShipmentGeographicSequence.class)
    void validatesArrangementsAcrossAllSupportedSequences(

            ShipmentGeographicSequence geographicSequence

    ) {

        var context = context(geographicSequence);

        var assessment = assess(

                context,

                catalog(),

                space(3000, 1000, 1000)
        );

        assertEquals(
                FITS,
                assessment.status()
        );

        assertEquals(
                4,
                assessment.stops().size()
        );

        for (var stop : assessment.stops()) {

            assertEquals(
                    FITS,
                    stop.after().status()
            );

            assertEquals(

                    stop.after().cargoState()
                            .knownCargoQuantity(),

                    stop.after().placements().size()
            );

            assertEquals(

                    stop.after().cargoState().isEmpty()

                            ? EMPTY_PLANNED_LOAD

                            : VALIDATED_ARRANGEMENT,

                    stop.after().reason()
            );
        }

        for (int i = 0;
             i < assessment.stops().size() - 1;
             i++) {

            assertSame(

                    assessment.stops().get(i)
                            .after(),

                    assessment.stops().get(i + 1)
                            .before()
            );
        }

        assertTrue(

                assessment.stops().getFirst()
                        .before()
                        .placements()
                        .isEmpty()
        );

        assertTrue(

                assessment.stops().getLast()
                        .after()
                        .placements()
                        .isEmpty()
        );
    }

    // ========================================================
    // Consolidated versus sequential feasibility
    // ========================================================

    @Test
    void consolidatedCargoExceedsAvailableVolume() {

        var assessment = assess(

                context(CONSOLIDATED),

                catalog(),

                space(2000, 1000, 1000)
        );

        var combined = assessment.stop(SECOND_PICKUP)
                .after();

        assertEquals(
                DOES_NOT_FIT,
                assessment.status()
        );

        assertEquals(
                DOES_NOT_FIT,
                combined.status()
        );

        assertEquals(
                KNOWN_CARGO_VOLUME_EXCEEDS_SPACE,
                combined.reason()
        );

        assertEquals(

                BigInteger.valueOf(3_000_000_000L),

                combined.knownCargoVolumeCubicMm()
        );

        assertEquals(

                BigInteger.valueOf(2_000_000_000L),

                combined.availableVolumeCubicMm()
        );

        assertTrue(
                combined.placements().isEmpty()
        );

        // The remaining cargo independently fits after
        // the first shipment is delivered.

        assertEquals(

                FITS,

                assessment.stop(FIRST_DELIVERY)
                        .after().status()
        );

        assertEquals(
                DOES_NOT_FIT,
                assessment.status()
        );
    }

    @Test
    void sequentialCargoFitsSameEquipment() {

        var assessment = assess(

                context(SEQUENTIAL),

                catalog(),

                space(2000, 1000, 1000)
        );

        assertEquals(
                FITS,
                assessment.status()
        );

        assertEquals(

                2,

                assessment.stop(FIRST_PICKUP)
                        .after()
                        .placements()
                        .size()
        );

        assertTrue(

                assessment.stop(FIRST_DELIVERY)
                        .after()
                        .placements()
                        .isEmpty()
        );

        assertEquals(

                1,

                assessment.stop(SECOND_PICKUP)
                        .after()
                        .placements()
                        .size()
        );
    }

    // ========================================================
    // Necessary physical constraints
    // ========================================================

    @Test
    void rejectsOversizedCargoDespiteAvailableVolume() {

        Map<UUID, Cargo> cargo = Map.of(

                CARGO_A,

                cargo(
                        CARGO_A,
                        4000,
                        200,
                        200
                ),

                CARGO_B,

                cargo(
                        CARGO_B,
                        1000,
                        1000,
                        1000
                )
        );

        var assessment = assess(

                context(CONSOLIDATED),

                cargo,

                space(3000, 2000, 2000)
        );

        var first = assessment.stop(FIRST_PICKUP)
                .after();

        assertEquals(
                DOES_NOT_FIT,
                first.status()
        );

        assertEquals(

                INDIVIDUAL_CARGO_EXCEEDS_SPACE,

                first.reason()
        );

        assertTrue(

                first.knownCargoVolumeCubicMm()

                        .compareTo(
                                first.availableVolumeCubicMm()
                        ) < 0
        );
    }

    @Test
    void rejectsCargoExceedingEnclosedHeight() {

        Map<UUID, Cargo> cargo = Map.of(

                CARGO_A,

                cargo(
                        CARGO_A,
                        500,
                        500,
                        2500
                ),

                CARGO_B,

                cargo(
                        CARGO_B,
                        1000,
                        1000,
                        1000
                )
        );

        var assessment = assess(

                context(CONSOLIDATED),

                cargo,

                space(3000, 2000, 2000)
        );

        assertEquals(

                INDIVIDUAL_CARGO_EXCEEDS_SPACE,

                assessment.stop(FIRST_PICKUP)
                        .after()
                        .reason()
        );
    }

    // ========================================================
    // Placement restrictions and heuristic limitations
    // ========================================================

    @Test
    void insufficientFloorSpaceDoesNotInventStackability() {

        // All three units require floor placement.
        // Total volume fits, but the floor accommodates
        // only two units.

        var assessment = assess(

                context(CONSOLIDATED),

                catalog(),

                space(2000, 1000, 2000)
        );

        var combined = assessment.stop(SECOND_PICKUP)
                .after();

        assertEquals(
                INDETERMINATE,
                combined.status()
        );

        assertTrue(

                combined.knownCargoVolumeCubicMm()

                        .compareTo(
                                combined.availableVolumeCubicMm()
                        ) < 0
        );

        assertTrue(

                Set.of(
                        ARRANGEMENT_NOT_FOUND,
                        ARRANGEMENT_NOT_VALIDATED
                ).contains(combined.reason())
        );

        assertTrue(
                combined.placements().isEmpty()
        );
    }

    // ========================================================
    // Shipment cargo identities
    // ========================================================

    @Test
    void preservesCargoOwnershipInGeneratedArrangements() {

        var context = context(

                CONSOLIDATED,

                List.of(line(CARGO_A, 2)),

                List.of(line(CARGO_A, 1))
        );

        var assessment = assess(

                context,

                catalog(),

                space(3000, 1000, 1000)
        );

        var combined =
                assessment.stop(SECOND_PICKUP)
                        .after();

        Set<UUID> expectedCargoLineIds =

                combined.cargoState()
                        .cargoLines()
                        .stream()
                        .map(
                                ShipmentSequenceCargoContext
                                        .CargoLine::shipmentCargoId
                        )
                        .collect(Collectors.toSet());

        Set<UUID> placementLineIds =

                combined.placements()
                        .stream()
                        .map(placement ->
                                placement.loadCargoLineId()
                        )
                        .collect(Collectors.toSet());

        assertEquals(
                2,
                placementLineIds.size()
        );

        assertEquals(

                expectedCargoLineIds,

                placementLineIds
        );

        var remaining = assessment.stop(FIRST_DELIVERY)
                .after();

        assertEquals(
                1,
                remaining.placements().size()
        );

        assertEquals(

                remaining.cargoState()
                        .cargoLines()
                        .getFirst()
                        .shipmentCargoId(),

                remaining.placements()
                        .getFirst()
                        .loadCargoLineId()
        );
    }

    // ========================================================
    // Missing cargo information
    // ========================================================

    @Test
    void missingCargoCatalogDefinitionIsIndeterminate() {

        var assessment = assess(

                context(CONSOLIDATED),

                Map.of(
                        CARGO_A,
                        catalog().get(CARGO_A)
                ),

                space(3000, 1000, 1000)
        );

        var combined = assessment.stop(SECOND_PICKUP)
                .after();

        assertEquals(
                INDETERMINATE,
                combined.status()
        );

        assertEquals(
                CARGO_DIMENSIONS_UNKNOWN,
                combined.reason()
        );

        assertEquals(

                BigInteger.valueOf(2_000_000_000L),

                combined.knownCargoVolumeCubicMm()
        );

        assertEquals(

                1,

                combined.cargoLinesWithoutDimensions()
                        .size()
        );

        assertFalse(
                combined.hasCompleteCargoDimensions()
        );

        assertTrue(
                combined.placements().isEmpty()
        );
    }

    @Test
    void knownCargoWithoutDimensionsIsIndeterminate() {

        Cargo unknown = new Cargo(

                CARGO_A,

                "Cargo without dimensions",

                null,

                null
        );

        unknown.setMeasurements(
                new CargoMeasurements(
                        new Weight(1000L),
                        null
                )
        );

        var assessment = assess(

                context(CONSOLIDATED),

                Map.of(

                        CARGO_A,
                        unknown,

                        CARGO_B,
                        catalog().get(CARGO_B)
                ),

                space(3000, 1000, 1000)
        );

        assertEquals(

                CARGO_DIMENSIONS_UNKNOWN,

                assessment.stop(FIRST_PICKUP)
                        .after()
                        .reason()
        );

        assertEquals(
                INDETERMINATE,
                assessment.status()
        );
    }

    @Test
    void unspecifiedShipmentCompositionIsNotEmptyLoad() {

        var context = context(

                CONSOLIDATED,

                List.of(),

                List.of(line(CARGO_B, 1))
        );

        var assessment = assess(

                context,

                catalog(),

                space(3000, 1000, 1000)
        );

        var first = assessment.stop(FIRST_PICKUP)
                .after();

        assertEquals(
                INDETERMINATE,
                first.status()
        );

        assertEquals(
                CARGO_COMPOSITION_UNKNOWN,
                first.reason()
        );

        assertFalse(
                first.cargoState().isEmpty()
        );

        assertEquals(

                Set.of(
                        context.sequence()
                                .firstShipment()
                                .shipmentId()
                ),

                first.shipmentsWithoutCargoComposition()
        );
    }

    @Test
    void knownVolumeCanEstablishInfeasibilityDespiteUnknownCargo() {

        var assessment = assess(

                context(CONSOLIDATED),

                Map.of(
                        CARGO_A,
                        catalog().get(CARGO_A)
                ),

                space(1000, 1000, 1000)
        );

        var combined = assessment.stop(SECOND_PICKUP)
                .after();

        assertEquals(
                DOES_NOT_FIT,
                combined.status()
        );

        assertEquals(

                KNOWN_CARGO_VOLUME_EXCEEDS_SPACE,

                combined.reason()
        );

        assertFalse(
                combined.cargoLinesWithoutDimensions()
                        .isEmpty()
        );
    }

    @Test
    void unknownSpaceCannotEstablishLoadedSpatialFeasibility() {

        var assessment = assess(

                context(CONSOLIDATED),

                catalog(),

                null
        );

        assertEquals(
                INDETERMINATE,
                assessment.status()
        );

        assertEquals(

                CARGO_SPACE_UNKNOWN,

                assessment.stop(FIRST_PICKUP)
                        .after()
                        .reason()
        );

        assertNull(

                assessment.stop(FIRST_PICKUP)
                        .after()
                        .availableVolumeCubicMm()
        );

        assertEquals(

                EMPTY_PLANNED_LOAD,

                assessment.stop(SECOND_DELIVERY)
                        .after()
                        .reason()
        );
    }

    // ========================================================
    // Computational safeguards
    // ========================================================

    @Test
    void modeledUnitLimitDoesNotEstablishPhysicalInfeasibility() {

        var assessment =
                ShipmentSequenceSpatialAssessment.assess(

                        context(CONSOLIDATED),

                        catalog(),

                        SPACE_ID,

                        space(3000, 1000, 1000),

                        2,

                        PlacementComputationBudget.limited(
                                500_000_000L
                        )
                );

        var combined = assessment.stop(SECOND_PICKUP)
                .after();

        assertEquals(
                INDETERMINATE,
                combined.status()
        );

        assertEquals(
                MODELED_UNIT_LIMIT,
                combined.reason()
        );

        assertTrue(
                combined.placements().isEmpty()
        );
    }

    @Test
    void computationLimitProducesIndeterminateAssessment() {

        var assessment =
                ShipmentSequenceSpatialAssessment.assess(

                        context(CONSOLIDATED),

                        catalog(),

                        SPACE_ID,

                        space(3000, 1000, 1000),

                        1000,

                        PlacementComputationBudget.limited(1L)
                );

        assertEquals(
                INDETERMINATE,
                assessment.status()
        );

        assertTrue(

                assessment.stops().stream()

                        .anyMatch(stop ->

                                stop.after().reason()
                                        == COMPUTATION_LIMIT
                        )
        );
    }

    // ========================================================
    // Immutable arrangement evidence
    // ========================================================

    @Test
    void generatedArrangementEvidenceIsImmutable() {

        var assessment = assess(

                context(CONSOLIDATED),

                catalog(),

                space(3000, 1000, 1000)
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.stops().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.stop(SECOND_PICKUP)

                        .after()
                        .placements()
                        .clear()
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static ShipmentSequenceSpatialAssessment assess(

            ShipmentSequenceCargoContext context,

            Map<UUID, Cargo> catalog,

            CargoSpaceSpecifications space

    ) {

        return ShipmentSequenceSpatialAssessment.assess(

                context,

                catalog,

                SPACE_ID,

                space,

                1000,

                PlacementComputationBudget.limited(
                        500_000_000L
                )
        );
    }

    private static Map<UUID, Cargo> catalog() {

        return Map.of(

                CARGO_A,

                cargo(
                        CARGO_A,
                        1000,
                        1000,
                        1000
                ),

                CARGO_B,

                cargo(
                        CARGO_B,
                        1000,
                        1000,
                        1000
                )
        );
    }

    private static Cargo cargo(

            UUID id,

            long lengthMm,

            long widthMm,

            long heightMm

    ) {

        Cargo cargo = new Cargo(

                id,

                "Test cargo",

                null,

                null
        );

        cargo.setMeasurements(

                new CargoMeasurements(

                        new Weight(1000L),

                        new Dimensions(
                                lengthMm,
                                widthMm,
                                heightMm
                        )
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

    private static CargoSpaceSpecifications space(

            long lengthMm,

            long widthMm,

            long heightMm

    ) {

        return new CargoSpaceSpecifications(

                CargoSpaceType.ENCLOSED,

                lengthMm,

                widthMm,

                heightMm
        );
    }

    private static ShipmentSequenceCargoContext context(
            ShipmentGeographicSequence geographicSequence
    ) {

        return context(

                geographicSequence,

                List.of(line(CARGO_A, 2)),

                List.of(line(CARGO_B, 1))
        );
    }

    private static ShipmentSequenceCargoContext context(

            ShipmentGeographicSequence geographicSequence,

            List<ShipmentCargo> firstCargo,

            List<ShipmentCargo> secondCargo

    ) {

        var first = snapshot("A");

        var second = snapshot("B");

        var sequence = new ShipmentPlanningSequence(

                first,

                second,

                geographicSequence
        );

        return ShipmentSequenceCargoContext.derive(

                sequence,

                shipment(first, firstCargo),

                shipment(second, secondCargo)
        );
    }

    private static ShipmentCargo line(

            UUID cargoId,

            int quantity

    ) {

        return new ShipmentCargo(

                UUID.randomUUID(),

                cargoId,

                quantity
        );
    }

    private static PendingShipmentGeographicSnapshot snapshot(
            String reference
    ) {

        return new PendingShipmentGeographicSnapshot(

                ORGANIZATION,

                UUID.randomUUID(),

                reference,

                1L,

                endpoint(),

                endpoint(),

                START,

                START,

                START.plus(Duration.ofHours(8))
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
    endpoint() {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        40.0,
                        10.0
                ),

                START
        );
    }
}