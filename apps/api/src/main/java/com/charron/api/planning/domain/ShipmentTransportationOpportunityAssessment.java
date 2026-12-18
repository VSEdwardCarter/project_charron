package com.charron.api.planning.domain;

import com.charron.api.handling.domain.HandlingDurationProfile;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action;

import com.charron.api.planning.domain
        .ShipmentSequenceTransferResolver.TransferKey;

import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.ShipmentGeographicCandidateAssessment;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import com.charron.api.travel.domain.GeographicTravelTimeRangeModel;
import com.charron.api.travel.domain.TravelDurationRangeEstimate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class ShipmentTransportationOpportunityAssessment {

    public record SequenceInputs(

            Instant initialArrivalAt,

            ShipmentSequenceHandlingResolver.Assumptions
            handlingAssumptions,

            Map<Action, HandlingDurationProfile>
            fallbackHandlingProfiles,

            Map<TransferKey, List<TravelDurationRangeEstimate>>
            availableTransferEstimates

    ) {

        public SequenceInputs {

            Objects.requireNonNull(initialArrivalAt);
            Objects.requireNonNull(handlingAssumptions);

            fallbackHandlingProfiles = Map.copyOf(
                    Objects.requireNonNull(
                            fallbackHandlingProfiles
                    )
            );

            Objects.requireNonNull(
                    availableTransferEstimates
            );

            Map<TransferKey, List<TravelDurationRangeEstimate>>
                    estimates = new HashMap<>();

            availableTransferEstimates.forEach(

                    (key, values) -> estimates.put(

                            Objects.requireNonNull(key),

                            List.copyOf(values)
                    )
            );

            availableTransferEstimates =
                    Map.copyOf(estimates);
        }
    }

    public record SequenceAssessment(

            GeographicCompatibilityEvaluation
            geographicEvaluation,

            ShipmentSequenceOperationalContext
            operationalContext,

            SequenceInputs inputs,

            ShipmentSequenceTemporalPlanner.Assessment
            planningAssessment

    ) {

        public SequenceAssessment {

            Objects.requireNonNull(geographicEvaluation);
            Objects.requireNonNull(operationalContext);
            Objects.requireNonNull(inputs);
            Objects.requireNonNull(planningAssessment);

            if (geographicEvaluation.assessment().sequence()
                    != operationalContext.sequence()
                    .geographicSequence()) {

                throw new IllegalArgumentException(
                        "Geographic and operational sequences "
                                + "must match"
                );
            }

            if (!operationalContext.sequence().equals(
                    planningAssessment.sequence()
            )) {

                throw new IllegalArgumentException(
                        "Operational and temporal sequences "
                                + "must match"
                );
            }
        }

        public ShipmentGeographicSequence sequence() {

            return operationalContext.sequence()
                    .geographicSequence();
        }

        public GeographicCompatibilityEvaluation.Status
        geographicStatus() {

            return geographicEvaluation.status();
        }

        public TemporalPlanningRangeAssessment
        temporalAssessment() {

            return planningAssessment.temporalAssessment();
        }

        public TemporalPlanningRangeAssessment.Status
        temporalStatus() {

            return temporalAssessment().status();
        }
    }

    private final ShipmentGeographicCandidateAssessment
            geographicCandidate;

    private final List<SequenceAssessment>
            sequenceAssessments;

    private ShipmentTransportationOpportunityAssessment(

            ShipmentGeographicCandidateAssessment
                    geographicCandidate,

            List<SequenceAssessment> sequenceAssessments

    ) {

        this.geographicCandidate = geographicCandidate;

        this.sequenceAssessments =
                List.copyOf(sequenceAssessments);
    }

    // ========================================================
    // Combined opportunity assessment
    // ========================================================

    public static ShipmentTransportationOpportunityAssessment
    evaluate(

            ShipmentGeographicCandidateAssessment
                    geographicCandidate,

            HandlingDurationProfile organizationProfile,

            Map<UUID, HandlingDurationProfile>
                    locationProfiles,

            Optional<GeographicTravelTimeRangeModel>
                    geographicTravelModel,

            Map<ShipmentGeographicSequence, SequenceInputs>
                    sequenceInputs

    ) {

        Objects.requireNonNull(geographicCandidate);
        Objects.requireNonNull(organizationProfile);
        Objects.requireNonNull(geographicTravelModel);

        var locations = Map.copyOf(
                Objects.requireNonNull(locationProfiles)
        );

        var inputs = Map.copyOf(
                Objects.requireNonNull(sequenceInputs)
        );

        if (!inputs.keySet().equals(

                EnumSet.allOf(
                        ShipmentGeographicSequence.class
                )

        )) {

            throw new IllegalArgumentException(
                    "Planning inputs are required "
                            + "for every transportation sequence"
            );
        }

        List<SequenceAssessment> assessments =
                new ArrayList<>();

        for (var geographicEvaluation :
                geographicCandidate.sequenceEvaluations()) {

            var geographicSequence =
                    geographicEvaluation.assessment()
                            .sequence();

            var sequence = new ShipmentPlanningSequence(

                    geographicCandidate.referenceShipment(),

                    geographicCandidate.candidateShipment(),

                    geographicSequence
            );

            var scenario =
                    inputs.get(geographicSequence);

            var operationalContext =
                    ShipmentSequenceOperationalContext.derive(
                            sequence
                    );

            var handling =
                    ShipmentSequenceHandlingResolver.resolve(

                            operationalContext,

                            organizationProfile,

                            locations,

                            scenario.fallbackHandlingProfiles(),

                            scenario.handlingAssumptions()
                    );

            var transfers =
                    ShipmentSequenceTransferResolver.resolve(

                            operationalContext,

                            scenario.availableTransferEstimates(),

                            geographicTravelModel
                    );

            var temporal =
                    ShipmentSequenceTemporalPlanner.evaluate(

                            sequence,

                            scenario.initialArrivalAt(),

                            handling,

                            transfers
                    );

            assessments.add(

                    new SequenceAssessment(

                            geographicEvaluation,

                            operationalContext,

                            scenario,

                            temporal
                    )
            );
        }

        return new ShipmentTransportationOpportunityAssessment(

                geographicCandidate,

                assessments
        );
    }

    // ========================================================
    // Assessment results
    // ========================================================

    public ShipmentGeographicCandidateAssessment
    geographicCandidate() {

        return geographicCandidate;
    }

    public List<SequenceAssessment> sequenceAssessments() {

        return sequenceAssessments;
    }

    public SequenceAssessment assessmentFor(
            ShipmentGeographicSequence sequence
    ) {

        Objects.requireNonNull(sequence);

        return sequenceAssessments.stream()

                .filter(assessment ->
                        assessment.sequence() == sequence
                )

                .findFirst()

                .orElseThrow(
                        () -> new IllegalArgumentException(
                                "Transportation sequence "
                                        + "was not assessed"
                        )
                );
    }
}