package com.charron.api.shipment.web;

import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;
import com.charron.api.shipment.domain.ShipmentGeographicOpportunity;
import com.charron.api.shipment.domain.ShipmentGeographicRelationship;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;
import com.charron.api.shipment.domain.ShipmentGeographicSequenceAssessment;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;

public record ShipmentGeographicDiscoveryResponse(

        ShipmentSnapshotResponse referenceShipment,

        GeographicCompatibilityPolicyResponse policy,

        Instant windowStart,

        Instant windowEnd,

        ShipmentGeographicSequence.Pattern pattern,

        int totalCandidates,

        StatusCounts statusCounts,

        int limit,

        int offset,

        List<CandidateResponse> candidates

) {

    public static final int DEFAULT_PAGE_SIZE = 25;

    public static final int MAX_PAGE_SIZE = 100;

    public static ShipmentGeographicDiscoveryResponse from(

            ShipmentGeographicDiscoveryResult result,

            ShipmentGeographicSequence.Pattern pattern,

            int limit,

            int offset

    ) {

        Objects.requireNonNull(
                result,
                "Geographic discovery result is required"
        );

        Objects.requireNonNull(
                pattern,
                "Transportation pattern is required"
        );

        validatePagination(limit, offset);

        List<ShipmentGeographicOpportunity> opportunities =
                ShipmentGeographicOpportunity.prioritize(
                        result,
                        pattern
                );

        List<CandidateResponse> candidates =
                opportunities.stream()
                        .skip(offset)
                        .limit(limit)
                        .map(CandidateResponse::from)
                        .toList();

        return new ShipmentGeographicDiscoveryResponse(

                ShipmentSnapshotResponse.from(
                        result.referenceShipment()
                ),

                GeographicCompatibilityPolicyResponse.from(
                        result.policySnapshot()
                ),

                result.windowStart(),

                result.windowEnd(),

                pattern,

                opportunities.size(),

                StatusCounts.from(opportunities),

                limit,

                offset,

                candidates
        );
    }

    public static void validatePagination(
            int limit,
            int offset
    ) {

        if (limit < 1 || limit > MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(
                    "Page size must be between 1 and "
                            + MAX_PAGE_SIZE
            );
        }

        if (offset < 0) {

            throw new IllegalArgumentException(
                    "Page offset cannot be negative"
            );
        }
    }

    // ========================================================
    // Complete population summary
    // ========================================================

    public record StatusCounts(

            long satisfiesPolicy,

            long violatesPolicy,

            long unevaluable,

            long unconfigured

    ) {

        public static StatusCounts from(
                List<ShipmentGeographicOpportunity> opportunities
        ) {

            long satisfies = 0L;
            long violates = 0L;
            long unevaluable = 0L;
            long unconfigured = 0L;

            for (ShipmentGeographicOpportunity opportunity :
                    opportunities) {

                switch (
                        opportunity.representativeEvaluation().status()
                ) {

                    case SATISFIES_POLICY -> satisfies++;

                    case VIOLATES_POLICY -> violates++;

                    case UNEVALUABLE -> unevaluable++;

                    case UNCONFIGURED -> unconfigured++;
                }
            }

            return new StatusCounts(
                    satisfies,
                    violates,
                    unevaluable,
                    unconfigured
            );
        }
    }

    // ========================================================
    // Shipment geographic snapshots
    // ========================================================

    public record ShipmentSnapshotResponse(

            UUID shipmentId,

            String reference,

            long demandRevision,

            EndpointResponse origin,

            EndpointResponse destination,

            Instant availableForPickupAt,

            Instant deliveryWindowStart,

            Instant deliveryWindowEnd

    ) {

        public static ShipmentSnapshotResponse from(
                PendingShipmentGeographicSnapshot snapshot
        ) {

            return new ShipmentSnapshotResponse(

                    snapshot.shipmentId(),

                    snapshot.reference(),

                    snapshot.demandRevision(),

                    EndpointResponse.from(
                            snapshot.origin()
                    ),

                    EndpointResponse.from(
                            snapshot.destination()
                    ),

                    snapshot.availableForPickupAt(),

                    snapshot.deliveryWindowStart(),

                    snapshot.deliveryWindowEnd()
            );
        }
    }

    public record EndpointResponse(

            UUID locationId,

            double latitude,

            double longitude,

            Instant locationUpdatedAt

    ) {

        public static EndpointResponse from(
                PendingShipmentGeographicSnapshot.Endpoint endpoint
        ) {

            return new EndpointResponse(

                    endpoint.locationId(),

                    endpoint.coordinates().latitude(),

                    endpoint.coordinates().longitude(),

                    endpoint.locationUpdatedAt()
            );
        }
    }

    // ========================================================
    // Candidate opportunities
    // ========================================================

    public record CandidateResponse(

            ShipmentSnapshotResponse shipment,

            RelationshipResponse relationship,

            ShipmentGeographicSequence representativeSequence,

            GeographicCompatibilityEvaluation.Status status,

            List<SequenceResponse> sequences

    ) {

        public static CandidateResponse from(
                ShipmentGeographicOpportunity opportunity
        ) {

            var candidate =
                    opportunity.candidateAssessment();

            var representative =
                    opportunity.representativeEvaluation();

            return new CandidateResponse(

                    ShipmentSnapshotResponse.from(
                            candidate.candidateShipment()
                    ),

                    RelationshipResponse.from(
                            candidate.relationship()
                    ),

                    representative.assessment().sequence(),

                    representative.status(),

                    candidate.sequenceEvaluations()
                            .stream()
                            .map(SequenceResponse::from)
                            .toList()
            );
        }
    }

    public record RelationshipResponse(

            double firstShipmentDistanceMeters,

            double secondShipmentDistanceMeters,

            double originSeparationMeters,

            double destinationSeparationMeters,

            double firstOriginToSecondDestinationMeters,

            double firstDestinationToSecondOriginMeters

    ) {

        public static RelationshipResponse from(
                ShipmentGeographicRelationship relationship
        ) {

            return new RelationshipResponse(

                    relationship.firstShipmentDistanceMeters(),

                    relationship.secondShipmentDistanceMeters(),

                    relationship.originSeparationMeters(),

                    relationship.destinationSeparationMeters(),

                    relationship.firstOriginToSecondDestinationMeters(),

                    relationship.firstDestinationToSecondOriginMeters()
            );
        }
    }

    // ========================================================
    // Transportation sequence evaluations
    // ========================================================

    public record SequenceResponse(

            ShipmentGeographicSequence sequence,

            ShipmentGeographicSequence.Pattern pattern,

            GeographicCompatibilityEvaluation.Status status,

            double estimatedIndependentDistanceMeters,

            double estimatedSequenceDistanceMeters,

            double estimatedEmptyTransferDistanceMeters,

            double estimatedDistanceReductionMeters,

            Double estimatedDistanceReductionFraction,

            List<CriterionResponse> criteria

    ) {

        public static SequenceResponse from(
                GeographicCompatibilityEvaluation evaluation
        ) {

            ShipmentGeographicSequenceAssessment assessment =
                    evaluation.assessment();

            return new SequenceResponse(

                    assessment.sequence(),

                    assessment.pattern(),

                    evaluation.status(),

                    assessment.estimatedIndependentDistanceMeters(),

                    assessment.estimatedSequenceDistanceMeters(),

                    assessment.estimatedEmptyTransferDistanceMeters(),

                    assessment.estimatedDistanceReductionMeters(),

                    nullable(
                            assessment.estimatedDistanceReductionFraction()
                    ),

                    evaluation.criterionResults()
                            .stream()
                            .map(CriterionResponse::from)
                            .toList()
            );
        }
    }

    public record CriterionResponse(

            GeographicCompatibilityEvaluation.Criterion criterion,

            GeographicCompatibilityEvaluation.CriterionStatus status,

            Double configuredValue,

            Double actualValue

    ) {

        public static CriterionResponse from(
                GeographicCompatibilityEvaluation.CriterionResult result
        ) {

            return new CriterionResponse(

                    result.criterion(),

                    result.status(),

                    nullable(result.configuredValue()),

                    nullable(result.actualValue())
            );
        }
    }

    private static Double nullable(OptionalDouble value) {

        return value.isPresent()
                ? value.getAsDouble()
                : null;
    }
}