package com.charron.api.planning.application;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.application.HandlingProfileRepository;
import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;
import com.charron.api.handling.domain.StopHandlingDurationEstimate.Activity;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.planning.domain.ShipmentTransportationOpportunityAssessment;

import com.charron.api.shipment.application.ShipmentGeographicDiscoveryService;
import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicCandidateAssessment;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;
import com.charron.api.shipment.domain.ShipmentGeographicOpportunity;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import com.charron.api.travel.application.TravelEstimationPolicyRepository;
import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransportationOpportunityAssessmentServiceTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final Instant END =
            START.plus(Duration.ofHours(24));

    private static final Instant INITIAL_ARRIVAL =
            START.plus(Duration.ofMinutes(15));

    private static final ShipmentGeographicSequence.Pattern PATTERN =
            ShipmentGeographicSequence.Pattern.CONSOLIDATED;

    private static final ShipmentGeographicSequence CONSOLIDATED =
            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private ShipmentGeographicDiscoveryService discoveryService;

    private HandlingProfileRepository handlingRepository;

    private TravelEstimationPolicyRepository travelRepository;

    private TransportationOpportunityAssessmentService service;

    private PendingShipmentGeographicSnapshot reference;

    private GeographicCompatibilityPolicySnapshot geographicPolicy;

    @BeforeEach
    void setUp() {

        discoveryService =
                mock(ShipmentGeographicDiscoveryService.class);

        handlingRepository =
                mock(HandlingProfileRepository.class);

        travelRepository =
                mock(TravelEstimationPolicyRepository.class);

        service = new TransportationOpportunityAssessmentService(

                discoveryService,

                handlingRepository,

                travelRepository
        );

        reference = shipment(
                "REFERENCE",
                39.70,
                39.74
        );

        geographicPolicy =
                GeographicCompatibilityPolicySnapshot
                        .unconfigured(ORGANIZATION);
    }

    // ========================================================
    // Population prioritization and pagination
    // ========================================================

    @Test
    void preservesGeographicPrioritizationAndAssessesOnlyRequestedPage() {

        var discovery = discovery(
                candidate("CANDIDATE-A", 39.71, 39.75),
                candidate("CANDIDATE-B", 39.80, 39.90),
                candidate("CANDIDATE-C", 39.72, 39.76)
        );

        configureDiscovery(discovery);

        var prioritized =
                ShipmentGeographicOpportunity.prioritize(
                        discovery,
                        PATTERN
                );

        var expected =
                prioritized.get(1).candidateAssessment();

        Set<UUID> expectedLocations =
                locationsFor(expected);

        configureUnconfiguredProfiles(expectedLocations);

        var result = assess(1, 1);

        assertEquals(3, result.totalCandidates());

        assertEquals(1, result.limit());

        assertEquals(1, result.offset());

        assertEquals(1, result.candidates().size());

        assertEquals(PATTERN, result.pattern());

        assertEquals(
                INITIAL_ARRIVAL,
                result.initialArrivalAt()
        );

        assertSame(
                discovery,
                result.discovery()
        );

        assertEquals(

                3L,

                result.geographicStatusCounts()
                        .values()
                        .stream()
                        .mapToLong(Long::longValue)
                        .sum()
        );

        var selected =
                result.candidates().getFirst();

        assertSame(

                expected,

                selected.geographicOpportunity()
                        .candidateAssessment()
        );

        assertSame(

                expected,

                selected.transportationAssessment()
                        .geographicCandidate()
        );

        verify(discoveryService).discover(

                ORGANIZATION,

                reference.shipmentId(),

                START,

                END
        );

        verify(handlingRepository).findByScope(

                ORGANIZATION,

                Optional.empty()
        );

        verify(handlingRepository).findLocationProfiles(

                ORGANIZATION,

                expectedLocations
        );

        verify(travelRepository)
                .findByOrganizationId(ORGANIZATION);

        verifyNoMoreInteractions(

                discoveryService,

                handlingRepository,

                travelRepository
        );
    }

    // ========================================================
    // System estimation defaults
    // ========================================================

    @Test
    void evaluatesAllSixSequencesUsingSystemDefaults() {

        var candidate =
                candidate("CANDIDATE-A", 39.71, 39.75);

        configureDiscovery(discovery(candidate));

        configureUnconfiguredProfiles(
                locationsFor(candidate)
        );

        var result = assess(25, 0);

        var assessment =
                result.candidates()
                        .getFirst()
                        .transportationAssessment();

        assertEquals(
                6,
                assessment.sequenceAssessments().size()
        );

        assertEquals(

                EnumSet.allOf(
                        ShipmentGeographicSequence.class
                ),

                assessment.sequenceAssessments()
                        .stream()
                        .map(
                                ShipmentTransportationOpportunityAssessment
                                        .SequenceAssessment
                                        ::sequence
                        )
                        .collect(Collectors.toSet())
        );

        assertFalse(
                result.travelPolicy().isPersisted()
        );

        assertFalse(
                result.organizationHandlingProfile()
                        .isPersisted()
        );

        assertEquals(

                "charron:preliminary-transportation-scenario:v1",

                result.scenarioBasisReference()
        );

        for (var sequence :
                assessment.sequenceAssessments()) {

            assertEquals(

                    INITIAL_ARRIVAL,

                    sequence.temporalAssessment()
                            .request()
                            .initialArrivalAt()
            );

            var originalEvaluation =
                    candidate.sequenceEvaluations()
                            .stream()
                            .filter(evaluation ->
                                    evaluation.assessment()
                                            .sequence()
                                            == sequence.sequence()
                            )
                            .findFirst()
                            .orElseThrow();

            assertSame(

                    originalEvaluation,

                    sequence.geographicEvaluation()
            );

            var expectedGeographicEvaluation =
                    new GeographicCompatibilityEvaluation(

                            com.charron.api.shipment.domain
                                    .SystemGeographicCompatibilityDefaults
                                    .policy(ORGANIZATION),

                            originalEvaluation.assessment()
                    );

            assertEquals(
                    expectedGeographicEvaluation.status(),
                    sequence.geographicStatus()
            );

            assertEquals(
                    expectedGeographicEvaluation.criterionResults(),
                    sequence.geographicEvaluation().criterionResults()
            );

            assertNotEquals(
                    GeographicCompatibilityEvaluation.Status.UNCONFIGURED,
                    sequence.geographicStatus()
            );

            assertTrue(

                    sequence.temporalAssessment()
                            .scheduleAssessment()
                            .isPresent()
            );
        }

        var request =
                assessment.assessmentFor(CONSOLIDATED)
                        .temporalAssessment()
                        .request();

        var loading =
                request.stops()
                        .getFirst()
                        .handlingEstimate()
                        .resolvedActivities()
                        .get(Activity.LOADING)
                        .estimate();

        assertEquals(

                "charron:handling-defaults:v1",

                loading.basisReference()
        );

        assertEquals(

                Duration.ofMinutes(30),

                loading.durationRange().minimum()
        );

        assertEquals(

                Duration.ofMinutes(60),

                loading.durationRange().maximum()
        );

        assertEquals(

                "charron:geographic-travel-defaults:v1",

                request.transferEstimates()
                        .getFirst()
                        .orElseThrow()
                        .basisReference()
        );
    }

    // ========================================================
    // Organization and location configuration
    // ========================================================

    @Test
    void resolvesConfiguredEstimationProfilesAndPreservesProvenance() {

        var candidate =
                candidate("CANDIDATE-A", 39.71, 39.75);

        configureDiscovery(discovery(candidate));

        UUID originId =
                reference.origin().locationId();

        UUID organizationProfileId =
                UUID.randomUUID();

        UUID locationProfileId =
                UUID.randomUUID();

        var organizationProfile =
                new HandlingProfileSnapshot(

                        Optional.of(organizationProfileId),

                        HandlingProfileConfiguration
                                .organizationDefault(

                                        ORGANIZATION,

                                        Map.of(

                                                Activity.LOADING,

                                                range(10, 15)
                                        )
                                ),

                        2L
                );

        var locationProfile =
                new HandlingProfileSnapshot(

                        Optional.of(locationProfileId),

                        HandlingProfileConfiguration
                                .locationOverride(

                                        ORGANIZATION,

                                        originId,

                                        Map.of(

                                                Activity.LOADING,

                                                range(5, 7)
                                        )
                                ),

                        3L
                );

        var travelPolicy =
                new TravelEstimationPolicySnapshot(

                        new TravelEstimationPolicy(

                                ORGANIZATION,

                                Optional.of(

                                        new TravelEstimationPolicy.Parameters(

                                                10.0,

                                                20.0,

                                                1.1,

                                                1.6
                                        )
                                )
                        ),

                        4L
                );

        when(handlingRepository.findByScope(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(Optional.of(organizationProfile));

        when(handlingRepository.findLocationProfiles(

                ORGANIZATION,

                locationsFor(candidate)

        )).thenReturn(

                Map.of(originId, locationProfile)
        );

        when(travelRepository.findByOrganizationId(

                ORGANIZATION

        )).thenReturn(Optional.of(travelPolicy));

        var result = assess(25, 0);

        assertEquals(

                organizationProfile,

                result.organizationHandlingProfile()
        );

        assertEquals(

                locationProfile,

                result.locationHandlingProfiles()
                        .get(originId)
        );

        assertEquals(

                travelPolicy,

                result.travelPolicy()
        );

        var request =
                result.candidates()
                        .getFirst()
                        .transportationAssessment()
                        .assessmentFor(CONSOLIDATED)
                        .temporalAssessment()
                        .request();

        // First pickup uses the location override.

        var firstLoading =
                request.stops()
                        .getFirst()
                        .handlingEstimate()
                        .resolvedActivities()
                        .get(Activity.LOADING)
                        .estimate();

        assertEquals(

                range(5, 7),

                firstLoading.durationRange()
        );

        assertEquals(

                "handling-profile:"
                        + locationProfileId
                        + ":revision:3",

                firstLoading.basisReference()
        );

        // Second pickup inherits the organization default.

        var secondLoading =
                request.stops()
                        .get(1)
                        .handlingEstimate()
                        .resolvedActivities()
                        .get(Activity.LOADING)
                        .estimate();

        assertEquals(

                range(10, 15),

                secondLoading.durationRange()
        );

        assertEquals(

                "handling-profile:"
                        + organizationProfileId
                        + ":revision:2",

                secondLoading.basisReference()
        );

        // Activities missing from both configurations
        // still receive system defaults.

        var locationProcessing =
                request.stops()
                        .getFirst()
                        .handlingEstimate()
                        .resolvedActivities()
                        .get(Activity.LOCATION_PROCESSING)
                        .estimate();

        assertEquals(

                range(10, 20),

                locationProcessing.durationRange()
        );

        assertEquals(

                "charron:handling-defaults:v1",

                locationProcessing.basisReference()
        );

        // Travel estimation uses the organization policy.

        assertEquals(

                "travel-estimation-policy:"
                        + ORGANIZATION
                        + ":revision:4",

                request.transferEstimates()
                        .getFirst()
                        .orElseThrow()
                        .basisReference()
        );
    }

    // ========================================================
    // Empty result pages
    // ========================================================

    @Test
    void doesNotRetrieveLocationProfilesForEmptyPage() {

        configureDiscovery(

                discovery(

                        candidate(
                                "CANDIDATE-A",
                                39.71,
                                39.75
                        )
                )
        );

        when(handlingRepository.findByScope(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(Optional.empty());

        when(travelRepository.findByOrganizationId(

                ORGANIZATION

        )).thenReturn(Optional.empty());

        var result = assess(25, 10);

        assertEquals(1, result.totalCandidates());

        assertTrue(result.candidates().isEmpty());

        assertTrue(result.locationHandlingProfiles().isEmpty());

        verify(handlingRepository, never())
                .findLocationProfiles(any(), any());
    }

    // ========================================================
    // Request validation
    // ========================================================

    @Test
    void rejectsInvalidPaginationBeforeRepositoryAccess() {

        assertThrows(

                IllegalArgumentException.class,

                () -> assess(0, 0)
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> assess(101, 0)
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> assess(25, -1)
        );

        verifyNoInteractions(

                discoveryService,

                handlingRepository,

                travelRepository
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private TransportationOpportunityAssessmentService.AssessmentPage
    assess(

            int limit,

            int offset

    ) {

        return service.assess(

                ORGANIZATION,

                reference.shipmentId(),

                START,

                END,

                INITIAL_ARRIVAL,

                PATTERN,

                limit,

                offset
        );
    }

    private void configureDiscovery(
            ShipmentGeographicDiscoveryResult discovery
    ) {

        when(discoveryService.discover(

                ORGANIZATION,

                reference.shipmentId(),

                START,

                END

        )).thenReturn(discovery);
    }

    private void configureUnconfiguredProfiles(
            Set<UUID> locations
    ) {

        when(handlingRepository.findByScope(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(Optional.empty());

        when(handlingRepository.findLocationProfiles(

                ORGANIZATION,

                locations

        )).thenReturn(Map.of());

        when(travelRepository.findByOrganizationId(

                ORGANIZATION

        )).thenReturn(Optional.empty());
    }

    private ShipmentGeographicDiscoveryResult discovery(
            ShipmentGeographicCandidateAssessment... candidates
    ) {

        return new ShipmentGeographicDiscoveryResult(

                reference,

                geographicPolicy,

                START,

                END,

                List.of(candidates)
        );
    }

    private ShipmentGeographicCandidateAssessment candidate(

            String reference,

            double originLatitude,

            double destinationLatitude

    ) {

        return new ShipmentGeographicCandidateAssessment(

                this.reference,

                shipment(
                        reference,
                        originLatitude,
                        destinationLatitude
                ),

                geographicPolicy
        );
    }

    private PendingShipmentGeographicSnapshot shipment(

            String reference,

            double originLatitude,

            double destinationLatitude

    ) {

        return new PendingShipmentGeographicSnapshot(

                ORGANIZATION,

                UUID.randomUUID(),

                reference,

                1L,

                endpoint(originLatitude),

                endpoint(destinationLatitude),

                START,

                START,

                END
        );
    }

    private PendingShipmentGeographicSnapshot.Endpoint endpoint(
            double latitude
    ) {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        latitude,
                        -104.90
                ),

                START
        );
    }

    private Set<UUID> locationsFor(
            ShipmentGeographicCandidateAssessment candidate
    ) {

        return Set.of(

                candidate.referenceShipment()
                        .origin().locationId(),

                candidate.referenceShipment()
                        .destination().locationId(),

                candidate.candidateShipment()
                        .origin().locationId(),

                candidate.candidateShipment()
                        .destination().locationId()
        );
    }

    private DurationRange range(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new DurationRange(

                Duration.ofMinutes(minimumMinutes),

                Duration.ofMinutes(maximumMinutes)
        );
    }
}