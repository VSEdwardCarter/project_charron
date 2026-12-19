package com.charron.api.shipment.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.OptionalDouble;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentGeographicCandidateAssessmentTest {

    private final UUID organizationId = UUID.randomUUID();

    private static final Instant LOCATION_UPDATED_AT =
            Instant.parse("2027-01-01T08:00:00Z");

    private static final Instant PICKUP =
            Instant.parse("2027-01-05T08:00:00Z");

    private static final Instant DELIVERY_START =
            Instant.parse("2027-01-05T09:00:00Z");

    private static final Instant DELIVERY_END =
            Instant.parse("2027-01-05T17:00:00Z");

    @Test
    void evaluatesAllSixTransportationSequences() {

        PendingShipmentGeographicSnapshot reference =
                shipment(organizationId, 3L, 0.0, 2.0);

        PendingShipmentGeographicSnapshot candidate =
                shipment(organizationId, 5L, 1.0, 3.0);

        ShipmentGeographicCandidateAssessment assessment =
                new ShipmentGeographicCandidateAssessment(
                        reference,
                        candidate,
                        configuredPolicy(organizationId)
                );

        assertEquals(
                6,
                assessment.sequenceEvaluations().size()
        );

        assertEquals(
                6L,
                assessment.sequenceEvaluations().stream()
                        .map(evaluation ->
                                evaluation.assessment().sequence()
                        )
                        .distinct()
                        .count()
        );

        assertTrue(
                assessment.hasSequenceSatisfyingPolicy()
        );
    }

    @Test
    void preservesInputSnapshotsAndPolicyRevision() {

        PendingShipmentGeographicSnapshot reference =
                shipment(organizationId, 3L, 0.0, 2.0);

        PendingShipmentGeographicSnapshot candidate =
                shipment(organizationId, 5L, 1.0, 3.0);

        GeographicCompatibilityPolicySnapshot policy =
                configuredPolicy(organizationId);

        ShipmentGeographicCandidateAssessment assessment =
                new ShipmentGeographicCandidateAssessment(
                        reference,
                        candidate,
                        policy
                );

        assertEquals(
                reference,
                assessment.referenceShipment()
        );

        assertEquals(
                candidate,
                assessment.candidateShipment()
        );

        assertEquals(
                3L,
                assessment.referenceShipment().demandRevision()
        );

        assertEquals(
                5L,
                assessment.candidateShipment().demandRevision()
        );

        assertEquals(
                2L,
                assessment.policySnapshot().policyRevision()
        );

        assertEquals(
                LOCATION_UPDATED_AT,
                assessment.referenceShipment()
                        .origin()
                        .locationUpdatedAt()
        );
    }

    @Test
    void reusesGeographicRelationshipAcrossAllSequences() {

        ShipmentGeographicCandidateAssessment assessment =
                new ShipmentGeographicCandidateAssessment(
                        shipment(organizationId, 1L, 0.0, 2.0),
                        shipment(organizationId, 1L, 1.0, 3.0),
                        configuredPolicy(organizationId)
                );

        for (GeographicCompatibilityEvaluation evaluation :
                assessment.sequenceEvaluations()) {

            assertSame(
                    assessment.relationship(),
                    evaluation.assessment().relationship()
            );
        }
    }

    @Test
    void unconfiguredOrganizationPolicyUsesSystemDefaults() {

        ShipmentGeographicCandidateAssessment assessment =
                new ShipmentGeographicCandidateAssessment(
                        shipment(organizationId, 0L, 0.0, 2.0),
                        shipment(organizationId, 0L, 1.0, 3.0),
                        GeographicCompatibilityPolicySnapshot
                                .unconfigured(organizationId)
                );

        assertTrue(
                assessment.hasSequenceSatisfyingPolicy()
        );

        assertFalse(
                assessment.policySnapshot()
                        .policy()
                        .hasConfiguredCriteria()
        );

        assertEquals(
                GeographicCompatibilityPolicySnapshot
                        .ResolutionLevel.SYSTEM_DEFAULT,
                assessment.policySnapshot().resolutionLevel()
        );

        assertEquals(
                SystemGeographicCompatibilityDefaults.BASIS_REFERENCE,
                assessment.policySnapshot().basisReference()
        );

        assertEquals(
                6,
                assessment.sequenceEvaluations().size()
        );

        for (var evaluation : assessment.sequenceEvaluations()) {

            var expected = new GeographicCompatibilityEvaluation(
                    SystemGeographicCompatibilityDefaults
                            .policy(organizationId),
                    evaluation.assessment()
            );

            assertEquals(
                    expected.status(),
                    evaluation.status()
            );

            assertEquals(
                    expected.criterionResults(),
                    evaluation.criterionResults()
            );
        }

        assertTrue(
                assessment.sequenceEvaluations()
                        .stream()
                        .anyMatch(evaluation ->
                                evaluation.status()
                                        == GeographicCompatibilityEvaluation
                                        .Status.VIOLATES_POLICY
                        )
        );
    }

    @Test
    void rejectsCrossOrganizationShipmentAssessment() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ShipmentGeographicCandidateAssessment(
                        shipment(organizationId, 0L, 0.0, 2.0),
                        shipment(UUID.randomUUID(), 0L, 1.0, 3.0),
                        configuredPolicy(organizationId)
                )
        );
    }

    @Test
    void rejectsPolicyFromAnotherOrganization() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ShipmentGeographicCandidateAssessment(
                        shipment(organizationId, 0L, 0.0, 2.0),
                        shipment(organizationId, 0L, 1.0, 3.0),
                        configuredPolicy(UUID.randomUUID())
                )
        );
    }

    @Test
    void rejectsAssessmentOfShipmentAgainstItself() {

        PendingShipmentGeographicSnapshot shipment =
                shipment(organizationId, 0L, 0.0, 2.0);

        assertThrows(
                IllegalArgumentException.class,
                () -> new ShipmentGeographicCandidateAssessment(
                        shipment,
                        shipment,
                        configuredPolicy(organizationId)
                )
        );
    }

    @Test
    void sequenceEvaluationCollectionIsImmutable() {

        ShipmentGeographicCandidateAssessment assessment =
                new ShipmentGeographicCandidateAssessment(
                        shipment(organizationId, 0L, 0.0, 2.0),
                        shipment(organizationId, 0L, 1.0, 3.0),
                        configuredPolicy(organizationId)
                );

        assertThrows(
                UnsupportedOperationException.class,
                () -> assessment.sequenceEvaluations().clear()
        );
    }

    private PendingShipmentGeographicSnapshot shipment(

            UUID organization,

            long demandRevision,

            double originLongitude,

            double destinationLongitude

    ) {

        UUID shipmentId = UUID.randomUUID();

        return new PendingShipmentGeographicSnapshot(

                organization,

                shipmentId,

                "SHIP-" + shipmentId,

                demandRevision,

                endpoint(originLongitude),

                endpoint(destinationLongitude),

                PICKUP,

                DELIVERY_START,

                DELIVERY_END
        );
    }

    private PendingShipmentGeographicSnapshot.Endpoint endpoint(
            double longitude
    ) {

        return new PendingShipmentGeographicSnapshot.Endpoint(
                UUID.randomUUID(),
                new GeographicCoordinates(0.0, longitude),
                LOCATION_UPDATED_AT
        );
    }

    private GeographicCompatibilityPolicySnapshot configuredPolicy(
            UUID organization
    ) {

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(

                        organization,

                        OptionalDouble.of(0.0),

                        OptionalDouble.empty(),

                        OptionalDouble.empty(),

                        OptionalDouble.empty()
                );

        return new GeographicCompatibilityPolicySnapshot(
                policy,
                2L
        );
    }
}