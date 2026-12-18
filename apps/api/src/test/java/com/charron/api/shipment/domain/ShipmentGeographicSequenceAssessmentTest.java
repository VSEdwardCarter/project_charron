package com.charron.api.shipment.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.charron.api.shipment.domain.ShipmentGeographicSequence.*;
import static org.junit.jupiter.api.Assertions.*;

class ShipmentGeographicSequenceAssessmentTest {

    private final ShipmentGeographicRelationship relationship =
            new ShipmentGeographicRelationship(
                    200.0,
                    200.0,
                    100.0,
                    100.0,
                    300.0,
                    100.0
            );

    @Test
    void assessesEveryTransportationSequence() {

        List<ShipmentGeographicSequenceAssessment> assessments =
                ShipmentGeographicSequenceAssessment.assessAll(
                        relationship
                );

        assertEquals(6, assessments.size());

        assertEquals(
                6L,
                assessments.stream()
                        .map(ShipmentGeographicSequenceAssessment::sequence)
                        .distinct()
                        .count()
        );

        assertEquals(
                4L,
                assessments.stream()
                        .filter(assessment ->
                                assessment.pattern()
                                        == Pattern.CONSOLIDATED
                        )
                        .count()
        );

        assertEquals(
                2L,
                assessments.stream()
                        .filter(assessment ->
                                assessment.pattern()
                                        == Pattern.SEQUENTIAL
                        )
                        .count()
        );
    }

    @Test
    void calculatesIndependentTransportationBaseline() {

        ShipmentGeographicSequenceAssessment assessment =
                new ShipmentGeographicSequenceAssessment(
                        FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY,
                        relationship
                );

        assertEquals(
                400.0,
                assessment.estimatedIndependentDistanceMeters()
        );
    }

    @Test
    void calculatesPositiveDistanceReduction() {

        ShipmentGeographicSequenceAssessment assessment =
                new ShipmentGeographicSequenceAssessment(
                        FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY,
                        relationship
                );

        assertEquals(
                300.0,
                assessment.estimatedSequenceDistanceMeters()
        );

        assertEquals(
                100.0,
                assessment.estimatedDistanceReductionMeters()
        );

        assertEquals(
                0.25,
                assessment.estimatedDistanceReductionFraction()
                        .orElseThrow()
        );

        assertEquals(
                0.0,
                assessment.estimatedEmptyTransferDistanceMeters()
        );
    }

    @Test
    void calculatesNegativeDistanceReduction() {

        ShipmentGeographicSequenceAssessment assessment =
                new ShipmentGeographicSequenceAssessment(
                        FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY,
                        relationship
                );

        assertEquals(
                500.0,
                assessment.estimatedSequenceDistanceMeters()
        );

        assertEquals(
                -100.0,
                assessment.estimatedDistanceReductionMeters()
        );

        assertEquals(
                -0.25,
                assessment.estimatedDistanceReductionFraction()
                        .orElseThrow()
        );

        assertEquals(
                100.0,
                assessment.estimatedEmptyTransferDistanceMeters()
        );
    }

    @Test
    void calculatesNeutralDistanceReduction() {

        ShipmentGeographicSequenceAssessment assessment =
                new ShipmentGeographicSequenceAssessment(
                        FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY,
                        relationship
                );

        assertEquals(
                400.0,
                assessment.estimatedSequenceDistanceMeters()
        );

        assertEquals(
                0.0,
                assessment.estimatedDistanceReductionMeters()
        );

        assertEquals(
                0.0,
                assessment.estimatedDistanceReductionFraction()
                        .orElseThrow()
        );
    }

    @Test
    void zeroDistanceBaselineHasUndefinedReductionFraction() {

        ShipmentGeographicRelationship zeroDistance =
                new ShipmentGeographicRelationship(
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0
                );

        for (ShipmentGeographicSequenceAssessment assessment :
                ShipmentGeographicSequenceAssessment.assessAll(
                        zeroDistance
                )) {

            assertEquals(
                    0.0,
                    assessment.estimatedDistanceReductionMeters()
            );

            assertTrue(
                    assessment.estimatedDistanceReductionFraction()
                            .isEmpty()
            );
        }
    }

    @Test
    void rejectsMissingSequence() {

        assertThrows(
                NullPointerException.class,
                () -> new ShipmentGeographicSequenceAssessment(
                        null,
                        relationship
                )
        );
    }

    @Test
    void rejectsMissingRelationship() {

        assertThrows(
                NullPointerException.class,
                () -> new ShipmentGeographicSequenceAssessment(
                        FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY,
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> ShipmentGeographicSequenceAssessment.assessAll(
                        null
                )
        );
    }
}