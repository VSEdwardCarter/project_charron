package com.charron.api.shipment.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

public record ShipmentGeographicSequenceAssessment(

        ShipmentGeographicSequence sequence,

        ShipmentGeographicRelationship relationship

) {

    public ShipmentGeographicSequenceAssessment {

        Objects.requireNonNull(
                sequence,
                "Geographic sequence is required"
        );

        Objects.requireNonNull(
                relationship,
                "Geographic relationship is required"
        );
    }

    public static List<ShipmentGeographicSequenceAssessment> assessAll(
            ShipmentGeographicRelationship relationship
    ) {

        Objects.requireNonNull(
                relationship,
                "Geographic relationship is required"
        );

        return Arrays.stream(
                        ShipmentGeographicSequence.values()
                )
                .map(sequence ->
                        new ShipmentGeographicSequenceAssessment(
                                sequence,
                                relationship
                        )
                )
                .toList();
    }

    public ShipmentGeographicSequence.Pattern pattern() {

        return sequence.pattern();
    }

    public double estimatedIndependentDistanceMeters() {

        return relationship.firstShipmentDistanceMeters()
                + relationship.secondShipmentDistanceMeters();
    }

    public double estimatedSequenceDistanceMeters() {

        return sequence.estimatedDistanceMeters(
                relationship
        );
    }

    public double estimatedEmptyTransferDistanceMeters() {

        return sequence.estimatedEmptyTransferDistanceMeters(
                relationship
        );
    }

    public double estimatedDistanceReductionMeters() {

        return estimatedIndependentDistanceMeters()
                - estimatedSequenceDistanceMeters();
    }

    public OptionalDouble estimatedDistanceReductionFraction() {

        double independentDistance =
                estimatedIndependentDistanceMeters();

        if (independentDistance == 0.0) {

            return OptionalDouble.empty();
        }

        return OptionalDouble.of(
                estimatedDistanceReductionMeters()
                        / independentDistance
        );
    }
}