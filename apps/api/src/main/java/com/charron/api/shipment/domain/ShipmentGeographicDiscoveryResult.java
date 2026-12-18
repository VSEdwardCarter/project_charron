package com.charron.api.shipment.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record ShipmentGeographicDiscoveryResult(

        PendingShipmentGeographicSnapshot referenceShipment,

        GeographicCompatibilityPolicySnapshot policySnapshot,

        Instant windowStart,

        Instant windowEnd,

        List<ShipmentGeographicCandidateAssessment> candidates

) {

    public ShipmentGeographicDiscoveryResult {

        Objects.requireNonNull(
                referenceShipment,
                "Reference shipment is required"
        );

        Objects.requireNonNull(
                policySnapshot,
                "Geographic compatibility policy snapshot is required"
        );

        Objects.requireNonNull(
                windowStart,
                "Discovery window start is required"
        );

        Objects.requireNonNull(
                windowEnd,
                "Discovery window end is required"
        );

        if (!windowStart.isBefore(windowEnd)) {

            throw new IllegalArgumentException(
                    "Discovery window start must precede window end"
            );
        }

        candidates = List.copyOf(
                Objects.requireNonNull(
                        candidates,
                        "Candidate assessments are required"
                )
        );

        for (ShipmentGeographicCandidateAssessment candidate :
                candidates) {

            if (!referenceShipment.equals(
                    candidate.referenceShipment()
            )) {

                throw new IllegalArgumentException(
                        "Candidate reference shipment does not match "
                                + "the discovery reference shipment"
                );
            }

            if (!policySnapshot.equals(
                    candidate.policySnapshot()
            )) {

                throw new IllegalArgumentException(
                        "Candidate policy snapshot does not match "
                                + "the discovery policy snapshot"
                );
            }
        }
    }

    public int candidateCount() {

        return candidates.size();
    }

    public long policySatisfyingCandidateCount() {

        return candidates.stream()
                .filter(
                        ShipmentGeographicCandidateAssessment
                                ::hasSequenceSatisfyingPolicy
                )
                .count();
    }
}