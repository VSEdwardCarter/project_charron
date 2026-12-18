package com.charron.api.shipment.web;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicCandidateAssessment;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.OptionalDouble;
import java.util.UUID;

import static com.charron.api.shipment.domain.ShipmentGeographicSequence.Pattern.*;
import static org.junit.jupiter.api.Assertions.*;

class ShipmentGeographicDiscoveryResponseTest {

    private static final Instant START =
            Instant.parse("2027-01-05T08:00:00Z");

    private static final Instant END =
            Instant.parse("2027-01-05T17:00:00Z");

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

                    2L
            );

    @Test
    void paginatesResultsWithoutChangingPopulationCounts() {

        ShipmentGeographicDiscoveryResult discovery =
                discovery();

        ShipmentGeographicDiscoveryResponse response =
                ShipmentGeographicDiscoveryResponse.from(
                        discovery,
                        CONSOLIDATED,
                        1,
                        0
                );

        assertEquals(3, response.totalCandidates());

        assertEquals(1, response.candidates().size());

        assertEquals(
                2L,
                response.statusCounts().satisfiesPolicy()
        );

        assertEquals(
                1L,
                response.statusCounts().violatesPolicy()
        );

        assertEquals(
                "IDENTICAL",
                response.candidates()
                        .getFirst()
                        .shipment()
                        .reference()
        );

        assertEquals(1, response.limit());

        assertEquals(0, response.offset());
    }

    @Test
    void retainsPolicyViolatingCandidatesOnLaterPages() {

        ShipmentGeographicDiscoveryResponse response =
                ShipmentGeographicDiscoveryResponse.from(
                        discovery(),
                        CONSOLIDATED,
                        1,
                        2
                );

        assertEquals(3, response.totalCandidates());

        assertEquals(1, response.candidates().size());

        assertEquals(
                "SEPARATED",
                response.candidates()
                        .getFirst()
                        .shipment()
                        .reference()
        );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.VIOLATES_POLICY,
                response.candidates()
                        .getFirst()
                        .status()
        );
    }

    @Test
    void exposesAllSixSequenceEvaluationsForReturnedCandidate() {

        ShipmentGeographicDiscoveryResponse response =
                ShipmentGeographicDiscoveryResponse.from(
                        discovery(),
                        CONSOLIDATED,
                        1,
                        0
                );

        var candidate =
                response.candidates().getFirst();

        assertEquals(
                6,
                candidate.sequences().size()
        );

        assertTrue(
                candidate.sequences()
                        .stream()
                        .anyMatch(sequence ->
                                sequence.sequence()
                                        == candidate.representativeSequence()
                        )
        );

        assertTrue(
                candidate.sequences()
                        .stream()
                        .allMatch(sequence ->
                                sequence.criteria().size() == 4
                        )
        );
    }

    @Test
    void preservesReferenceAndPolicyRevisionInformation() {

        ShipmentGeographicDiscoveryResponse response =
                ShipmentGeographicDiscoveryResponse.from(
                        discovery(),
                        SEQUENTIAL,
                        25,
                        0
                );

        assertEquals(
                reference.shipmentId(),
                response.referenceShipment().shipmentId()
        );

        assertEquals(
                reference.demandRevision(),
                response.referenceShipment().demandRevision()
        );

        assertEquals(
                2L,
                response.policy().policyRevision()
        );

        assertTrue(
                response.policy().configured()
        );

        assertEquals(
                SEQUENTIAL,
                response.pattern()
        );

        assertEquals(START, response.windowStart());

        assertEquals(END, response.windowEnd());
    }

    @Test
    void returnsEmptyPageBeyondPopulation() {

        ShipmentGeographicDiscoveryResponse response =
                ShipmentGeographicDiscoveryResponse.from(
                        discovery(),
                        CONSOLIDATED,
                        25,
                        100
                );

        assertEquals(
                3,
                response.totalCandidates()
        );

        assertTrue(
                response.candidates().isEmpty()
        );

        assertEquals(
                2L,
                response.statusCounts().satisfiesPolicy()
        );
    }

    @Test
    void rejectsInvalidPagination() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ShipmentGeographicDiscoveryResponse.from(
                        discovery(),
                        CONSOLIDATED,
                        0,
                        0
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> ShipmentGeographicDiscoveryResponse.from(
                        discovery(),
                        CONSOLIDATED,
                        101,
                        0
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> ShipmentGeographicDiscoveryResponse.from(
                        discovery(),
                        CONSOLIDATED,
                        25,
                        -1
                )
        );
    }

    private ShipmentGeographicDiscoveryResult discovery() {

        List<ShipmentGeographicCandidateAssessment> candidates =
                List.of(

                                shipment("OVERLAPPING", 1.0, 3.0),

                                shipment("IDENTICAL", 0.0, 2.0),

                                shipment("SEPARATED", 5.0, 7.0)
                        )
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

                START,

                END,

                candidates
        );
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

                3L,

                endpoint(originLongitude),

                endpoint(destinationLongitude),

                START,

                START,

                END
        );
    }

    private PendingShipmentGeographicSnapshot.Endpoint endpoint(
            double longitude
    ) {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(0.0, longitude),

                START
        );
    }
}