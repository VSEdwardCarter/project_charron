package com.charron.api.planning.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.loading.domain.CargoPlacement;
import com.charron.api.loading.domain.CargoSpatialFeasibility;
import com.charron.api.loading.domain.LoadCargoPlacement;
import com.charron.api.loading.domain.PlacementComputationBudget;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.charron.api.loading.domain
        .CargoSpatialFeasibility.Orientation.*;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static com.charron.api.planning.domain
        .ShipmentSequenceLoadingTransitionAssessment.Status.*;

import static com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Applicability.*;

import static com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.CargoScope.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShipmentSequenceLoadingTransitionAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID SPACE_ID =
            UUID.randomUUID();

    private static final UUID CARGO_ID =
            UUID.randomUUID();

    private static final UUID LINE_A =
            UUID.randomUUID();

    private static final UUID LINE_B =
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
    // Retained cargo positions
    // ========================================================

    @Test
    void unchangedRetainedPositionsDoNotIndicateReconfiguration() {

        var assessment = compareSecondPickup(

                originalArrangement(),

                List.of(

                        placement(LINE_A, 0, 0, ORIGINAL),

                        placement(LINE_A, 1, 1000, ORIGINAL),

                        placement(LINE_B, 0, 2000, ORIGINAL)
                )
        );

        var transition = assessment.stop(SECOND_PICKUP);

        assertEquals(
                RETAINED_POSITIONS_UNCHANGED,
                transition.status()
        );

        assertEquals(

                2L,

                transition.unchangedRetainedPositionCount()
                        .orElseThrow()
        );

        assertEquals(

                0L,

                transition.changedRetainedPositionCount()
                        .orElseThrow()
        );

        assertFalse(
                transition.indicatesReconfiguration()
        );

        // Unchanged positions do not establish
        // unobstructed operational access.

        assertEquals(

                UNDETERMINED,

                assessment
                        .selectedArrangementReconfigurationAssumptions(
                                PLANNED_SHIPMENTS_ONLY
                        )
                        .get(SECOND_PICKUP)
        );
    }

    @Test
    void identifiesRepositionedRetainedCargo() {

        var assessment = compareSecondPickup(

                originalArrangement(),

                List.of(

                        placement(LINE_A, 0, 0, ORIGINAL),

                        placement(LINE_A, 1, 2000, ORIGINAL),

                        placement(LINE_B, 0, 1000, ORIGINAL)
                )
        );

        var transition = assessment.stop(SECOND_PICKUP);

        assertEquals(
                RETAINED_POSITIONS_CHANGED,
                transition.status()
        );

        assertEquals(

                1L,

                transition.unchangedRetainedPositionCount()
                        .orElseThrow()
        );

        assertEquals(

                1L,

                transition.changedRetainedPositionCount()
                        .orElseThrow()
        );

        assertTrue(
                transition.indicatesReconfiguration()
        );

        assertEquals(

                List.of(transition),

                assessment.reconfigurationStops()
        );
    }

    @Test
    void detectsWhenAllRetainedPositionsChange() {

        var assessment = compareSecondPickup(

                originalArrangement(),

                List.of(

                        placement(LINE_A, 0, 2000, ORIGINAL),

                        placement(LINE_A, 1, 3000, ORIGINAL),

                        placement(LINE_B, 0, 0, ORIGINAL)
                )
        );

        var transition = assessment.stop(SECOND_PICKUP);

        assertEquals(

                0L,

                transition.unchangedRetainedPositionCount()
                        .orElseThrow()
        );

        assertEquals(

                2L,

                transition.changedRetainedPositionCount()
                        .orElseThrow()
        );
    }

    // ========================================================
    // Interchangeable units
    // ========================================================

    @Test
    void exchangedUnitIndexesDoNotIndicatePhysicalMovement() {

        var assessment = compareSecondPickup(

                originalArrangement(),

                List.of(

                        placement(LINE_A, 1, 0, ORIGINAL),

                        placement(LINE_A, 0, 1000, ORIGINAL),

                        placement(LINE_B, 0, 2000, ORIGINAL)
                )
        );

        var transition = assessment.stop(SECOND_PICKUP);

        assertEquals(
                RETAINED_POSITIONS_UNCHANGED,
                transition.status()
        );

        assertEquals(

                0L,

                transition.changedRetainedPositionCount()
                        .orElseThrow()
        );

        assertEquals(

                2L,

                transition.unchangedRetainedPositionCount()
                        .orElseThrow()
        );
    }

    // ========================================================
    // Orientation changes
    // ========================================================

    @Test
    void detectsReorientationAtUnchangedCoordinates() {

        var assessment = compareSecondPickup(

                originalArrangement(),

                List.of(

                        placement(LINE_A, 0, 0, ROTATED_90),

                        placement(LINE_A, 1, 1000, ORIGINAL),

                        placement(LINE_B, 0, 2000, ORIGINAL)
                )
        );

        var transition = assessment.stop(SECOND_PICKUP);

        assertEquals(
                RETAINED_POSITIONS_CHANGED,
                transition.status()
        );

        assertEquals(

                1L,

                transition.changedRetainedPositionCount()
                        .orElseThrow()
        );
    }

    // ========================================================
    // Shipment ownership
    // ========================================================

    @Test
    void cargoFromAnotherShipmentCannotReplaceRetainedPositions() {

        // Both shipments use the same catalog cargo ID.
        // Shipment B occupies a former position of shipment A.

        var assessment = compareSecondPickup(

                originalArrangement(),

                List.of(

                        placement(LINE_A, 0, 0, ORIGINAL),

                        placement(LINE_A, 1, 2000, ORIGINAL),

                        placement(LINE_B, 0, 1000, ORIGINAL)
                )
        );

        var transition = assessment.stop(SECOND_PICKUP);

        assertEquals(
                1,
                transition.retainedLines().size()
        );

        var comparison = transition.retainedLines()
                .getFirst();

        assertEquals(
                LINE_A,
                comparison.shipmentCargoId()
        );

        assertEquals(
                CARGO_ID,
                comparison.cargoId()
        );

        assertEquals(
                2L,
                comparison.quantity()
        );

        assertEquals(
                1L,
                comparison.changedPositions()
        );
    }

    // ========================================================
    // Unknown arrangements
    // ========================================================

    @Test
    void invalidatedAfterArrangementMakesTransitionIndeterminate() {

        var context = context(CONSOLIDATED);

        var cargoStop = context.stop(SECOND_PICKUP);

        var before = validatedState(

                cargoStop.cargoBefore(),

                originalArrangement()
        );

        var after = indeterminateState(
                cargoStop.cargoAfter()
        );

        var assessment = assessControlledTransition(

                new ShipmentSequenceSpatialAssessment
                        .StopSpatialAssessment(

                        cargoStop,

                        before,

                        after
                )
        );

        var transition = assessment.stop(SECOND_PICKUP);

        assertEquals(
                INDETERMINATE,
                transition.status()
        );

        assertTrue(
                transition.changedRetainedPositionCount()
                        .isEmpty()
        );

        assertTrue(
                transition.unchangedRetainedPositionCount()
                        .isEmpty()
        );

        assertTrue(
                assessment.hasIndeterminateTransitions()
        );

        assertEquals(

                UNDETERMINED,

                assessment
                        .selectedArrangementReconfigurationAssumptions(
                                PLANNED_SHIPMENTS_ONLY
                        )
                        .get(SECOND_PICKUP)
        );
    }

    @Test
    void unknownBeforeArrangementPreventsTransitionComparison() {

        var context = context(CONSOLIDATED);

        var cargoStop = context.stop(SECOND_PICKUP);

        var assessment = assessControlledTransition(

                new ShipmentSequenceSpatialAssessment
                        .StopSpatialAssessment(

                        cargoStop,

                        indeterminateState(
                                cargoStop.cargoBefore()
                        ),

                        validatedState(

                                cargoStop.cargoAfter(),

                                List.of(

                                        placement(
                                                LINE_A,
                                                0,
                                                0,
                                                ORIGINAL
                                        ),

                                        placement(
                                                LINE_A,
                                                1,
                                                1000,
                                                ORIGINAL
                                        ),

                                        placement(
                                                LINE_B,
                                                0,
                                                2000,
                                                ORIGINAL
                                        )
                                )
                        )
                )
        );

        assertEquals(

                INDETERMINATE,

                assessment.stop(SECOND_PICKUP)
                        .status()
        );
    }

    // ========================================================
    // Conditional handling assumptions
    // ========================================================

    @Test
    void changedPositionsRequireReconfigurationForSelectedArrangement() {

        var assessment = compareSecondPickup(

                originalArrangement(),

                List.of(

                        placement(LINE_A, 0, 0, ORIGINAL),

                        placement(LINE_A, 1, 2000, ORIGINAL),

                        placement(LINE_B, 0, 1000, ORIGINAL)
                )
        );

        assertEquals(

                REQUIRED,

                assessment
                        .selectedArrangementReconfigurationAssumptions(
                                PLANNED_SHIPMENTS_ONLY
                        )
                        .get(SECOND_PICKUP)
        );

        assertEquals(

                REQUIRED,

                assessment
                        .selectedArrangementReconfigurationAssumptions(
                                ADDITIONAL_CARGO_UNCONFIRMED
                        )
                        .get(SECOND_PICKUP)
        );
    }

    // ========================================================
    // Integration with the actual placement engine
    // ========================================================

    @Test
    void sequentialTransportationHasNoRetainedCargo() {

        var cargo = new Cargo(

                CARGO_ID,

                "Test cargo",

                null,

                null
        );

        cargo.setMeasurements(

                new CargoMeasurements(

                        new Weight(1000L),

                        new Dimensions(1000, 1000, 1000)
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

        var spatialAssessment =
                ShipmentSequenceSpatialAssessment.assess(

                        context(SEQUENTIAL),

                        Map.of(CARGO_ID, cargo),

                        SPACE_ID,

                        new CargoSpaceSpecifications(

                                CargoSpaceType.ENCLOSED,

                                3000,

                                1000,

                                1000L
                        ),

                        1000,

                        PlacementComputationBudget.limited(
                                500_000_000L
                        )
                );

        var assessment =
                ShipmentSequenceLoadingTransitionAssessment
                        .assess(spatialAssessment);

        assertEquals(
                ShipmentSequenceSpatialAssessment.Status.FITS,
                spatialAssessment.status()
        );

        assertEquals(
                4,
                assessment.stops().size()
        );

        var plannedAssumptions =

                assessment
                        .selectedArrangementReconfigurationAssumptions(
                                PLANNED_SHIPMENTS_ONLY
                        );

        var additionalCargoAssumptions =

                assessment
                        .selectedArrangementReconfigurationAssumptions(
                                ADDITIONAL_CARGO_UNCONFIRMED
                        );

        for (var stop : assessment.stops()) {

            assertEquals(
                    NO_RETAINED_CARGO,
                    stop.status()
            );

            assertTrue(
                    stop.retainedShipmentIds().isEmpty()
            );

            assertEquals(

                    0L,

                    stop.changedRetainedPositionCount()
                            .orElseThrow()
            );

            assertEquals(

                    NOT_REQUIRED,

                    plannedAssumptions.get(
                            stop.stop().action()
                    )
            );

            assertEquals(

                    UNDETERMINED,

                    additionalCargoAssumptions.get(
                            stop.stop().action()
                    )
            );
        }

        assertTrue(
                assessment.reconfigurationStops().isEmpty()
        );
    }

    // ========================================================
    // Immutability
    // ========================================================

    @Test
    void transitionEvidenceIsImmutable() {

        var assessment = compareSecondPickup(

                originalArrangement(),

                List.of(

                        placement(LINE_A, 0, 0, ORIGINAL),

                        placement(LINE_A, 1, 1000, ORIGINAL),

                        placement(LINE_B, 0, 2000, ORIGINAL)
                )
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.stops().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.stop(SECOND_PICKUP)
                        .retainedLines()
                        .clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.stop(SECOND_PICKUP)
                        .retainedShipmentIds()
                        .clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment
                        .selectedArrangementReconfigurationAssumptions(
                                PLANNED_SHIPMENTS_ONLY
                        )
                        .clear()
        );
    }

    // ========================================================
    // Controlled spatial evidence fixtures
    // ========================================================

    private static ShipmentSequenceLoadingTransitionAssessment
    compareSecondPickup(

            List<LoadCargoPlacement> before,

            List<LoadCargoPlacement> after

    ) {

        var context = context(CONSOLIDATED);

        var cargoStop = context.stop(SECOND_PICKUP);

        return assessControlledTransition(

                new ShipmentSequenceSpatialAssessment
                        .StopSpatialAssessment(

                        cargoStop,

                        validatedState(
                                cargoStop.cargoBefore(),
                                before
                        ),

                        validatedState(
                                cargoStop.cargoAfter(),
                                after
                        )
                )
        );
    }

    private static ShipmentSequenceLoadingTransitionAssessment
    assessControlledTransition(

            ShipmentSequenceSpatialAssessment
                    .StopSpatialAssessment stop

    ) {

        // Mock only the upstream sequence assessment.
        // SpatialState and cargo placement records remain
        // real immutable domain values.

        var spatialAssessment = mock(
                ShipmentSequenceSpatialAssessment.class
        );

        when(spatialAssessment.stops())
                .thenReturn(List.of(stop));

        return ShipmentSequenceLoadingTransitionAssessment
                .assess(spatialAssessment);
    }

    private static ShipmentSequenceSpatialAssessment.SpatialState
    validatedState(

            ShipmentSequenceCargoContext.CargoState state,

            List<LoadCargoPlacement> placements

    ) {

        return new ShipmentSequenceSpatialAssessment
                .SpatialState(

                state,

                ShipmentSequenceSpatialAssessment
                        .Status.FITS,

                ShipmentSequenceSpatialAssessment
                        .Reason.VALIDATED_ARRANGEMENT,

                "Controlled validated arrangement fixture",

                cargoVolume(state),

                BigInteger.valueOf(4_000_000_000L),

                List.of(),

                placements
        );
    }

    private static ShipmentSequenceSpatialAssessment.SpatialState
    indeterminateState(

            ShipmentSequenceCargoContext.CargoState state

    ) {

        return new ShipmentSequenceSpatialAssessment
                .SpatialState(

                state,

                ShipmentSequenceSpatialAssessment
                        .Status.INDETERMINATE,

                ShipmentSequenceSpatialAssessment
                        .Reason.COMPUTATION_LIMIT,

                "Arrangement could not be established",

                cargoVolume(state),

                BigInteger.valueOf(4_000_000_000L),

                List.of(),

                List.of()
        );
    }

    private static BigInteger cargoVolume(

            ShipmentSequenceCargoContext.CargoState state

    ) {

        return BigInteger

                .valueOf(state.knownCargoQuantity())

                .multiply(
                        BigInteger.valueOf(1_000_000_000L)
                );
    }

    private static List<LoadCargoPlacement>
    originalArrangement() {

        return List.of(

                placement(LINE_A, 0, 0, ORIGINAL),

                placement(LINE_A, 1, 1000, ORIGINAL)
        );
    }

    private static LoadCargoPlacement placement(

            UUID lineId,

            long unitIndex,

            long xMm,

            CargoSpatialFeasibility.Orientation orientation

    ) {

        return new LoadCargoPlacement(

                lineId,

                new CargoPlacement(

                        CARGO_ID,

                        SPACE_ID,

                        unitIndex,

                        xMm,

                        0L,

                        0L,

                        orientation
                )
        );
    }

    // ========================================================
    // Shipment fixtures
    // ========================================================

    private static ShipmentSequenceCargoContext context(

            ShipmentGeographicSequence geographicSequence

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

                shipment(

                        first,

                        List.of(
                                new ShipmentCargo(
                                        LINE_A,
                                        CARGO_ID,
                                        2
                                )
                        )
                ),

                shipment(

                        second,

                        List.of(
                                new ShipmentCargo(
                                        LINE_B,
                                        CARGO_ID,
                                        1
                                )
                        )
                )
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