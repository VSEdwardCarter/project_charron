package com.charron.api.shipment.domain;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public record ShipmentGeographicOpportunity(

        ShipmentGeographicCandidateAssessment candidateAssessment,

        GeographicCompatibilityEvaluation representativeEvaluation

) {

    public ShipmentGeographicOpportunity {

        Objects.requireNonNull(
                candidateAssessment,
                "Candidate assessment is required"
        );

        Objects.requireNonNull(
                representativeEvaluation,
                "Representative evaluation is required"
        );

        if (!candidateAssessment.sequenceEvaluations()
                .contains(representativeEvaluation)) {

            throw new IllegalArgumentException(
                    "Representative evaluation must belong "
                            + "to the candidate assessment"
            );
        }
    }

    public ShipmentGeographicSequence.Pattern pattern() {

        return representativeEvaluation
                .assessment()
                .pattern();
    }

    public static List<ShipmentGeographicOpportunity> prioritize(

            ShipmentGeographicDiscoveryResult discoveryResult,

            ShipmentGeographicSequence.Pattern pattern

    ) {

        Objects.requireNonNull(
                discoveryResult,
                "Geographic discovery result is required"
        );

        Objects.requireNonNull(
                pattern,
                "Transportation pattern is required"
        );

        Comparator<GeographicCompatibilityEvaluation> comparator =
                evaluationComparator(pattern);

        return discoveryResult.candidates()
                .stream()
                .map(candidate ->
                        new ShipmentGeographicOpportunity(

                                candidate,

                                candidate.sequenceEvaluations()
                                        .stream()
                                        .filter(evaluation ->
                                                evaluation.assessment()
                                                        .pattern() == pattern
                                        )
                                        .min(comparator)
                                        .orElseThrow(() ->
                                                new IllegalStateException(
                                                        "Candidate is missing "
                                                                + "transportation sequences"
                                                )
                                        )
                        )
                )
                .sorted(

                        Comparator.comparing(
                                        ShipmentGeographicOpportunity
                                                ::representativeEvaluation,
                                        comparator
                                )

                                .thenComparing(opportunity ->
                                        opportunity.candidateAssessment()
                                                .candidateShipment()
                                                .reference()
                                )

                                .thenComparing(opportunity ->
                                        opportunity.candidateAssessment()
                                                .candidateShipment()
                                                .shipmentId()
                                )
                )
                .toList();
    }

    private static Comparator<GeographicCompatibilityEvaluation>
    evaluationComparator(
            ShipmentGeographicSequence.Pattern pattern
    ) {

        Comparator<GeographicCompatibilityEvaluation> statusComparator =
                Comparator.comparingInt(
                        evaluation ->
                                statusPriority(evaluation.status())
                );

        Comparator<GeographicCompatibilityEvaluation> distanceComparator =
                switch (pattern) {

                    case CONSOLIDATED ->
                            Comparator.comparingDouble(
                                    (GeographicCompatibilityEvaluation evaluation) ->
                                            evaluation.assessment()
                                                    .estimatedDistanceReductionMeters()
                            ).reversed();

                    case SEQUENTIAL ->
                            Comparator.comparingDouble(
                                    evaluation ->
                                            evaluation.assessment()
                                                    .estimatedEmptyTransferDistanceMeters()
                            );
                };

        return statusComparator

                .thenComparing(distanceComparator)

                .thenComparing(
                        evaluation ->
                                evaluation.assessment().sequence()
                );
    }

    private static int statusPriority(
            GeographicCompatibilityEvaluation.Status status
    ) {

        return switch (status) {

            case SATISFIES_POLICY -> 0;

            case UNEVALUABLE, UNCONFIGURED -> 1;

            case VIOLATES_POLICY -> 2;
        };
    }
}