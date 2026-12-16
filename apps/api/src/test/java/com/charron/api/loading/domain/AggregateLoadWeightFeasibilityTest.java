package com.charron.api.loading.domain;

import com.charron.api.common.measurement.Weight;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.*;

class AggregateLoadWeightFeasibilityTest {

    private static final Weight CAPACITY =
            new Weight(10_000_000L);

    private LoadWeightFeasibility.AggregateResult evaluate(
            long knownWeightGrams,
            long unknownWeightLines,
            Weight capacity
    ) {

        return LoadWeightFeasibility.evaluateAggregate(
                BigInteger.valueOf(knownWeightGrams),
                unknownWeightLines,
                capacity
        );
    }

    @Test
    void completeLoadWithinCapacityIsFeasible() {

        var result = evaluate(
                8_000_000L,
                0,
                CAPACITY
        );

        assertEquals(
                LoadWeightFeasibility.Status.FEASIBLE,
                result.status()
        );

        assertEquals(
                BigInteger.valueOf(8_000_000L),
                result.knownWeightGrams()
        );

        assertEquals(
                BigInteger.valueOf(8_000_000L),
                result.totalWeightGrams()
        );

        assertEquals(
                2_000_000L,
                result.remainingPayload().grams()
        );
    }

    @Test
    void completeLoadExactlyAtCapacityIsFeasible() {

        var result = evaluate(
                10_000_000L,
                0,
                CAPACITY
        );

        assertEquals(
                LoadWeightFeasibility.Status.FEASIBLE,
                result.status()
        );

        assertEquals(
                0L,
                result.remainingPayload().grams()
        );
    }

    @Test
    void completeLoadExceedingCapacityIsRejected() {

        var result = evaluate(
                11_000_000L,
                0,
                CAPACITY
        );

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );

        assertEquals(
                BigInteger.valueOf(11_000_000L),
                result.totalWeightGrams()
        );

        assertNull(result.remainingPayload());
    }

    @Test
    void incompleteLoadWithKnownOverloadIsRejected() {

        var result = evaluate(
                11_000_000L,
                2,
                CAPACITY
        );

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );

        assertEquals(
                BigInteger.valueOf(11_000_000L),
                result.knownWeightGrams()
        );

        assertEquals(
                2L,
                result.unknownWeightLines()
        );

        assertNull(result.totalWeightGrams());
        assertNull(result.remainingPayload());
    }

    @Test
    void incompleteLoadWithinCapacityIsIndeterminate() {

        var result = evaluate(
                8_000_000L,
                2,
                CAPACITY
        );

        assertEquals(
                LoadWeightFeasibility.Status.INDETERMINATE,
                result.status()
        );

        assertEquals(
                BigInteger.valueOf(8_000_000L),
                result.knownWeightGrams()
        );

        assertNull(result.totalWeightGrams());
        assertNull(result.remainingPayload());

        assertEquals(
                CAPACITY,
                result.availablePayload()
        );
    }

    @Test
    void incompleteLoadAtCapacityIsIndeterminate() {

        var result = evaluate(
                10_000_000L,
                1,
                CAPACITY
        );

        assertEquals(
                LoadWeightFeasibility.Status.INDETERMINATE,
                result.status()
        );

        assertNull(result.remainingPayload());
    }

    @Test
    void unknownEquipmentCapacityIsIndeterminate() {

        var result = evaluate(
                8_000_000L,
                0,
                null
        );

        assertEquals(
                LoadWeightFeasibility.Status.INDETERMINATE,
                result.status()
        );

        assertEquals(
                BigInteger.valueOf(8_000_000L),
                result.totalWeightGrams()
        );

        assertNull(result.availablePayload());
        assertNull(result.remainingPayload());
    }

    @Test
    void preservesKnownSubtotalWhenCapacityAndWeightUnknown() {

        var result = evaluate(
                4_000_000L,
                3,
                null
        );

        assertEquals(
                LoadWeightFeasibility.Status.INDETERMINATE,
                result.status()
        );

        assertEquals(
                BigInteger.valueOf(4_000_000L),
                result.knownWeightGrams()
        );

        assertEquals(
                3L,
                result.unknownWeightLines()
        );

        assertNull(result.totalWeightGrams());
    }

    @Test
    void emptyLoadPreservesFullPayloadCapacity() {

        var result = evaluate(
                0L,
                0,
                CAPACITY
        );

        assertEquals(
                LoadWeightFeasibility.Status.FEASIBLE,
                result.status()
        );

        assertEquals(
                CAPACITY,
                result.remainingPayload()
        );
    }

    @Test
    void positiveWeightExceedsZeroPayloadCapacity() {

        var result = evaluate(
                100_000L,
                0,
                new Weight(0L)
        );

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );
    }

    @Test
    void supportsWeightBeyondJavaLongCapacity() {

        BigInteger knownWeight =
                BigInteger.valueOf(Long.MAX_VALUE)
                        .multiply(BigInteger.TWO);

        var result = LoadWeightFeasibility.evaluateAggregate(
                knownWeight,
                0,
                new Weight(Long.MAX_VALUE)
        );

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );

        assertEquals(
                knownWeight,
                result.knownWeightGrams()
        );

        assertEquals(
                knownWeight,
                result.totalWeightGrams()
        );

        assertNull(result.remainingPayload());
    }

    @Test
    void supportsMaximumRepresentableRemainingPayload() {

        var result = evaluate(
                0L,
                0,
                new Weight(Long.MAX_VALUE)
        );

        assertEquals(
                LoadWeightFeasibility.Status.FEASIBLE,
                result.status()
        );

        assertEquals(
                Long.MAX_VALUE,
                result.remainingPayload().grams()
        );
    }

    @Test
    void rejectsNegativeKnownWeight() {

        assertThrows(
                IllegalArgumentException.class,
                () -> evaluate(
                        -1L,
                        0,
                        CAPACITY
                )
        );
    }

    @Test
    void rejectsNegativeUnknownWeightLineCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> evaluate(
                        100_000L,
                        -1,
                        CAPACITY
                )
        );
    }

    @Test
    void rejectsNullKnownWeight() {

        assertThrows(
                NullPointerException.class,
                () -> LoadWeightFeasibility.evaluateAggregate(
                        null,
                        0,
                        CAPACITY
                )
        );
    }
}