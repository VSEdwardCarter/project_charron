package com.charron.api.shipment.application;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryPopulation;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShipmentGeographicDiscoveryServiceTest {

    private static final Instant WINDOW_START =
            Instant.parse("2027-01-05T08:00:00Z");

    private static final Instant WINDOW_END =
            Instant.parse("2027-01-05T17:00:00Z");

    private static final Instant LOCATION_UPDATED_AT =
            Instant.parse("2027-01-01T08:00:00Z");

    private ShipmentGeographicRepository repository;

    private ShipmentGeographicDiscoveryService service;

    private UUID organizationId;

    private PendingShipmentGeographicSnapshot reference;

    @BeforeEach
    void setUp() {

        repository = mock(
                ShipmentGeographicRepository.class
        );

        service = new ShipmentGeographicDiscoveryService(
                repository
        );

        organizationId = UUID.randomUUID();

        reference = shipment(
                organizationId,
                0.0,
                2.0
        );
    }

    @Test
    void evaluatesEveryCandidateUsingSamePolicySnapshot() {

        GeographicCompatibilityPolicySnapshot policy =
                configuredPolicy();

        PendingShipmentGeographicSnapshot first =
                shipment(organizationId, 1.0, 3.0);

        PendingShipmentGeographicSnapshot second =
                shipment(organizationId, 5.0, 7.0);

        stubPopulation(
                policy,
                List.of(first, second)
        );

        ShipmentGeographicDiscoveryResult result =
                discover();

        assertEquals(
                reference,
                result.referenceShipment()
        );

        assertEquals(
                policy,
                result.policySnapshot()
        );

        assertEquals(
                WINDOW_START,
                result.windowStart()
        );

        assertEquals(
                WINDOW_END,
                result.windowEnd()
        );

        assertEquals(2, result.candidateCount());

        assertEquals(
                1L,
                result.policySatisfyingCandidateCount()
        );

        assertEquals(
                first,
                result.candidates()
                        .getFirst()
                        .candidateShipment()
        );

        assertEquals(
                second,
                result.candidates()
                        .getLast()
                        .candidateShipment()
        );

        assertTrue(
                result.candidates().stream()
                        .allMatch(candidate ->
                                candidate.policySnapshot().equals(policy)
                        )
        );

        verify(repository).findDiscoveryPopulation(
                organizationId,
                reference.shipmentId(),
                WINDOW_START,
                WINDOW_END,
                ShipmentGeographicDiscoveryService.MAX_CANDIDATES + 1
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void returnsValidResultWithoutCandidates() {

        stubPopulation(
                configuredPolicy(),
                List.of()
        );

        ShipmentGeographicDiscoveryResult result =
                discover();

        assertEquals(0, result.candidateCount());

        assertEquals(
                0L,
                result.policySatisfyingCandidateCount()
        );

        assertEquals(
                reference,
                result.referenceShipment()
        );
    }

    @Test
    void evaluatesCandidatesUsingInheritedSystemPolicy() {

        GeographicCompatibilityPolicySnapshot unconfigured =
                GeographicCompatibilityPolicySnapshot.unconfigured(
                        organizationId
                );

        stubPopulation(
                unconfigured,
                List.of(
                        shipment(organizationId, 1.0, 3.0)
                )
        );

        ShipmentGeographicDiscoveryResult result =
                discover();

        assertEquals(1, result.candidateCount());

        assertEquals(
                1L,
                result.policySatisfyingCandidateCount()
        );

        assertEquals(
                GeographicCompatibilityPolicySnapshot
                        .ResolutionLevel.SYSTEM_DEFAULT,
                result.policySnapshot().resolutionLevel()
        );

        assertEquals(
                "charron:geographic-compatibility-defaults:v1",
                result.policySnapshot().basisReference()
        );

        assertFalse(
                result.policySnapshot().isPersisted()
        );

        assertEquals(
                0L,
                result.policySnapshot().policyRevision()
        );

        assertFalse(
                result.policySnapshot()
                        .policy()
                        .hasConfiguredCriteria()
        );
    }

    @Test
    void rejectsOversizedPopulationBeforeAssessment() {

        PendingShipmentGeographicSnapshot candidate =
                shipment(organizationId, 1.0, 3.0);

        stubPopulation(
                configuredPolicy(),
                Collections.nCopies(
                        ShipmentGeographicDiscoveryService
                                .MAX_CANDIDATES + 1,
                        candidate
                )
        );

        ShipmentGeographicDiscoveryLimitException exception =
                assertThrows(
                        ShipmentGeographicDiscoveryLimitException.class,
                        this::discover
                );

        assertEquals(
                ShipmentGeographicDiscoveryService.MAX_CANDIDATES,
                exception.maximumCandidates()
        );
    }

    @Test
    void rejectsMissingPendingReferenceShipment() {

        when(
                repository.findDiscoveryPopulation(
                        organizationId,
                        reference.shipmentId(),
                        WINDOW_START,
                        WINDOW_END,
                        ShipmentGeographicDiscoveryService
                                .MAX_CANDIDATES + 1
                )
        ).thenReturn(Optional.empty());

        assertThrows(
                NoSuchElementException.class,
                this::discover
        );
    }

    @Test
    void rejectsInvalidDiscoveryWindowBeforeQueryingDatabase() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.discover(
                        organizationId,
                        reference.shipmentId(),
                        WINDOW_END,
                        WINDOW_START
                )
        );

        verifyNoInteractions(repository);
    }

    private ShipmentGeographicDiscoveryResult discover() {

        return service.discover(

                organizationId,

                reference.shipmentId(),

                WINDOW_START,

                WINDOW_END
        );
    }

    private void stubPopulation(

            GeographicCompatibilityPolicySnapshot policy,

            List<PendingShipmentGeographicSnapshot> candidates

    ) {

        when(
                repository.findDiscoveryPopulation(
                        organizationId,
                        reference.shipmentId(),
                        WINDOW_START,
                        WINDOW_END,
                        ShipmentGeographicDiscoveryService
                                .MAX_CANDIDATES + 1
                )
        ).thenReturn(
                Optional.of(
                        new ShipmentGeographicDiscoveryPopulation(
                                reference,
                                policy,
                                candidates
                        )
                )
        );
    }

    private GeographicCompatibilityPolicySnapshot configuredPolicy() {

        return new GeographicCompatibilityPolicySnapshot(

                new GeographicCompatibilityPolicy(

                        organizationId,

                        OptionalDouble.of(0.0),

                        OptionalDouble.empty(),

                        OptionalDouble.of(1.0),

                        OptionalDouble.of(0.0)
                ),

                1L
        );
    }

    private PendingShipmentGeographicSnapshot shipment(

            UUID organization,

            double originLongitude,

            double destinationLongitude

    ) {

        UUID shipmentId = UUID.randomUUID();

        return new PendingShipmentGeographicSnapshot(

                organization,

                shipmentId,

                "SHIP-" + shipmentId,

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