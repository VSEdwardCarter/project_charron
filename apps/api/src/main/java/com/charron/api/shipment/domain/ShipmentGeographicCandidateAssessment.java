package com.charron.api.shipment.domain;

import java.util.List;
import java.util.Objects;

public final class ShipmentGeographicCandidateAssessment {

    private final PendingShipmentGeographicSnapshot referenceShipment;

    private final PendingShipmentGeographicSnapshot candidateShipment;

    private final GeographicCompatibilityPolicySnapshot policySnapshot;

    private final ShipmentGeographicRelationship relationship;

    private final List<GeographicCompatibilityEvaluation>
            sequenceEvaluations;

    public ShipmentGeographicCandidateAssessment(

            PendingShipmentGeographicSnapshot referenceShipment,

            PendingShipmentGeographicSnapshot candidateShipment,

            GeographicCompatibilityPolicySnapshot policySnapshot

    ) {

        this.referenceShipment = Objects.requireNonNull(
                referenceShipment,
                "Reference shipment is required"
        );

        this.candidateShipment = Objects.requireNonNull(
                candidateShipment,
                "Candidate shipment is required"
        );

        this.policySnapshot = Objects.requireNonNull(
                policySnapshot,
                "Geographic compatibility policy snapshot is required"
        );

        validateOrganizationalOwnership();

        if (referenceShipment.shipmentId().equals(
                candidateShipment.shipmentId()
        )) {

            throw new IllegalArgumentException(
                    "A shipment cannot be assessed against itself"
            );
        }

        this.relationship =
                ShipmentGeographicRelationship.between(

                        referenceShipment.origin().coordinates(),

                        referenceShipment.destination().coordinates(),

                        candidateShipment.origin().coordinates(),

                        candidateShipment.destination().coordinates()
                );

        GeographicCompatibilityPolicy effectivePolicy =
                policySnapshot.effectivePolicy();

        this.sequenceEvaluations =
                ShipmentGeographicSequenceAssessment
                        .assessAll(relationship)
                        .stream()
                        .map(assessment ->
                                new GeographicCompatibilityEvaluation(
                                        effectivePolicy,
                                        assessment
                                )
                        )
                        .toList();
    }

    public PendingShipmentGeographicSnapshot referenceShipment() {

        return referenceShipment;
    }

    public PendingShipmentGeographicSnapshot candidateShipment() {

        return candidateShipment;
    }

    public GeographicCompatibilityPolicySnapshot policySnapshot() {

        return policySnapshot;
    }

    public ShipmentGeographicRelationship relationship() {

        return relationship;
    }

    public List<GeographicCompatibilityEvaluation> sequenceEvaluations() {

        return sequenceEvaluations;
    }

    public boolean hasSequenceSatisfyingPolicy() {

        return sequenceEvaluations.stream()
                .anyMatch(evaluation ->
                        evaluation.status()
                                == GeographicCompatibilityEvaluation
                                .Status.SATISFIES_POLICY
                );
    }

    private void validateOrganizationalOwnership() {

        if (!referenceShipment.organizationId().equals(
                candidateShipment.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Shipments must belong to the same organization"
            );
        }

        if (!referenceShipment.organizationId().equals(
                policySnapshot.policy().organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Geographic compatibility policy must belong "
                            + "to the shipment organization"
            );
        }
    }
}