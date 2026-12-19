package com.charron.api.planning.domain;

import com.charron.api.common.measurement.Weight;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.charron.api.loading.domain
        .LoadWeightFeasibility.Status.*;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequencePayloadAssessmentTest {

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID CARGO_A =
            UUID.randomUUID();

    private static final UUID CARGO_B =
            UUID.randomUUID();

    private static final Weight CAPACITY =
            new Weight(10_000_000L);

    private static final Map<UUID, Weight> UNIT_WEIGHTS =
            Map.of(

                    CARGO_A,
                    new Weight(3_000_000L),

                    CARGO_B,
                    new Weight(1_000_000L)
            );

    private static final ShipmentGeographicSequence
            CONSOLIDATED =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private static final ShipmentGeographicSequence
            SEQUENTIAL =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY;

    // ========================================================
    // Assessment across all supported sequences
    // ========================================================

    @ParameterizedTest
    @EnumSource(ShipmentGeographicSequence.class)
    void evaluatesPayloadAcrossEverySupportedSequence(

            ShipmentGeographicSequence geographicSequence

    ) {

        var assessment = assess(
                geographicSequence
        );

        List<Long> expectedWeights =
                switch (geographicSequence) {

                    case FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY ->
                            List.of(
                                    6_000_000L,
                                    11_000_000L,
                                    5_000_000L,
                                    0L
                            );

                    case FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY ->
                            List.of(
                                    6_000_000L,
                                    11_000_000L,
                                    6_000_000L,
                                    0L
                            );

                    case SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY ->
                            List.of(
                                    5_000_000L,
                                    11_000_000L,
                                    5_000_000L,
                                    0L
                            );

                    case SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY ->
                            List.of(
                                    5_000_000L,
                                    11_000_000L,
                                    6_000_000L,
                                    0L
                            );

                    case FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY ->
                            List.of(
                                    6_000_000L,
                                    0L,
                                    5_000_000L,
                                    0L
                            );

                    case SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY ->
                            List.of(
                                    5_000_000L,
                                    0L,
                                    6_000_000L,
                                    0L
                            );
                };

        assertEquals(

                expectedWeights.stream()
                        .map(BigInteger::valueOf)
                        .toList(),

                assessment.stops().stream()
                        .map(stop ->
                                stop.after().knownWeightGrams()
                        )
                        .toList()
        );

        long expectedPeak = expectedWeights.stream()

                .mapToLong(Long::longValue)

                .max()

                .orElseThrow();

        assertEquals(

                BigInteger.valueOf(expectedPeak),

                assessment.peakKnownWeightGrams()
        );

        assertEquals(

                BigInteger.valueOf(expectedPeak),

                assessment.peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertEquals(

                expectedPeak > CAPACITY.grams()
                        ? EXCEEDS_CAPACITY
                        : FEASIBLE,

                assessment.status()
        );

        assertEquals(
                BigInteger.ZERO,
                assessment.stops().getFirst()
                        .before().knownWeightGrams()
        );

        assertEquals(
                BigInteger.ZERO,
                assessment.stops().getLast()
                        .after().knownWeightGrams()
        );

        assertEquals(

                CAPACITY,

                assessment.stops().getLast()
                        .after()
                        .remainingPayload()
                        .orElseThrow()
        );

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
    }

    // ========================================================
    // Consolidated versus sequential transportation
    // ========================================================

    @Test
    void consolidatedTransportationExceedsPayload() {

        var assessment = assess(CONSOLIDATED);

        assertEquals(
                EXCEEDS_CAPACITY,
                assessment.status()
        );

        assertEquals(

                BigInteger.valueOf(11_000_000L),

                assessment.peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertEquals(
                1,
                assessment.overloadedStops().size()
        );

        assertEquals(

                SECOND_PICKUP,

                assessment.overloadedStops()
                        .getFirst()
                        .stop()
                        .action()
        );

        assertTrue(
                assessment.minimumRemainingPayload()
                        .isEmpty()
        );
    }

    @Test
    void sequentialTransportationRemainsFeasible() {

        var assessment = assess(SEQUENTIAL);

        assertEquals(
                FEASIBLE,
                assessment.status()
        );

        assertEquals(

                BigInteger.valueOf(6_000_000L),

                assessment.peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertEquals(

                new Weight(4_000_000L),

                assessment.minimumRemainingPayload()
                        .orElseThrow()
        );

        assertTrue(
                assessment.overloadedStops().isEmpty()
        );

        assertEquals(

                CAPACITY,

                assessment.stop(FIRST_DELIVERY)

                        .after()
                        .remainingPayload()
                        .orElseThrow()
        );
    }

    @Test
    void deliveryRecoversAvailablePayloadAfterOverload() {

        var assessment = assess(CONSOLIDATED);

        assertEquals(

                EXCEEDS_CAPACITY,

                assessment.stop(SECOND_PICKUP)
                        .after().status()
        );

        assertEquals(

                FEASIBLE,

                assessment.stop(FIRST_DELIVERY)
                        .after().status()
        );

        assertEquals(

                new Weight(5_000_000L),

                assessment.stop(FIRST_DELIVERY)
                        .after()
                        .remainingPayload()
                        .orElseThrow()
        );

        // Later recovery does not make an earlier
        // overloaded transportation leg feasible.

        assertEquals(
                EXCEEDS_CAPACITY,
                assessment.status()
        );
    }

    // ========================================================
    // Payload capacity boundaries
    // ========================================================

    @Test
    void exactPayloadCapacityIsFeasible() {

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        context(CONSOLIDATED),

                        UNIT_WEIGHTS,

                        new Weight(11_000_000L)
                );

        assertEquals(
                FEASIBLE,
                assessment.status()
        );

        assertEquals(

                new Weight(0L),

                assessment.minimumRemainingPayload()
                        .orElseThrow()
        );
    }

    @Test
    void zeroPayloadCannotAccommodatePositiveWeight() {

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        context(SEQUENTIAL),

                        UNIT_WEIGHTS,

                        new Weight(0L)
                );

        assertEquals(
                EXCEEDS_CAPACITY,
                assessment.status()
        );

        assertEquals(
                2,
                assessment.overloadedStops().size()
        );
    }

    @Test
    void unknownEquipmentPayloadIsIndeterminate() {

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        context(CONSOLIDATED),

                        UNIT_WEIGHTS,

                        null
                );

        assertEquals(
                INDETERMINATE,
                assessment.status()
        );

        assertTrue(
                assessment.availablePayload().isEmpty()
        );

        assertEquals(

                BigInteger.valueOf(11_000_000L),

                assessment.peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertTrue(
                assessment.minimumRemainingPayload()
                        .isEmpty()
        );
    }

    // ========================================================
    // Unknown cargo weight
    // ========================================================

    @Test
    void missingCargoWeightPreventsCompleteAssessment() {

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        context(CONSOLIDATED),

                        Map.of(
                                CARGO_A,
                                UNIT_WEIGHTS.get(CARGO_A)
                        ),

                        CAPACITY
                );

        var combined = assessment.stop(SECOND_PICKUP)
                .after();

        assertEquals(
                INDETERMINATE,
                combined.status()
        );

        assertEquals(

                BigInteger.valueOf(6_000_000L),

                combined.knownWeightGrams()
        );

        assertTrue(
                combined.totalWeightGrams().isEmpty()
        );

        assertEquals(
                1,
                combined.cargoLinesWithoutWeight().size()
        );

        assertEquals(

                CARGO_B,

                combined.cargoLinesWithoutWeight()
                        .getFirst().cargoId()
        );

        assertTrue(
                combined.shipmentsWithoutCargoComposition()
                        .isEmpty()
        );

        assertEquals(
                INDETERMINATE,
                assessment.status()
        );

        assertTrue(
                assessment.peakTotalWeightGrams().isEmpty()
        );
    }

    @Test
    void knownSubtotalEstablishesOverloadDespiteUnknownWeights() {

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        context(CONSOLIDATED),

                        Map.of(
                                CARGO_A,
                                UNIT_WEIGHTS.get(CARGO_A)
                        ),

                        new Weight(5_000_000L)
                );

        var combined = assessment.stop(SECOND_PICKUP)
                .after();

        assertEquals(
                EXCEEDS_CAPACITY,
                combined.status()
        );

        assertEquals(
                EXCEEDS_CAPACITY,
                assessment.status()
        );

        assertFalse(
                combined.hasCompleteWeightInformation()
        );

        assertEquals(

                BigInteger.valueOf(6_000_000L),

                assessment.peakKnownWeightGrams()
        );

        assertTrue(
                assessment.peakTotalWeightGrams().isEmpty()
        );
    }

    @Test
    void unknownCargoWeightIsRemovedWhenShipmentIsDelivered() {

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        context(CONSOLIDATED),

                        Map.of(
                                CARGO_B,
                                UNIT_WEIGHTS.get(CARGO_B)
                        ),

                        CAPACITY
                );

        assertEquals(

                INDETERMINATE,

                assessment.stop(SECOND_PICKUP)
                        .after().status()
        );

        var remaining = assessment.stop(FIRST_DELIVERY)
                .after();

        assertEquals(
                FEASIBLE,
                remaining.status()
        );

        assertTrue(
                remaining.hasCompleteWeightInformation()
        );

        assertEquals(

                new Weight(5_000_000L),

                remaining.remainingPayload()
                        .orElseThrow()
        );

        assertEquals(
                INDETERMINATE,
                assessment.status()
        );
    }

    // ========================================================
    // Unspecified shipment cargo composition
    // ========================================================

    @Test
    void unspecifiedCompositionIsNotTreatedAsZeroWeight() {

        var cargoContext = context(

                CONSOLIDATED,

                List.of(),

                List.of(cargo(CARGO_B, 5))
        );

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        cargoContext,

                        UNIT_WEIGHTS,

                        CAPACITY
                );

        var firstPickup = assessment.stop(FIRST_PICKUP)
                .after();

        assertEquals(
                INDETERMINATE,
                firstPickup.status()
        );

        assertEquals(

                BigInteger.ZERO,

                firstPickup.knownWeightGrams()
        );

        assertTrue(
                firstPickup.totalWeightGrams().isEmpty()
        );

        assertTrue(
                firstPickup.cargoLinesWithoutWeight()
                        .isEmpty()
        );

        assertEquals(
                1,
                firstPickup.shipmentsWithoutCargoComposition()
                        .size()
        );

        assertTrue(

                firstPickup.shipmentsWithoutCargoComposition()

                        .contains(
                                cargoContext.sequence()
                                        .firstShipment()
                                        .shipmentId()
                        )
        );

        assertFalse(
                firstPickup.hasCompleteWeightInformation()
        );
    }

    @Test
    void knownOverloadTakesPrecedenceOverUnspecifiedComposition() {

        var cargoContext = context(

                CONSOLIDATED,

                List.of(),

                List.of(cargo(CARGO_B, 11))
        );

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        cargoContext,

                        UNIT_WEIGHTS,

                        CAPACITY
                );

        var combined = assessment.stop(SECOND_PICKUP)
                .after();

        assertEquals(
                EXCEEDS_CAPACITY,
                combined.status()
        );

        assertEquals(
                EXCEEDS_CAPACITY,
                assessment.status()
        );

        assertFalse(
                combined.hasCompleteWeightInformation()
        );

        assertEquals(

                BigInteger.valueOf(11_000_000L),

                combined.knownWeightGrams()
        );

        assertTrue(
                combined.totalWeightGrams().isEmpty()
        );
    }

    // ========================================================
    // Shared cargo catalog definitions
    // ========================================================

    @Test
    void aggregatesSharedCargoTypeAcrossSeparateShipments() {

        var cargoContext = context(

                CONSOLIDATED,

                List.of(cargo(CARGO_A, 2)),

                List.of(cargo(CARGO_A, 1))
        );

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        cargoContext,

                        UNIT_WEIGHTS,

                        CAPACITY
                );

        assertEquals(
                FEASIBLE,
                assessment.status()
        );

        assertEquals(

                BigInteger.valueOf(9_000_000L),

                assessment.peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertEquals(

                BigInteger.valueOf(3_000_000L),

                assessment.stop(FIRST_DELIVERY)

                        .after()
                        .knownWeightGrams()
        );
    }

    // ========================================================
    // Numeric precision
    // ========================================================

    @Test
    void aggregateWeightDoesNotOverflowLongRange() {

        var cargoContext = context(

                CONSOLIDATED,

                List.of(
                        cargo(CARGO_A, Integer.MAX_VALUE)
                ),

                List.of(cargo(CARGO_B, 1))
        );

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        cargoContext,

                        Map.of(

                                CARGO_A,
                                new Weight(Long.MAX_VALUE),

                                CARGO_B,
                                new Weight(1L)
                        ),

                        CAPACITY
                );

        BigInteger expected = BigInteger

                .valueOf(Long.MAX_VALUE)

                .multiply(
                        BigInteger.valueOf(
                                Integer.MAX_VALUE
                        )
                )

                .add(BigInteger.ONE);

        assertEquals(

                expected,

                assessment.peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertEquals(
                EXCEEDS_CAPACITY,
                assessment.status()
        );
    }

    // ========================================================
    // Immutability
    // ========================================================

    @Test
    void assessmentRetainsCalculatedWeightSnapshot() {

        Map<UUID, Weight> weights =
                new HashMap<>(UNIT_WEIGHTS);

        var assessment =
                ShipmentSequencePayloadAssessment.assess(

                        context(CONSOLIDATED),

                        weights,

                        CAPACITY
                );

        weights.clear();

        assertEquals(

                BigInteger.valueOf(11_000_000L),

                assessment.peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.stops().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.overloadedStops().clear()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> assessment.stop(SECOND_PICKUP)
                        .after()
                        .cargoLinesWithoutWeight()
                        .clear()
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static ShipmentSequencePayloadAssessment assess(
            ShipmentGeographicSequence geographicSequence
    ) {

        return ShipmentSequencePayloadAssessment.assess(

                context(geographicSequence),

                UNIT_WEIGHTS,

                CAPACITY
        );
    }

    private static ShipmentSequenceCargoContext context(
            ShipmentGeographicSequence geographicSequence
    ) {

        return context(

                geographicSequence,

                List.of(cargo(CARGO_A, 2)),

                List.of(cargo(CARGO_B, 5))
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

    private static ShipmentCargo cargo(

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