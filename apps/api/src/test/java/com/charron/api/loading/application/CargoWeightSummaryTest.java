package com.charron.api.loading.application;

import com.charron.api.loading.application
        .LoadingEquipmentCargoWeightLookup.CargoWeightSummary;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.*;

class CargoWeightSummaryTest {

    @Test
    void identifiesCompleteCargoWeight() {

        var summary = new CargoWeightSummary(
                3,
                0,
                BigInteger.valueOf(11_000_000L)
        );

        assertTrue(summary.hasCompleteWeight());
        assertTrue(summary.hasAssignedCargo());

        assertEquals(
                BigInteger.valueOf(11_000_000L),
                summary.knownWeightGrams()
        );
    }

    @Test
    void preservesKnownWeightWhenSomeWeightsAreUnknown() {

        var summary = new CargoWeightSummary(
                3,
                1,
                BigInteger.valueOf(11_000_000L)
        );

        assertFalse(summary.hasCompleteWeight());
        assertTrue(summary.hasAssignedCargo());

        assertEquals(
                BigInteger.valueOf(11_000_000L),
                summary.knownWeightGrams()
        );
    }

    @Test
    void representsEmptyEquipmentAssignments() {

        var summary = new CargoWeightSummary(
                0,
                0,
                BigInteger.ZERO
        );

        assertTrue(summary.hasCompleteWeight());
        assertFalse(summary.hasAssignedCargo());
    }

    @Test
    void preservesWeightsBeyondLongCapacity() {

        BigInteger weight = BigInteger
                .valueOf(Long.MAX_VALUE)
                .add(BigInteger.ONE);

        var summary = new CargoWeightSummary(
                2,
                0,
                weight
        );

        assertEquals(
                weight,
                summary.knownWeightGrams()
        );
    }

    @Test
    void rejectsNegativeCargoLineCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CargoWeightSummary(
                        -1,
                        0,
                        BigInteger.ZERO
                )
        );
    }

    @Test
    void rejectsNegativeUnknownWeightCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CargoWeightSummary(
                        1,
                        -1,
                        BigInteger.ZERO
                )
        );
    }

    @Test
    void rejectsUnknownWeightCountExceedingAssignedLines() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CargoWeightSummary(
                        1,
                        2,
                        BigInteger.ZERO
                )
        );
    }

    @Test
    void rejectsNegativeKnownWeight() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CargoWeightSummary(
                        1,
                        0,
                        BigInteger.valueOf(-1)
                )
        );
    }

    @Test
    void rejectsNullKnownWeight() {

        assertThrows(
                NullPointerException.class,
                () -> new CargoWeightSummary(
                        1,
                        0,
                        null
                )
        );
    }
}