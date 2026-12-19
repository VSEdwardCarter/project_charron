package com.charron.api.shipment.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.OptionalDouble;
import java.util.UUID;

import static com.charron.api.shipment.domain.ShipmentGeographicSequence.Pattern.*;
import static org.junit.jupiter.api.Assertions.*;

class ShipmentGeographicOpportunityTest {

    private static final Instant WINDOW_START =
            Instant.parse("2027-01-05T08:00:00Z");

    private static final Instant WINDOW_END =
            Instant.parse("2027-01-05T17:00:00Z");

    private static final Instant LOCATION_UPDATED_AT =
            Instant.parse("2027-01-01T08:00:00Z");

    private final UUID organizationId = UUID.randomUUID();

    private final PendingShipmentGeographicSnapshot reference =
            shipment("REFERENCE", 0.0, 2.0);

    private final GeographicCompatibilityPolicySnapshot policy =
            new GeographicCompatibilityPolicySnapshot(

                    new GeographicCompatibilityPolicy(

                            organizationId,

                            OptionalDouble.of(0.0),

                            OptionalDouble.empty(),

                            OptionalDouble.of(1.0),

                            OptionalDouble.of(0.0)
                    ),

                    1L
            );

    @Test
    void prioritizesConsolidationDistanceReduction() {

        PendingShipmentGeographicSnapshot overlapping =
                shipment("OVERLAPPING", 1.0, 3.0);

        PendingShipmentGeographicSnapshot identicalCorridor =
                shipment("IDENTICAL", 0.0, 2.0);

        PendingShipmentGeographicSnapshot separated =
                shipment("SEPARATED", 5.0, 7.0);

        List<ShipmentGeographicOpportunity> opportunities =
                ShipmentGeographicOpportunity.prioritize(

                        discovery(
                                overlapping,
                                separated,
                                identicalCorridor
                        ),

                        CONSOLIDATED
                );

        assertEquals(
                List.of(
                        "IDENTICAL",
                        "OVERLAPPING",
                        "SEPARATED"
                ),

                references(opportunities)
        );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.SATISFIES_POLICY,
                opportunities.getFirst()
                        .representativeEvaluation()
                        .status()
        );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.VIOLATES_POLICY,
                opportunities.getLast()
                        .representativeEvaluation()
                        .status()
        );
    }

    @Test
    void prioritizesSequentialEmptyTransferDistance() {

        PendingShipmentGeographicSnapshot continuous =
                shipment("CONTINUOUS", 2.0, 3.0);

        PendingShipmentGeographicSnapshot nearby =
                shipment("NEARBY", 3.0, 4.0);

        PendingShipmentGeographicSnapshot distant =
                shipment("DISTANT", 5.0, 6.0);

        List<ShipmentGeographicOpportunity> opportunities =
                ShipmentGeographicOpportunity.prioritize(

                        discovery(
                                distant,
                                nearby,
                                continuous
                        ),

                        SEQUENTIAL
                );

        assertEquals(
                List.of(
                        "CONTINUOUS",
                        "NEARBY",
                        "DISTANT"
                ),

                references(opportunities)
        );

        assertEquals(
                0.0,
                opportunities.getFirst()
                        .representativeEvaluation()
                        .assessment()
                        .estimatedEmptyTransferDistanceMeters()
        );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.SATISFIES_POLICY,
                opportunities.getFirst()
                        .representativeEvaluation()
                        .status()
        );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.VIOLATES_POLICY,
                opportunities.getLast()
                        .representativeEvaluation()
                        .status()
        );
    }

    @Test
    void retainsEveryCandidateInBothOpportunityCategories() {

        ShipmentGeographicDiscoveryResult result =
                discovery(
                        shipment("FIRST", 1.0, 3.0),
                        shipment("SECOND", 5.0, 7.0)
                );

        for (ShipmentGeographicSequence.Pattern pattern :
                ShipmentGeographicSequence.Pattern.values()) {

            List<ShipmentGeographicOpportunity> opportunities =
                    ShipmentGeographicOpportunity.prioritize(
                            result,
                            pattern
                    );

            assertEquals(
                    result.candidateCount(),
                    opportunities.size()
            );

            for (ShipmentGeographicOpportunity opportunity :
                    opportunities) {

                assertEquals(
                        pattern,
                        opportunity.pattern()
                );

                assertEquals(
                        6,
                        opportunity.candidateAssessment()
                                .sequenceEvaluations()
                                .size()
                );
            }
        }
    }

    @Test
    void prioritizesCandidatesUsingInheritedSystemPolicy() {

        GeographicCompatibilityPolicySnapshot unconfigured =
                GeographicCompatibilityPolicySnapshot
                        .unconfigured(organizationId);

        ShipmentGeographicCandidateAssessment candidate =
                new ShipmentGeographicCandidateAssessment(

                        reference,

                        shipment("CANDIDATE", 1.0, 3.0),

                        unconfigured
                );

        ShipmentGeographicDiscoveryResult result =
                new ShipmentGeographicDiscoveryResult(

                        reference,

                        unconfigured,

                        WINDOW_START,

                        WINDOW_END,

                        List.of(candidate)
                );

        for (ShipmentGeographicSequence.Pattern pattern :
                ShipmentGeographicSequence.Pattern.values()) {

            var opportunities =
                    ShipmentGeographicOpportunity.prioritize(
                            result,
                            pattern
                    );

            assertEquals(
                    1,
                    opportunities.size()
            );

            assertEquals(

                    pattern == CONSOLIDATED

                            ? GeographicCompatibilityEvaluation
                                    .Status.SATISFIES_POLICY

                            : GeographicCompatibilityEvaluation
                                    .Status.VIOLATES_POLICY,

                    opportunities.getFirst()
                            .representativeEvaluation()
                            .status()
            );
        }
    }

    @Test
    void usesDeterministicReferenceOrderingForEquivalentCandidates() {

        ShipmentGeographicDiscoveryResult result =
                discovery(
                        shipment("BRAVO", 1.0, 3.0),
                        shipment("ALPHA", 1.0, 3.0)
                );

        assertEquals(
                List.of("ALPHA", "BRAVO"),

                references(
                        ShipmentGeographicOpportunity.prioritize(
                                result,
                                CONSOLIDATED
                        )
                )
        );
    }

    @Test
    void returnsNoOpportunitiesForEmptyCandidatePopulation() {

        ShipmentGeographicDiscoveryResult result =
                discovery();

        assertTrue(
                ShipmentGeographicOpportunity.prioritize(
                        result,
                        CONSOLIDATED
                ).isEmpty()
        );

        assertTrue(
                ShipmentGeographicOpportunity.prioritize(
                        result,
                        SEQUENTIAL
                ).isEmpty()
        );
    }

    private ShipmentGeographicDiscoveryResult discovery(
            PendingShipmentGeographicSnapshot... candidates
    ) {

        List<ShipmentGeographicCandidateAssessment> assessments =
                List.of(candidates)
                        .stream()
                        .map(candidate ->
                                new ShipmentGeographicCandidateAssessment(
                                        reference,
                                        candidate,
                                        policy
                                )
                        )
                        .toList();

        return new ShipmentGeographicDiscoveryResult(

                reference,

                policy,

                WINDOW_START,

                WINDOW_END,

                assessments
        );
    }

    private List<String> references(
            List<ShipmentGeographicOpportunity> opportunities
    ) {

        return opportunities.stream()
                .map(opportunity ->
                        opportunity.candidateAssessment()
                                .candidateShipment()
                                .reference()
                )
                .toList();
    }

    private PendingShipmentGeographicSnapshot shipment(

            String shipmentReference,

            double originLongitude,

            double destinationLongitude

    ) {

        return new PendingShipmentGeographicSnapshot(

                organizationId,

                UUID.randomUUID(),

                shipmentReference,

                0L,

                endpoint(originLongitude),

                endpoint(destinationLongitude),

                WINDOW_START,

                WINDOW_START,

                WINDOW_END
        );
    }

    private PendingShipmentGeographicSnapshot.Endpoint endpoint(
            double longitude
    ) {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        0.0,
                        longitude
                ),

                LOCATION_UPDATED_AT
        );
    }
}