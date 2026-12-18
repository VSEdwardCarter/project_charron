package com.charron.api.shipment.domain;

import org.junit.jupiter.api.Test;

import static com.charron.api.shipment.domain.ShipmentGeographicSequence.*;
import static org.junit.jupiter.api.Assertions.*;

class ShipmentGeographicSequenceTest {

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
    void calculatesConsolidatedSequenceDistances() {

        assertEquals(
                300.0,
                FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY
                        .estimatedDistanceMeters(relationship)
        );

        assertEquals(
                400.0,
                FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY
                        .estimatedDistanceMeters(relationship)
        );

        assertEquals(
                400.0,
                SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY
                        .estimatedDistanceMeters(relationship)
        );

        assertEquals(
                500.0,
                SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY
                        .estimatedDistanceMeters(relationship)
        );
    }

    @Test
    void calculatesSequentialTransportationDistances() {

        assertEquals(
                500.0,
                FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                        .estimatedDistanceMeters(relationship)
        );

        assertEquals(
                700.0,
                SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY
                        .estimatedDistanceMeters(relationship)
        );
    }

    @Test
    void classifiesTransportationPatterns() {

        int consolidated = 0;

        int sequential = 0;

        for (ShipmentGeographicSequence sequence : values()) {

            switch (sequence.pattern()) {

                case CONSOLIDATED -> consolidated++;

                case SEQUENTIAL -> sequential++;
            }
        }

        assertEquals(4, consolidated);

        assertEquals(2, sequential);

        assertEquals(6, values().length);
    }

    @Test
    void calculatesSequentialEmptyTransferDistances() {

        assertEquals(
                100.0,
                FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                        .estimatedEmptyTransferDistanceMeters(relationship)
        );

        assertEquals(
                300.0,
                SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY
                        .estimatedEmptyTransferDistanceMeters(relationship)
        );
    }

    @Test
    void consolidatedSequencesHaveNoInternalEmptyTransfer() {

        for (ShipmentGeographicSequence sequence : values()) {

            if (sequence.pattern() == Pattern.CONSOLIDATED) {

                assertEquals(
                        0.0,
                        sequence.estimatedEmptyTransferDistanceMeters(
                                relationship
                        )
                );
            }
        }
    }

    @Test
    void identifiesBackhaulWithoutEmptyTransfer() {

        ShipmentGeographicRelationship backhaul =
                new ShipmentGeographicRelationship(
                        200.0,
                        200.0,
                        200.0,
                        200.0,
                        0.0,
                        0.0
                );

        assertEquals(
                400.0,
                FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                        .estimatedDistanceMeters(backhaul)
        );

        assertEquals(
                0.0,
                FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY
                        .estimatedEmptyTransferDistanceMeters(backhaul)
        );
    }

    @Test
    void rejectsMissingGeographicRelationship() {

        for (ShipmentGeographicSequence sequence : values()) {

            assertThrows(
                    NullPointerException.class,
                    () -> sequence.estimatedDistanceMeters(null)
            );

            assertThrows(
                    NullPointerException.class,
                    () -> sequence.estimatedEmptyTransferDistanceMeters(null)
            );
        }
    }
}