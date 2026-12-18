package com.charron.api.shipment.domain;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.GeographicDistance;

public record ShipmentGeographicRelationship(

        double firstShipmentDistanceMeters,

        double secondShipmentDistanceMeters,

        double originSeparationMeters,

        double destinationSeparationMeters,

        double firstOriginToSecondDestinationMeters,

        double firstDestinationToSecondOriginMeters

) {

    public ShipmentGeographicRelationship {

        validateDistance(
                firstShipmentDistanceMeters,
                "First shipment distance"
        );

        validateDistance(
                secondShipmentDistanceMeters,
                "Second shipment distance"
        );

        validateDistance(
                originSeparationMeters,
                "Origin separation"
        );

        validateDistance(
                destinationSeparationMeters,
                "Destination separation"
        );

        validateDistance(
                firstOriginToSecondDestinationMeters,
                "First origin to second destination distance"
        );

        validateDistance(
                firstDestinationToSecondOriginMeters,
                "First destination to second origin distance"
        );
    }

    public static ShipmentGeographicRelationship between(
            GeographicCoordinates firstOrigin,
            GeographicCoordinates firstDestination,
            GeographicCoordinates secondOrigin,
            GeographicCoordinates secondDestination
    ) {

        return new ShipmentGeographicRelationship(

                GeographicDistance.betweenMeters(
                        firstOrigin,
                        firstDestination
                ),

                GeographicDistance.betweenMeters(
                        secondOrigin,
                        secondDestination
                ),

                GeographicDistance.betweenMeters(
                        firstOrigin,
                        secondOrigin
                ),

                GeographicDistance.betweenMeters(
                        firstDestination,
                        secondDestination
                ),

                GeographicDistance.betweenMeters(
                        firstOrigin,
                        secondDestination
                ),

                GeographicDistance.betweenMeters(
                        firstDestination,
                        secondOrigin
                )
        );
    }

    private static void validateDistance(
            double distance,
            String field
    ) {

        if (!Double.isFinite(distance) || distance < 0.0) {

            throw new IllegalArgumentException(
                    field + " must be finite and non-negative"
            );
        }
    }
}