package com.charron.api.planning.domain;

import com.charron.api.common.measurement.Weight;
import com.charron.api.routing.domain.TruckRoutingProfile;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceRoutingProfileResolverTest {

    private static final TruckRoutingProfile BASELINE =
            new TruckRoutingProfile(

                    new Weight(15_000_000L),

                    18_000L,

                    2_500L,

                    4_000L,

                    5
            );

    @Test
    void calculatesGrossOperatingWeight() {

        var result = ShipmentSequenceRoutingProfileResolver
                .resolve(

                        BASELINE,

                        Optional.of(
                                BigInteger.valueOf(8_000_000L)
                        )
                );

        assertEquals(

                new Weight(23_000_000L),

                result.grossOperatingWeight()
        );

        assertTrue(result.hasCompleteCharacteristics());
    }

    @Test
    void preservesVehicleDimensionsAndAxleCount() {

        var result = ShipmentSequenceRoutingProfileResolver
                .resolve(

                        BASELINE,

                        Optional.of(
                                BigInteger.valueOf(8_000_000L)
                        )
                );

        assertEquals(

                BASELINE.overallLengthMillimeters(),

                result.overallLengthMillimeters()
        );

        assertEquals(

                BASELINE.overallWidthMillimeters(),

                result.overallWidthMillimeters()
        );

        assertEquals(

                BASELINE.overallHeightMillimeters(),

                result.overallHeightMillimeters()
        );

        assertEquals(

                BASELINE.axleCount(),

                result.axleCount()
        );
    }

    @Test
    void resolvesChangingPayloadAcrossTransportationLegs() {

        long[] plannedCargoWeights = {

                8_000_000L,

                13_000_000L,

                5_000_000L,

                0L
        };

        long[] expectedGrossWeights = {

                23_000_000L,

                28_000_000L,

                20_000_000L,

                15_000_000L
        };

        for (int index = 0;
             index < plannedCargoWeights.length;
             index++) {

            var result = ShipmentSequenceRoutingProfileResolver
                    .resolve(

                            BASELINE,

                            Optional.of(
                                    BigInteger.valueOf(
                                            plannedCargoWeights[index]
                                    )
                            )
                    );

            assertEquals(

                    expectedGrossWeights[index],

                    result.grossOperatingWeight().grams()
            );
        }

        assertEquals(

                new Weight(15_000_000L),

                BASELINE.grossOperatingWeight()
        );
    }

    @Test
    void knownZeroPayloadPreservesBaselineWeight() {

        var result = ShipmentSequenceRoutingProfileResolver
                .resolve(

                        BASELINE,

                        Optional.of(BigInteger.ZERO)
                );

        assertEquals(BASELINE, result);
    }

    @Test
    void unknownPayloadDoesNotBecomeZero() {

        var result = ShipmentSequenceRoutingProfileResolver
                .resolve(

                        BASELINE,

                        Optional.empty()
                );

        assertNull(result.grossOperatingWeight());

        assertFalse(result.hasCompleteCharacteristics());

        assertEquals(

                BASELINE.axleCount(),

                result.axleCount()
        );
    }

    @Test
    void unknownBaselineWeightRemainsUnknown() {

        var incompleteBaseline = new TruckRoutingProfile(

                null,

                18_000L,

                2_500L,

                4_000L,

                5
        );

        var result = ShipmentSequenceRoutingProfileResolver
                .resolve(

                        incompleteBaseline,

                        Optional.of(
                                BigInteger.valueOf(8_000_000L)
                        )
                );

        assertNull(result.grossOperatingWeight());

        assertFalse(result.hasCompleteCharacteristics());
    }

    @Test
    void doesNotInventMissingVehicleCharacteristics() {

        var incompleteBaseline = new TruckRoutingProfile(

                new Weight(15_000_000L),

                null,

                2_500L,

                4_000L,

                null
        );

        var result = ShipmentSequenceRoutingProfileResolver
                .resolve(

                        incompleteBaseline,

                        Optional.of(
                                BigInteger.valueOf(8_000_000L)
                        )
                );

        assertEquals(

                new Weight(23_000_000L),

                result.grossOperatingWeight()
        );

        assertNull(result.overallLengthMillimeters());

        assertNull(result.axleCount());

        assertFalse(result.hasCompleteCharacteristics());
    }

    @Test
    void rejectsNegativeCargoWeight() {

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceRoutingProfileResolver
                        .resolve(

                                BASELINE,

                                Optional.of(
                                        BigInteger.valueOf(-1L)
                                )
                        )
        );
    }

    @Test
    void rejectsUnrepresentableGrossOperatingWeight() {

        assertThrows(

                ArithmeticException.class,

                () -> ShipmentSequenceRoutingProfileResolver
                        .resolve(

                                BASELINE,

                                Optional.of(
                                        BigInteger.valueOf(
                                                Long.MAX_VALUE
                                        )
                                )
                        )
        );
    }

    @Test
    void rejectsMissingBaselineProfile() {

        assertThrows(

                NullPointerException.class,

                () -> ShipmentSequenceRoutingProfileResolver
                        .resolve(

                                null,

                                Optional.of(BigInteger.ZERO)
                        )
        );
    }

    @Test
    void rejectsMissingPayloadEvidenceContainer() {

        assertThrows(

                NullPointerException.class,

                () -> ShipmentSequenceRoutingProfileResolver
                        .resolve(

                                BASELINE,

                                null
                        )
        );
    }
}