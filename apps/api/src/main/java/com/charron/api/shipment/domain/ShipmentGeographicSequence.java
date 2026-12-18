package com.charron.api.shipment.domain;

import java.util.Objects;

public enum ShipmentGeographicSequence {

    FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY(
            Pattern.CONSOLIDATED
    ),

    FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY(
            Pattern.CONSOLIDATED
    ),

    SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY(
            Pattern.CONSOLIDATED
    ),

    SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY(
            Pattern.CONSOLIDATED
    ),

    FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY(
            Pattern.SEQUENTIAL
    ),

    SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY(
            Pattern.SEQUENTIAL
    );

    public enum Pattern {

        CONSOLIDATED,

        SEQUENTIAL
    }

    private final Pattern pattern;

    ShipmentGeographicSequence(Pattern pattern) {

        this.pattern = pattern;
    }

    public Pattern pattern() {

        return pattern;
    }

    public double estimatedDistanceMeters(
            ShipmentGeographicRelationship relationship
    ) {

        Objects.requireNonNull(
                relationship,
                "Geographic relationship is required"
        );

        double firstDistance =
                relationship.firstShipmentDistanceMeters();

        double secondDistance =
                relationship.secondShipmentDistanceMeters();

        double origins =
                relationship.originSeparationMeters();

        double destinations =
                relationship.destinationSeparationMeters();

        double firstOriginToSecondDestination =
                relationship.firstOriginToSecondDestinationMeters();

        double firstDestinationToSecondOrigin =
                relationship.firstDestinationToSecondOriginMeters();

        return switch (this) {

            case FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY ->
                    origins
                            + firstDestinationToSecondOrigin
                            + destinations;

            case FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY ->
                    origins
                            + secondDistance
                            + destinations;

            case SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY ->
                    origins
                            + firstDistance
                            + destinations;

            case SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY ->
                    origins
                            + firstOriginToSecondDestination
                            + destinations;

            case FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY ->
                    firstDistance
                            + firstDestinationToSecondOrigin
                            + secondDistance;

            case SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY ->
                    secondDistance
                            + firstOriginToSecondDestination
                            + firstDistance;
        };
    }

    public double estimatedEmptyTransferDistanceMeters(
            ShipmentGeographicRelationship relationship
    ) {

        Objects.requireNonNull(
                relationship,
                "Geographic relationship is required"
        );

        return switch (this) {

            case FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY ->
                    relationship.firstDestinationToSecondOriginMeters();

            case SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY ->
                    relationship.firstOriginToSecondDestinationMeters();

            default -> 0.0;
        };
    }
}