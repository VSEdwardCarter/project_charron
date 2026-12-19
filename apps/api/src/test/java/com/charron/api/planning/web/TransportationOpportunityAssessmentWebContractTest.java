package com.charron.api.planning.web;

import com.charron.api.handling.application.HandlingProfileRepository;
import com.charron.api.handling.domain.StopHandlingDurationEstimate.Activity;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.planning.application.TransportationOpportunityAssessmentService;
import com.charron.api.planning.domain.TemporalPlanningRangeAssessment;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import com.charron.api.shipment.application.ShipmentGeographicDiscoveryLimitException;
import com.charron.api.shipment.application.ShipmentGeographicDiscoveryService;
import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicCandidateAssessment;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import com.charron.api.temporal.domain.TemporalScheduleAssessment;

import com.charron.api.travel.application.TravelEstimationPolicyRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;

import java.time.Duration;
import java.time.Instant;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransportationOpportunityAssessmentWebContractTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID MEMBERSHIP_ID =
            UUID.randomUUID();

    private static final Instant START =
            Instant.parse("2026-12-19T08:00:00Z");

    private static final Instant END =
            START.plus(Duration.ofHours(24));

    private static final Instant ARRIVAL =
            START.plus(Duration.ofMinutes(15));

    private static final ShipmentGeographicSequence CONSOLIDATED =
            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private ShipmentGeographicDiscoveryService discoveryService;

    private HandlingProfileRepository handlingRepository;

    private TravelEstimationPolicyRepository travelRepository;

    private TransportationOpportunityAssessmentController controller;

    private CharronPrincipal principal;

    private PendingShipmentGeographicSnapshot reference;

    @BeforeEach
    void setUp() {

        discoveryService =
                mock(ShipmentGeographicDiscoveryService.class);

        handlingRepository =
                mock(HandlingProfileRepository.class);

        travelRepository =
                mock(TravelEstimationPolicyRepository.class);

        principal =
                mock(CharronPrincipal.class);

        when(principal.getUserId())
                .thenReturn(USER_ID);

        var service =
                new TransportationOpportunityAssessmentService(

                        discoveryService,

                        handlingRepository,

                        travelRepository
                );

        controller =
                new TransportationOpportunityAssessmentController(

                        service,

                        new OperationalAuthorizationService()
                );

        reference = shipment(

                "REFERENCE",

                39.70,

                39.74
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    // ========================================================
    // Read authorization
    // ========================================================

    @ParameterizedTest
    @EnumSource(OrganizationRole.class)
    void permitsAllOrganizationReadRoles(
            OrganizationRole role
    ) {

        establishContext(role);

        configureDiscovery(false);

        var response = assess(

                ORGANIZATION_ID,

                principal,

                ARRIVAL
        );

        assertEquals(

                reference.shipmentId(),

                response.referenceShipment()
                        .shipmentId()
        );

        assertEquals(

                ARRIVAL,

                response.initialArrivalAt()
        );

        assertEquals(1, response.totalCandidates());

        assertEquals(

                6,

                response.candidates()
                        .getFirst()
                        .sequences()
                        .size()
        );
    }

    @Test
    void rejectsCrossOrganizationAssessment() {

        establishContext(OrganizationRole.OWNER);

        assertThrows(

                AccessDeniedException.class,

                () -> assess(

                        UUID.randomUUID(),

                        principal,

                        ARRIVAL
                )
        );

        verifyNoInteractions(

                discoveryService,

                handlingRepository,

                travelRepository
        );
    }

    @Test
    void rejectsUnauthenticatedAssessment() {

        establishContext(OrganizationRole.OWNER);

        assertThrows(

                AccessDeniedException.class,

                () -> assess(

                        ORGANIZATION_ID,

                        null,

                        ARRIVAL
                )
        );

        verifyNoInteractions(

                discoveryService,

                handlingRepository,

                travelRepository
        );
    }

    // ========================================================
    // Schedule and estimate response contracts
    // ========================================================

    @Test
    void exposesBothScheduleScenariosAndEstimationEvidence() {

        establishContext(OrganizationRole.OPERATOR);

        configureDiscovery(false);

        var response =
                assess(
                        ORGANIZATION_ID,
                        principal,
                        ARRIVAL
                );

        var sequence =
                consolidatedSequence(response);

        assertEquals(

                GeographicCompatibilityEvaluation.Status.SATISFIES_POLICY,

                sequence.geographicAssessment().status()
        );

        assertEquals(

                TemporalPlanningRangeAssessment.Status.ROBUSTLY_FEASIBLE,

                sequence.temporalStatus()
        );

        assertNotNull(sequence.schedule());

        var geographicPolicy = response.geographicPolicy();

        assertFalse(geographicPolicy.configured());

        assertFalse(geographicPolicy.persisted());

        assertEquals(
                0L,
                geographicPolicy.policyRevision()
        );

        assertNull(
                geographicPolicy.maximumAdditionalDistanceMeters()
        );

        assertEquals(
                "SYSTEM_DEFAULT",
                geographicPolicy.resolutionLevel().name()
        );

        assertEquals(
                "charron:geographic-compatibility-defaults:v1",
                geographicPolicy.basisReference()
        );

        var effective = geographicPolicy.effectiveCriteria();

        assertEquals(
                40_233.6,
                effective.maximumAdditionalDistanceMeters(),
                0.000001
        );

        assertEquals(
                0.15,
                effective.maximumRelativeDistanceIncreaseFraction(),
                0.000001
        );

        assertEquals(
                0.0,
                effective.minimumConsolidationDistanceReductionMeters(),
                0.000001
        );

        assertEquals(
                80_467.2,
                effective.maximumEmptyTransferDistanceMeters(),
                0.000001
        );

        assertEquals(4, sequence.stops().size());

        assertEquals(3, sequence.transfers().size());

        var minimum =
                sequence.schedule()
                        .minimumDurationScenario();

        var maximum =
                sequence.schedule()
                        .maximumDurationScenario();

        assertEquals(

                ARRIVAL,

                minimum.initialArrivalAt()
        );

        assertEquals(

                ARRIVAL,

                maximum.initialArrivalAt()
        );

        assertEquals(

                TemporalScheduleAssessment.Status.SATISFIES_WINDOWS,

                minimum.status()
        );

        assertEquals(

                TemporalScheduleAssessment.Status.SATISFIES_WINDOWS,

                maximum.status()
        );

        assertFalse(

                maximum.finalCompletionAt()
                        .isBefore(minimum.finalCompletionAt())
        );

        assertEquals(

                0,

                minimum.elapsedSeconds().compareTo(

                        sequence.schedule()
                                .elapsedDuration()
                                .minimumSeconds()
                )
        );

        assertEquals(

                0,

                maximum.elapsedSeconds().compareTo(

                        sequence.schedule()
                                .elapsedDuration()
                                .maximumSeconds()
                )
        );

        assertScenarioTotals(minimum);

        assertScenarioTotals(maximum);

        for (int index = 0; index < 4; index++) {

            var stop =
                    sequence.stops().get(index);

            var minimumStop =
                    minimum.stops().get(index);

            var maximumStop =
                    maximum.stops().get(index);

            assertEquals(

                    stop.stopReference(),

                    minimumStop.stopReference()
            );

            assertEquals(

                    stop.stopReference(),

                    maximumStop.stopReference()
            );

            assertFalse(

                    minimumStop.serviceStartAt()
                            .isBefore(minimumStop.arrivalAt())
            );

            assertFalse(

                    maximumStop.serviceCompletionAt()
                            .isBefore(minimumStop.serviceCompletionAt())
            );

            assertTrue(minimumStop.satisfiesServiceWindow());

            assertTrue(maximumStop.satisfiesServiceWindow());
        }

        var loading =
                sequence.stops()
                        .getFirst()
                        .handlingActivities()
                        .stream()

                        .filter(activity ->
                                activity.activity()
                                        == Activity.LOADING
                        )

                        .findFirst()
                        .orElseThrow();

        assertEquals(

                "charron:handling-defaults:v1",

                loading.basisReference()
        );

        assertEquals(

                0,

                loading.duration()
                        .minimumSeconds()
                        .compareTo(BigDecimal.valueOf(1800L))
        );

        assertEquals(

                0,

                loading.duration()
                        .maximumSeconds()
                        .compareTo(BigDecimal.valueOf(3600L))
        );

        for (var transfer : sequence.transfers()) {

            assertNotNull(transfer.estimate());

            assertEquals(

                    "charron:geographic-travel-defaults:v1",

                    transfer.estimate()
                            .basisReference()
            );
        }

        assertTrue(
                sequence.missingHandlingEstimates().isEmpty()
        );

        assertTrue(
                sequence.undeterminedHandlingActivities().isEmpty()
        );

        assertTrue(
                sequence.missingTransferEstimates().isEmpty()
        );
    }

    // ========================================================
    // Infeasible schedules remain inspectable
    // ========================================================

    @Test
    void preservesScheduleEvidenceForInfeasibleSequences() {

        establishContext(OrganizationRole.OPERATOR);

        configureDiscovery(false);

        Instant lateArrival =
                END.plus(Duration.ofHours(1));

        var response = assess(

                ORGANIZATION_ID,

                principal,

                lateArrival
        );

        var sequence =
                consolidatedSequence(response);

        assertEquals(

                TemporalPlanningRangeAssessment.Status.INFEASIBLE,

                sequence.temporalStatus()
        );

        assertNotNull(sequence.schedule());

        assertEquals(

                TemporalScheduleAssessment.Status.VIOLATES_WINDOWS,

                sequence.schedule()
                        .minimumDurationScenario()
                        .status()
        );

        assertTrue(

                sequence.schedule()
                        .minimumDurationScenario()
                        .violatedStopCount() > 0
        );

        assertTrue(

                sequence.schedule()
                        .maximumLateness()
                        .minimumSeconds()
                        .signum() > 0
        );

        assertEquals(

                GeographicCompatibilityEvaluation.Status.SATISFIES_POLICY,

                sequence.geographicAssessment().status()
        );
    }

    // ========================================================
    // Missing travel estimates
    // ========================================================

    @Test
    void doesNotInventScheduleWhenTransferIsUnevaluable() {

        establishContext(OrganizationRole.OPERATOR);

        configureDiscovery(true);

        var response = assess(

                ORGANIZATION_ID,

                principal,

                ARRIVAL
        );

        var sequence =
                consolidatedSequence(response);

        assertEquals(

                TemporalPlanningRangeAssessment.Status.UNEVALUABLE,

                sequence.temporalStatus()
        );

        assertNull(sequence.schedule());

        assertEquals(

                4,

                sequence.stops().size()
        );

        assertEquals(

                3,

                sequence.transfers().size()
        );

        assertNull(

                sequence.transfers()
                        .getFirst()
                        .estimate()
        );

        assertTrue(

                sequence.missingTransferEstimates()
                        .stream()
                        .anyMatch(missing ->

                                "FIRST_PICKUP".equals(
                                        missing.departureStopReference()
                                )

                                        && "SECOND_PICKUP".equals(
                                        missing.arrivalStopReference()
                                )
                        )
        );
    }

    // ========================================================
    // Error response contracts
    // ========================================================

    @Test
    void mapsInvalidAssessmentRequest() {

        var handler =
                new TransportationOpportunityAssessmentExceptionHandler();

        var problem =
                handler.handleInvalidRequest(

                        new IllegalArgumentException(
                                "Page offset cannot be negative"
                        )
                );

        assertEquals(400, problem.getStatus());

        assertEquals(

                "INVALID_TRANSPORTATION_ASSESSMENT_REQUEST",

                problem.getProperties().get("code")
        );
    }

    @Test
    void preservesMissingReferenceErrorCode() {

        var handler =
                new TransportationOpportunityAssessmentExceptionHandler();

        var problem =
                handler.handleReferenceNotFound();

        assertEquals(404, problem.getStatus());

        assertEquals(

                "GEOGRAPHIC_DISCOVERY_REFERENCE_NOT_FOUND",

                problem.getProperties().get("code")
        );
    }

    @Test
    void preservesDiscoveryPopulationLimitInformation() {

        var handler =
                new TransportationOpportunityAssessmentExceptionHandler();

        var problem =
                handler.handlePopulationLimit(

                        new ShipmentGeographicDiscoveryLimitException(
                                10_000
                        )
                );

        assertEquals(400, problem.getStatus());

        assertEquals(

                "GEOGRAPHIC_DISCOVERY_POPULATION_LIMIT_EXCEEDED",

                problem.getProperties().get("code")
        );

        assertEquals(

                10_000,

                problem.getProperties()
                        .get("maximumCandidates")
        );

        assertEquals(

                Boolean.TRUE,

                problem.getProperties()
                        .get("narrowerWindowRequired")
        );
    }

    // ========================================================
    // Test assertions
    // ========================================================

    private void assertScenarioTotals(

            TransportationOpportunityAssessmentResponse
                    .ScheduleScenarioResponse scenario

    ) {

        BigDecimal total =
                scenario.travelSeconds()

                        .add(scenario.handlingSeconds())

                        .add(scenario.waitingSeconds());

        assertEquals(

                0,

                total.compareTo(scenario.elapsedSeconds())
        );
    }

    private TransportationOpportunityAssessmentResponse.SequenceResponse
    consolidatedSequence(

            TransportationOpportunityAssessmentResponse response

    ) {

        return response.candidates()
                .getFirst()
                .sequences()
                .stream()

                .filter(sequence ->
                        sequence.sequence() == CONSOLIDATED
                )

                .findFirst()
                .orElseThrow();
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private TransportationOpportunityAssessmentResponse assess(

            UUID organizationId,

            CharronPrincipal principal,

            Instant initialArrival

    ) {

        return controller.assess(

                organizationId,

                null,

                reference.shipmentId(),

                principal,

                START,

                END,

                initialArrival,

                ShipmentGeographicSequence.Pattern.CONSOLIDATED,

                25,

                0
        );
    }

    private void establishContext(
            OrganizationRole role
    ) {

        TenantContextHolder.establish(

                new TenantContext(

                        USER_ID,

                        ORGANIZATION_ID,

                        MEMBERSHIP_ID,

                        role,

                        OrganizationAuthorizationService
                                .permissionsForRole(role)
                )
        );
    }

    private void configureDiscovery(
            boolean identicalPickupCoordinates
    ) {

        var policy =
                GeographicCompatibilityPolicySnapshot
                        .unconfigured(ORGANIZATION_ID);

        var candidate =
                shipment(

                        "CANDIDATE",

                        identicalPickupCoordinates
                                ? 39.70
                                : 39.71,

                        39.75
                );

        var assessment =
                new ShipmentGeographicCandidateAssessment(

                        reference,

                        candidate,

                        policy
                );

        var discovery =
                new ShipmentGeographicDiscoveryResult(

                        reference,

                        policy,

                        START,

                        END,

                        List.of(assessment)
                );

        when(discoveryService.discover(

                ORGANIZATION_ID,

                reference.shipmentId(),

                START,

                END

        )).thenReturn(discovery);

        when(handlingRepository.findByScope(

                ORGANIZATION_ID,

                Optional.empty()

        )).thenReturn(Optional.empty());

        when(handlingRepository.findLocationProfiles(

                eq(ORGANIZATION_ID),

                anySet()

        )).thenReturn(Map.of());

        when(travelRepository.findByOrganizationId(

                ORGANIZATION_ID

        )).thenReturn(Optional.empty());
    }

    private PendingShipmentGeographicSnapshot shipment(

            String reference,

            double originLatitude,

            double destinationLatitude

    ) {

        return new PendingShipmentGeographicSnapshot(

                ORGANIZATION_ID,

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
}