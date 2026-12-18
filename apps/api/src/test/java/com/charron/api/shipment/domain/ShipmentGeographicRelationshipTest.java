package com.charron.api.shipment.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentGeographicRelationshipTest {

    private static final double DEGREE_METERS = 111_195.0;

    private static final double TOLERANCE_METERS = 1.0;

    @Test
    void calculatesAllSixDistances() {

        ShipmentGeographicRelationship relationship =
                ShipmentGeographicRelationship.between(
                        coordinates(0.0),
                        coordinates(2.0),
                        coordinates(1.0),
                        coordinates(3.0)
                );

        assertDistance(
                2.0,
                relationship.firstShipmentDistanceMeters()
        );

        assertDistance(
                2.0,
                relationship.secondShipmentDistanceMeters()
        );

        assertDistance(
                1.0,
                relationship.originSeparationMeters()
        );

        assertDistance(
                1.0,
                relationship.destinationSeparationMeters()
        );

        assertDistance(
                3.0,
                relationship.firstOriginToSecondDestinationMeters()
        );

        assertDistance(
                1.0,
                relationship.firstDestinationToSecondOriginMeters()
        );
    }

    @Test
    void identifiesSharedOriginAndDestinationCoordinates() {

        ShipmentGeographicRelationship relationship =
                ShipmentGeographicRelationship.between(
                        coordinates(0.0),
                        coordinates(2.0),
                        coordinates(0.0),
                        coordinates(2.0)
                );

        assertDistance(
                0.0,
                relationship.originSeparationMeters()
        );

        assertDistance(
                0.0,
                relationship.destinationSeparationMeters()
        );

        assertDistance(
                2.0,
                relationship.firstShipmentDistanceMeters()
        );

        assertDistance(
                2.0,
                relationship.secondShipmentDistanceMeters()
        );
    }

    @Test
    void identifiesSequentialTransportationEndpoints() {

        ShipmentGeographicRelationship relationship =
                ShipmentGeographicRelationship.between(
                        coordinates(0.0),
                        coordinates(1.0),
                        coordinates(1.0),
                        coordinates(2.0)
                );

        assertDistance(
                0.0,
                relationship.firstDestinationToSecondOriginMeters()
        );

        assertDistance(
                2.0,
                relationship.firstOriginToSecondDestinationMeters()
        );
    }

    @Test
    void identifiesBackhaulEndpoints() {

        ShipmentGeographicRelationship relationship =
                ShipmentGeographicRelationship.between(
                        coordinates(0.0),
                        coordinates(2.0),
                        coordinates(2.0),
                        coordinates(0.0)
                );

        assertDistance(
                0.0,
                relationship.firstDestinationToSecondOriginMeters()
        );

        assertDistance(
                0.0,
                relationship.firstOriginToSecondDestinationMeters()
        );

        assertDistance(
                2.0,
                relationship.originSeparationMeters()
        );

        assertDistance(
                2.0,
                relationship.destinationSeparationMeters()
        );
    }

    @Test
    void reversingShipmentOrderPreservesGeographicRelationships() {

        ShipmentGeographicRelationship forward =
                ShipmentGeographicRelationship.between(
                        coordinates(0.0),
                        coordinates(2.0),
                        coordinates(1.0),
                        coordinates(4.0)
                );

        ShipmentGeographicRelationship reversed =
                ShipmentGeographicRelationship.between(
                        coordinates(1.0),
                        coordinates(4.0),
                        coordinates(0.0),
                        coordinates(2.0)
                );

        assertEquals(
                forward.firstShipmentDistanceMeters(),
                reversed.secondShipmentDistanceMeters(),
                TOLERANCE_METERS
        );

        assertEquals(
                forward.originSeparationMeters(),
                reversed.originSeparationMeters(),
                TOLERANCE_METERS
        );

        assertEquals(
                forward.destinationSeparationMeters(),
                reversed.destinationSeparationMeters(),
                TOLERANCE_METERS
        );

        assertEquals(
                forward.firstOriginToSecondDestinationMeters(),
                reversed.firstDestinationToSecondOriginMeters(),
                TOLERANCE_METERS
        );
    }

    @Test
    void rejectsNegativeDistances() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ShipmentGeographicRelationship(
                        -1.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0
                )
        );
    }

    @Test
    void rejectsNonFiniteDistances() {

        for (double invalid : new double[]{
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY
        }) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new ShipmentGeographicRelationship(
                            0.0,
                            0.0,
                            invalid,
                            0.0,
                            0.0,
                            0.0
                    )
            );
        }
    }

    private static GeographicCoordinates coordinates(
            double longitude
    ) {

        return new GeographicCoordinates(
                0.0,
                longitude
        );
    }

    private static void assertDistance(
            double degrees,
            double actualMeters
    ) {

        assertEquals(
                degrees * DEGREE_METERS,
                actualMeters,
                TOLERANCE_METERS
        );
    }
}