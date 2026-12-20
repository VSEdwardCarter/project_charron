package com.charron.api.planning.application;

import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.common.measurement.Weight;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentCategory;
import com.charron.api.fleet.domain.EquipmentSpecifications;
import com.charron.api.fleet.domain.WeightSpecifications;

import com.charron.api.handling.application.HandlingProfileRepository;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.loading.application.LoadingCargoCatalogLookup;
import com.charron.api.loading.domain.LoadWeightFeasibility;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.planning.domain.ShipmentSequenceEquipmentAssessment;

import com.charron.api.planning.domain.ShipmentSequenceSpatialAssessment;
import com.charron.api.planning.domain.ShipmentSequenceLoadingTransitionAssessment;
import com.charron.api.planning.domain.ShipmentSequenceHandlingResolver;
import com.charron.api.planning.domain.TemporalPlanningRangeAssessment;

import com.charron.api.planning.web.TransportationEquipmentAssessmentController;
import com.charron.api.planning.web.TransportationEquipmentAssessmentResponse;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import tools.jackson.databind.ObjectMapper;

import com.charron.api.shipment.application.GeographicCompatibilityPolicyService;
import com.charron.api.shipment.application.ShipmentGeographicRepository;
import com.charron.api.shipment.application.ShipmentRepository;

import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;
import com.charron.api.shipment.domain.ShipmentStatus;

import com.charron.api.travel.application.TravelEstimationPolicyRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.dao.OptimisticLockingFailureException;

import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.RoadRouteGeometry;
import com.charron.api.routing.domain.RoadRouteLeg;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoutingProvenance;
import com.charron.api.routing.domain.TruckRoutingProfile;
import com.charron.api.routing.domain.RoadRoutingRequest;

import com.charron.api.planning.web.TransportationRoadRoutingAssessmentResponse;

import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentSequenceEquipmentAssessment.ModeledCapacityStatus.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransportationEquipmentAssessmentServiceTest {

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID FIRST_SHIPMENT =
            UUID.randomUUID();

    private static final UUID SECOND_SHIPMENT =
            UUID.randomUUID();

    private static final UUID EQUIPMENT_ID =
            UUID.randomUUID();

    private static final UUID SPACE_ID =
            UUID.randomUUID();

    private static final UUID CARGO_A =
            UUID.randomUUID();

    private static final UUID CARGO_B =
            UUID.randomUUID();

    private static final long FIRST_REVISION = 2L;

    private static final long SECOND_REVISION = 3L;

    private static final ShipmentGeographicSequence
            CONSOLIDATED =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private ShipmentGeographicRepository geographicRepository;

    private ShipmentRepository shipmentRepository;

    private GeographicCompatibilityPolicyService
            geographicPolicyService;

    private EquipmentRepository equipmentRepository;

    private EquipmentCargoSpaceRepository cargoSpaceRepository;

    private LoadingCargoCatalogLookup cargoCatalogLookup;

    private HandlingProfileRepository handlingRepository;

    private TravelEstimationPolicyRepository travelRepository;

    private TransportationEquipmentAssessmentService service;

    private PendingShipmentGeographicSnapshot firstSnapshot;

    private PendingShipmentGeographicSnapshot secondSnapshot;

    private Shipment firstShipment;

    private Shipment secondShipment;

    private Equipment equipment;

    private CargoSpaceSpecifications space;

    // ========================================================
    // Test setup
    // ========================================================

    @BeforeEach
    void setUp() {

        geographicRepository =
                mock(ShipmentGeographicRepository.class);

        shipmentRepository =
                mock(ShipmentRepository.class);

        geographicPolicyService =
                mock(GeographicCompatibilityPolicyService.class);

        equipmentRepository =
                mock(EquipmentRepository.class);

        cargoSpaceRepository =
                mock(EquipmentCargoSpaceRepository.class);

        cargoCatalogLookup =
                mock(LoadingCargoCatalogLookup.class);

        handlingRepository =
                mock(HandlingProfileRepository.class);

        travelRepository =
                mock(TravelEstimationPolicyRepository.class);

        service = new TransportationEquipmentAssessmentService(

                geographicRepository,

                shipmentRepository,

                geographicPolicyService,

                equipmentRepository,

                cargoSpaceRepository,

                cargoCatalogLookup,

                handlingRepository,

                travelRepository,

                1000,

                500_000_000L
        );

        configureShipments();

        configureEquipment();

        configureCargo();

        configurePolicies();
    }

    // ========================================================
    // Successful assessment
    // ========================================================

    @Test
    void assessesSelectedOrganizationEquipmentAndCargoSpace() {

        var result = service.assess(

                ORGANIZATION,

                request()
        );

        var assessment = result.assessment();

        assertEquals(

                SATISFIES_MODELED_CONSTRAINTS,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                EQUIPMENT_ID,

                assessment.equipmentScenario()
                        .equipmentId()
        );

        assertEquals(

                SPACE_ID,

                assessment.equipmentScenario()
                        .cargoSpaceId()
        );

        assertEquals(

                new Weight(12_000_000L),

                assessment.equipmentScenario()
                        .availablePayload()
        );

        assertEquals(

                BigInteger.valueOf(11_000_000L),

                assessment.payloadAssessment()
                        .peakTotalWeightGrams()
                        .orElseThrow()
        );

        assertEquals(

                "Planning Equipment",

                result.equipmentName()
        );

        assertEquals(

                "Main Cargo Space",

                result.cargoSpaceName()
        );

        assertEquals(

                CONSOLIDATED,

                assessment.sequence()
                        .geographicSequence()
        );

        assertEquals(

                ShipmentSequenceEquipmentAssessment
                        .BASIS_REFERENCE,

                assessment.basisReference()
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void integratesEquipmentAssessmentWithRoadRoutingAndTemporalRefinement() {

        var requests = new ArrayList<RoadRoutingRequest>();

        RoadRoutingProvider provider = routingRequest -> {

            requests.add(routingRequest);

            var duration = Duration.ofMinutes(10);

            return new RoadRoutingOutcome.Success(

                    routingRequest,

                    new RoutingProvenance(

                            "test-provider",

                            Optional.of("1"),

                            Optional.of("colorado-test"),

                            START
                    ),

                    5_000L,

                    duration,

                    List.of(

                            new RoadRouteLeg(

                                    0,

                                    5_000L,

                                    duration,

                                    new RoadRouteGeometry(
                                            routingRequest.waypoints()
                                    )
                            )
                    ),

                    Set.of(
                            RoadRoutingOutcome.Limitation.NO_LIVE_TRAFFIC
                    )
            );
        };

        ObjectProvider<RoadRoutingProvider> providers =
                mock(ObjectProvider.class);

        when(providers.getIfAvailable())
                .thenReturn(provider);

        var routingService =
                new TransportationRoadRoutingAssessmentService(

                        service,

                        providers
                );

        var baseline = new TruckRoutingProfile(

                new Weight(15_000_000L),

                18_000L,

                2_500L,

                4_000L,

                5
        );

        var result = routingService.assess(

                ORGANIZATION,

                new TransportationRoadRoutingAssessmentService
                        .Request(

                        request(),

                        baseline
                )
        );

        assertEquals(3, requests.size());

        var equipmentAssessment =
                result.equipmentAssessment().assessment();

        var payload =
                equipmentAssessment.payloadAssessment();

        var operationalTransfers = payload.cargoContext()

                .operationalContext()

                .transfers();

        for (int index = 0; index < requests.size(); index++) {

            var transfer = operationalTransfers.get(index);

            long expectedWeight = baseline.grossOperatingWeight()
                    .grams()

                    + payload.stop(transfer.departure().action())

                    .after()

                    .totalWeightGrams()

                    .orElseThrow()

                    .longValueExact();

            assertEquals(

                    expectedWeight,

                    requests.get(index)
                            .vehicleProfile()
                            .grossOperatingWeight()
                            .grams()
            );
        }

        assertEquals(

                26_000_000L,

                requests.get(1)
                        .vehicleProfile()
                        .grossOperatingWeight()
                        .grams()
        );

        assertEquals(

                3,

                result.roadTemporalAssessment()
                        .routingAssessment()
                        .successfulTransfers()
                        .size()
        );

        var response =
                TransportationRoadRoutingAssessmentResponse
                        .from(result);

        assertEquals(

                CONSOLIDATED,

                response.equipmentAssessment().sequence()
        );

        var firstTransfer = response.roadRoutingAssessment()

                .transfers()

                .getFirst();

        assertEquals(

                TransportationRoadRoutingAssessmentResponse
                        .TransferStatus.SUCCESS,

                firstTransfer.status()
        );

        assertEquals(

                "Feature",

                firstTransfer.feature().type()
        );

        assertEquals(

                "LineString",

                firstTransfer.feature().geometry().type()
        );

        assertEquals(

                List.of(-104.90, 39.70),

                firstTransfer.feature()
                        .geometry()
                        .coordinates()
                        .getFirst()
        );

        assertEquals(

                3,

                response.roadTemporalAssessment()
                        .transfers()
                        .size()
        );

        for (var transfer :
                response.roadTemporalAssessment().transfers()) {

            assertEquals(

                    com.charron.api.travel.domain
                            .TravelDurationEstimate.Source
                            .ROUTING_ESTIMATE,

                    transfer.estimate().source()
            );
        }

        assertEquals(

                "test-provider",

                firstTransfer.provenance().provider()
        );
    }

    @Test
    void resolvesOnlySelectedShipmentsAndEquipment() {

        service.assess(
                ORGANIZATION,
                request()
        );

        verify(geographicRepository).findPendingById(

                ORGANIZATION,

                FIRST_SHIPMENT
        );

        verify(geographicRepository).findPendingById(

                ORGANIZATION,

                SECOND_SHIPMENT
        );

        verify(shipmentRepository).findById(

                ORGANIZATION,

                FIRST_SHIPMENT
        );

        verify(shipmentRepository).findById(

                ORGANIZATION,

                SECOND_SHIPMENT
        );

        verify(equipmentRepository).findIdentityById(

                ORGANIZATION,

                EQUIPMENT_ID
        );

        verify(equipmentRepository)
                .findSpecificationsByEquipmentId(

                        ORGANIZATION,

                        EQUIPMENT_ID
                );

        verify(cargoSpaceRepository).findById(

                ORGANIZATION,

                SPACE_ID
        );

        verifyNoMoreInteractions(

                geographicRepository,

                shipmentRepository,

                equipmentRepository,

                cargoSpaceRepository
        );
    }

    @Test
    void assessmentDoesNotModifyOperationalRecords() {

        service.assess(
                ORGANIZATION,
                request()
        );

        verify(shipmentRepository, never())

                .insert(any(), any());

        verify(shipmentRepository, never())

                .update(any(), any(), any());

        verify(equipmentRepository, never())

                .insertIdentity(any(), any());

        verify(equipmentRepository, never())

                .saveSpecifications(any(), any(), any());

        verify(cargoSpaceRepository, never())

                .insert(

                        any(),

                        any(),

                        any(),

                        any(),

                        any()
                );
    }

    // ========================================================
    // Shipment demand revisions
    // ========================================================

    @Test
    void rejectsStaleReferenceShipmentRevision() {

        var stale = new TransportationEquipmentAssessmentService
                .Request(

                FIRST_SHIPMENT,

                FIRST_REVISION - 1L,

                SECOND_SHIPMENT,

                SECOND_REVISION,

                CONSOLIDATED,

                START,

                EQUIPMENT_ID,

                SPACE_ID
        );

        assertThrows(

                OptimisticLockingFailureException.class,

                () -> service.assess(

                        ORGANIZATION,

                        stale
                )
        );

        verifyNoInteractions(

                shipmentRepository,

                equipmentRepository,

                cargoSpaceRepository,

                cargoCatalogLookup
        );
    }

    @Test
    void rejectsStaleCandidateShipmentRevision() {

        var stale = new TransportationEquipmentAssessmentService
                .Request(

                FIRST_SHIPMENT,

                FIRST_REVISION,

                SECOND_SHIPMENT,

                SECOND_REVISION - 1L,

                CONSOLIDATED,

                START,

                EQUIPMENT_ID,

                SPACE_ID
        );

        assertThrows(

                OptimisticLockingFailureException.class,

                () -> service.assess(

                        ORGANIZATION,

                        stale
                )
        );

        verifyNoInteractions(

                shipmentRepository,

                equipmentRepository,

                cargoCatalogLookup
        );
    }

    @Test
    void rejectsShipmentChangedAfterGeographicRetrieval() {

        Shipment revised = shipment(

                secondSnapshot,

                SECOND_REVISION + 1L,

                ShipmentStatus.PENDING,

                secondShipment.cargo()
        );

        when(shipmentRepository.findById(

                ORGANIZATION,

                SECOND_SHIPMENT

        )).thenReturn(Optional.of(revised));

        assertThrows(

                OptimisticLockingFailureException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );

        verifyNoInteractions(

                equipmentRepository,

                cargoSpaceRepository,

                cargoCatalogLookup
        );
    }

    @Test
    void rejectsShipmentCancelledAfterGeographicRetrieval() {

        Shipment cancelled = shipment(

                secondSnapshot,

                SECOND_REVISION,

                ShipmentStatus.CANCELLED,

                secondShipment.cargo()
        );

        when(shipmentRepository.findById(

                ORGANIZATION,

                SECOND_SHIPMENT

        )).thenReturn(Optional.of(cancelled));

        assertThrows(

                OptimisticLockingFailureException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );

        verifyNoInteractions(
                equipmentRepository
        );
    }

    @Test
    void missingPendingShipmentPreventsAssessment() {

        when(geographicRepository.findPendingById(

                ORGANIZATION,

                SECOND_SHIPMENT

        )).thenReturn(Optional.empty());

        assertThrows(

                NoSuchElementException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );

        verifyNoInteractions(

                shipmentRepository,

                equipmentRepository,

                cargoCatalogLookup
        );
    }

    // ========================================================
    // Equipment ownership and cargo space validation
    // ========================================================

    @Test
    void missingOrganizationEquipmentPreventsAssessment() {

        when(equipmentRepository.findIdentityById(

                ORGANIZATION,

                EQUIPMENT_ID

        )).thenReturn(Optional.empty());

        assertThrows(

                NoSuchElementException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );

        verifyNoInteractions(

                cargoSpaceRepository,

                cargoCatalogLookup,

                geographicPolicyService
        );
    }

    @Test
    void rejectsCargoSpaceBelongingToDifferentEquipment() {

        when(cargoSpaceRepository.findById(

                ORGANIZATION,

                SPACE_ID

        )).thenReturn(Optional.of(

                new EquipmentCargoSpaceRepository
                        .EquipmentCargoSpace(

                        SPACE_ID,

                        UUID.randomUUID(),

                        "Different equipment space",

                        space
                )
        ));

        assertThrows(

                NoSuchElementException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );

        verifyNoInteractions(

                cargoCatalogLookup,

                geographicPolicyService,

                handlingRepository,

                travelRepository
        );
    }

    @Test
    void missingCargoSpacePreventsAssessment() {

        when(cargoSpaceRepository.findById(

                ORGANIZATION,

                SPACE_ID

        )).thenReturn(Optional.empty());

        assertThrows(

                NoSuchElementException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );

        verifyNoInteractions(
                cargoCatalogLookup
        );
    }

    @Test
    void missingEquipmentWeightSpecificationsRemainIndeterminate() {

        when(equipmentRepository
                .findSpecificationsByEquipmentId(

                        ORGANIZATION,

                        EQUIPMENT_ID

                )).thenReturn(Optional.empty());

        var assessment = service.assess(

                ORGANIZATION,

                request()

        ).assessment();

        assertEquals(

                INDETERMINATE,

                assessment.modeledCapacityStatus()
        );

        assertTrue(

                assessment.payloadAssessment()
                        .availablePayload()
                        .isEmpty()
        );

        assertEquals(

                LoadWeightFeasibility.Status.INDETERMINATE,

                assessment.payloadAssessment()
                        .status()
        );
    }

    // ========================================================
    // Cargo catalog retrieval
    // ========================================================

    @Test
    void resolvesSharedCatalogCargoOnlyOnce() {

        Shipment sharedCargoShipment = shipment(

                secondSnapshot,

                SECOND_REVISION,

                ShipmentStatus.PENDING,

                List.of(
                        new ShipmentCargo(

                                UUID.randomUUID(),

                                CARGO_A,

                                1
                        )
                )
        );

        when(shipmentRepository.findById(

                ORGANIZATION,

                SECOND_SHIPMENT

        )).thenReturn(Optional.of(sharedCargoShipment));

        var result = service.assess(

                ORGANIZATION,

                request()
        );

        verify(cargoCatalogLookup, times(1))

                .findById(

                        ORGANIZATION,

                        CARGO_A
                );

        verify(cargoCatalogLookup, never())

                .findById(

                        ORGANIZATION,

                        CARGO_B
                );

        assertEquals(

                BigInteger.valueOf(9_000_000L),

                result.assessment()

                        .payloadAssessment()

                        .peakTotalWeightGrams()

                        .orElseThrow()
        );
    }

    @Test
    void unresolvedCargoCatalogDefinitionRemainsIndeterminate() {

        when(cargoCatalogLookup.findById(

                ORGANIZATION,

                CARGO_B

        )).thenReturn(Optional.empty());

        var assessment = service.assess(

                ORGANIZATION,

                request()

        ).assessment();

        assertEquals(

                INDETERMINATE,

                assessment.modeledCapacityStatus()
        );

        assertEquals(

                BigInteger.valueOf(6_000_000L),

                assessment.payloadAssessment()
                        .peakKnownWeightGrams()
        );

        assertTrue(

                assessment.payloadAssessment()
                        .peakTotalWeightGrams()
                        .isEmpty()
        );
    }

    // ========================================================
    // Planning policy isolation and batching
    // ========================================================

    @Test
    void resolvesOrganizationPoliciesAndLocationProfilesOnce() {

        var result = service.assess(

                ORGANIZATION,

                request()
        );

        verify(geographicPolicyService, times(1))

                .get(ORGANIZATION);

        verify(travelRepository, times(1))

                .findByOrganizationId(ORGANIZATION);

        verify(handlingRepository, times(1))

                .findByScope(

                        ORGANIZATION,

                        Optional.empty()
                );

        verify(handlingRepository, times(1))

                .findLocationProfiles(

                        ORGANIZATION,

                        locationIds()
                );

        assertFalse(
                result.travelPolicy().isPersisted()
        );

        assertFalse(
                result.organizationHandlingProfile()
                        .isPersisted()
        );

        assertTrue(
                result.locationHandlingProfiles()
                        .isEmpty()
        );
    }

    @Test
    void rejectsHandlingProfileFromUnexpectedOrganization() {

        when(handlingRepository.findByScope(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(Optional.of(

                HandlingProfileSnapshot.unconfigured(

                        UUID.randomUUID(),

                        Optional.empty()
                )
        ));

        assertThrows(

                IllegalStateException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );
    }

    @Test
    void rejectsUnexpectedLocationHandlingProfile() {

        UUID unrelatedLocation =
                UUID.randomUUID();

        when(handlingRepository.findLocationProfiles(

                ORGANIZATION,

                locationIds()

        )).thenReturn(Map.of(

                unrelatedLocation,

                HandlingProfileSnapshot.unconfigured(

                        ORGANIZATION,

                        Optional.of(unrelatedLocation)
                )
        ));

        assertThrows(

                IllegalStateException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );
    }

    // ========================================================
    // Equipment assessment response contracts
    // ========================================================

    @ParameterizedTest
    @EnumSource(OrganizationRole.class)
    void exposesSuccessfulAssessmentToAllAuthorizedReadRoles(
            OrganizationRole role
    ) {

        var response = assessThroughController(role);

        assertAll(

                () -> assertEquals(
                        FIRST_SHIPMENT,
                        response.referenceShipment().shipmentId()
                ),

                () -> assertEquals(
                        SECOND_SHIPMENT,
                        response.candidateShipment().shipmentId()
                ),

                () -> assertEquals(
                        FIRST_REVISION,
                        response.referenceShipment().demandRevision()
                ),

                () -> assertEquals(
                        SECOND_REVISION,
                        response.candidateShipment().demandRevision()
                ),

                () -> assertEquals(
                        CONSOLIDATED,
                        response.sequence()
                ),

                () -> assertEquals(
                        START,
                        response.initialArrivalAt()
                ),

                () -> assertEquals(
                        SATISFIES_MODELED_CONSTRAINTS,
                        response.modeledCapacityStatus()
                ),

                () -> assertEquals(
                        ShipmentSequenceHandlingResolver
                                .CargoScope.PLANNED_SHIPMENTS_ONLY,
                        response.cargoScope()
                ),

                () -> assertEquals(
                        EQUIPMENT_ID,
                        response.equipment().equipmentId()
                ),

                () -> assertEquals(
                        SPACE_ID,
                        response.equipment().cargoSpace().cargoSpaceId()
                ),

                () -> assertEquals(
                        "BASELINE_EQUIPMENT",
                        response.equipment().capacityBasis().name()
                ),

                () -> assertEquals(
                        "12000000",
                        response.equipment().availablePayloadGrams()
                ),

                () -> assertEquals(
                        "11000000",
                        response.payload().peakTotalWeightGrams()
                ),

                () -> assertEquals(
                        "1000000",
                        response.payload().minimumRemainingPayloadGrams()
                ),

                () -> assertEquals(
                        LoadWeightFeasibility.Status.FEASIBLE,
                        response.payload().status()
                ),

                () -> assertEquals(
                        ShipmentSequenceSpatialAssessment.Status.FITS,
                        response.spatialStatus()
                ),

                () -> assertTrue(
                        response.payload().overloadedStops().isEmpty()
                ),

                () -> assertEquals(
                        4,
                        response.stops().size()
                ),

                () -> assertEquals(
                        4,
                        response.locationHandlingProfileRevisions().size()
                ),

                () -> assertTrue(
                        response.locationHandlingProfileRevisions()
                                .values()
                                .stream()
                                .allMatch(revision -> revision == 0L)
                )
        );
    }

    @Test
    void preservesCargoStateAndPlacementEvidenceAtEveryStop() {

        var response = equipmentResponse();

        assertEquals(

                "0",

                response.initialCargoState().knownCargoQuantity()
        );

        assertTrue(
                response.initialCargoState()
                        .shipmentsAboard()
                        .isEmpty()
        );

        assertEquals(

                List.of(
                        "FIRST_PICKUP",
                        "SECOND_PICKUP",
                        "FIRST_DELIVERY",
                        "SECOND_DELIVERY"
                ),

                response.stops()
                        .stream()
                        .map(
                                TransportationEquipmentAssessmentResponse
                                        .StopResponse::stopReference
                        )
                        .toList()
        );

        assertEquals(

                List.of(
                        "6000000",
                        "11000000",
                        "5000000",
                        "0"
                ),

                response.stops()
                        .stream()
                        .map(stop ->
                                stop.cargoAfter()
                                        .payload()
                                        .totalWeightGrams()
                        )
                        .toList()
        );

        List<Integer> expectedPlacementCounts =
                List.of(2, 3, 1, 0);

        List<String> expectedQuantities =
                List.of("2", "3", "1", "0");

        for (int index = 0; index < 4; index++) {

            var cargo =
                    response.stops()
                            .get(index)
                            .cargoAfter();

            assertTrue(
                    cargo.completeCargoComposition()
            );

            assertTrue(
                    cargo.payload().completeWeightInformation()
            );

            assertTrue(
                    cargo.spatial().completeCargoDimensions()
            );

            assertEquals(

                    expectedQuantities.get(index),

                    cargo.knownCargoQuantity()
            );

            assertEquals(

                    expectedPlacementCounts.get(index).intValue(),

                    cargo.spatial().placements().size()
            );

            for (var placement : cargo.spatial().placements()) {

                assertEquals(
                        SPACE_ID,
                        placement.cargoSpaceId()
                );

                assertTrue(

                        cargo.cargoLines()
                                .stream()
                                .anyMatch(line ->

                                        line.shipmentCargoId().equals(
                                                placement.shipmentCargoId()
                                        )

                                                && line.cargoId().equals(
                                                        placement.cargoId()
                                                )
                                )
                );
            }
        }

        var consolidatedLoad =
                response.stops().get(1).cargoAfter();

        assertEquals(

                Set.of(FIRST_SHIPMENT, SECOND_SHIPMENT),

                consolidatedLoad.shipmentsAboard()
        );

        assertEquals(

                "3000000000",

                consolidatedLoad.spatial().knownCargoVolumeCubicMm()
        );

        assertEquals(

                "3000000000",

                consolidatedLoad.spatial().availableVolumeCubicMm()
        );

        assertTrue(

                response.stops()
                        .getLast()
                        .cargoAfter()
                        .shipmentsAboard()
                        .isEmpty()
        );
    }

    @Test
    void preservesTransitionEvidenceAndConservativeAssumptions() {

        var response = equipmentResponse();

        var initialPickup =
                response.stops().getFirst().transition();

        assertEquals(

                ShipmentSequenceLoadingTransitionAssessment
                        .Status.NO_RETAINED_CARGO,

                initialPickup.status()
        );

        assertEquals(

                ShipmentSequenceHandlingResolver
                        .Applicability.NOT_REQUIRED,

                initialPickup.reconfigurationAssumption()
        );

        var secondPickup =
                response.stops().get(1).transition();

        assertEquals(

                Set.of(FIRST_SHIPMENT),

                secondPickup.retainedShipmentIds()
        );

        assertNotNull(secondPickup.changedRetainedPositions());

        assertNotNull(secondPickup.unchangedRetainedPositions());

        assertEquals(

                2L,

                secondPickup.changedRetainedPositions()
                        + secondPickup.unchangedRetainedPositions()
        );

        assertEquals(

                ShipmentSequenceHandlingResolver
                        .Applicability.REQUIRED,

                secondPickup.reconfigurationAssumption()
        );

        var firstDelivery =
                response.stops().get(2).transition();

        assertEquals(

                Set.of(SECOND_SHIPMENT),

                firstDelivery.retainedShipmentIds()
        );

        assertEquals(

                1L,

                firstDelivery.changedRetainedPositions()
                        + firstDelivery.unchangedRetainedPositions()
        );

        assertEquals(

                ShipmentSequenceHandlingResolver
                        .Applicability.REQUIRED,

                firstDelivery.reconfigurationAssumption()
        );

        assertEquals(

                ShipmentSequenceLoadingTransitionAssessment
                        .Status.NO_RETAINED_CARGO,

                response.stops()
                        .getLast()
                        .transition()
                        .status()
        );
    }

    @Test
    void preservesPreliminaryAndEquipmentSpecificSchedules() {

        var response = equipmentResponse();

        var preliminary =
                response.preliminaryAssessment();

        var equipmentSpecific =
                response.equipmentAssessment();

        assertEquals(
                CONSOLIDATED,
                preliminary.sequence()
        );

        assertEquals(
                CONSOLIDATED,
                equipmentSpecific.sequence()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                preliminary.temporalStatus()
        );

        assertEquals(

                TemporalPlanningRangeAssessment
                        .Status.ROBUSTLY_FEASIBLE,

                equipmentSpecific.temporalStatus()
        );

        assertNotNull(preliminary.schedule());

        assertNotNull(equipmentSpecific.schedule());

        for (var assessment : List.of(
                preliminary,
                equipmentSpecific
        )) {

            assertEquals(4, assessment.stops().size());

            assertEquals(3, assessment.transfers().size());

            assertEquals(

                    START,

                    assessment.schedule()
                            .minimumDurationScenario()
                            .initialArrivalAt()
            );

            assertEquals(

                    START,

                    assessment.schedule()
                            .maximumDurationScenario()
                            .initialArrivalAt()
            );

            assertFalse(

                    assessment.schedule()
                            .maximumDurationScenario()
                            .finalCompletionAt()
                            .isBefore(

                                    assessment.schedule()
                                            .minimumDurationScenario()
                                            .finalCompletionAt()
                            )
            );
        }
    }

    @Test
    void serializesExactCanonicalMeasurements() throws Exception {

        var response = equipmentResponse();

        var mapper = new ObjectMapper();

        var json = mapper.readTree(

                mapper.writeValueAsString(response)
        );

        var equipment = json.path("equipment");

        assertTrue(

                equipment.path("availablePayloadGrams")
                        .isTextual()
        );

        assertEquals(

                "12000000",

                equipment.path("availablePayloadGrams")
                        .asText()
        );

        var payload = json.path("payload");

        assertTrue(
                payload.path("peakTotalWeightGrams").isTextual()
        );

        assertEquals(

                "11000000",

                payload.path("peakTotalWeightGrams").asText()
        );

        var consolidatedSpatial = json.path("stops")
                .get(1)
                .path("cargoAfter")
                .path("spatial");

        assertTrue(

                consolidatedSpatial
                        .path("knownCargoVolumeCubicMm")
                        .isTextual()
        );

        assertEquals(

                "3000000000",

                consolidatedSpatial
                        .path("knownCargoVolumeCubicMm")
                        .asText()
        );

        assertEquals(

                3,

                consolidatedSpatial.path("placements").size()
        );

        for (var placement : consolidatedSpatial.path("placements")) {

            assertTrue(placement.path("xMm").isTextual());

            assertTrue(placement.path("yMm").isTextual());

            assertTrue(placement.path("zMm").isTextual());
        }

        assertEquals(

                4,

                json.path("equipmentAssessment")
                        .path("schedule")
                        .path("maximumDurationScenario")
                        .path("stops")
                        .size()
        );
    }

    @Test
    void preservesOverCapacityWeightsBeyondJavaScriptSafeIntegerRange()
            throws Exception {

        when(cargoCatalogLookup.findById(

                ORGANIZATION,

                CARGO_A

        )).thenReturn(Optional.of(

                cargoDetails(

                        CARGO_A,

                        5_000_000_000_000_000L
                )
        ));

        var response = equipmentResponse();

        assertEquals(

                EXCEEDS_MODELED_CONSTRAINTS,

                response.modeledCapacityStatus()
        );

        assertEquals(

                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,

                response.payload().status()
        );

        assertEquals(

                "10000000005000000",

                response.payload().peakTotalWeightGrams()
        );

        assertNull(
                response.payload().minimumRemainingPayloadGrams()
        );

        assertTrue(

                response.payload()
                        .overloadedStops()
                        .contains("SECOND_PICKUP")
        );

        var mapper = new ObjectMapper();

        var json = mapper.readTree(
                mapper.writeValueAsString(response)
        );

        var peak = json.path("payload")
                .path("peakTotalWeightGrams");

        assertTrue(peak.isTextual());

        assertEquals(
                "10000000005000000",
                peak.asText()
        );
    }

    @Test
    void unknownCargoRemainsIndeterminateAndSerializesNullMeasurements()
            throws Exception {

        when(cargoCatalogLookup.findById(

                ORGANIZATION,

                CARGO_B

        )).thenReturn(Optional.empty());

        var response = equipmentResponse();

        assertEquals(

                INDETERMINATE,

                response.modeledCapacityStatus()
        );

        assertEquals(

                LoadWeightFeasibility.Status.INDETERMINATE,

                response.payload().status()
        );

        assertEquals(

                "6000000",

                response.payload().peakKnownWeightGrams()
        );

        assertNull(
                response.payload().peakTotalWeightGrams()
        );

        var cargo =
                response.stops().get(1).cargoAfter();

        assertTrue(cargo.completeCargoComposition());

        assertFalse(
                cargo.payload().completeWeightInformation()
        );

        assertFalse(
                cargo.spatial().completeCargoDimensions()
        );

        assertEquals(

                ShipmentSequenceSpatialAssessment.Reason
                        .CARGO_DIMENSIONS_UNKNOWN,

                cargo.spatial().reason()
        );

        UUID unknownCargoLine =
                secondShipment.cargo().getFirst().id();

        assertEquals(

                List.of(unknownCargoLine),

                cargo.payload().cargoLinesWithoutWeight()
        );

        assertEquals(

                List.of(unknownCargoLine),

                cargo.spatial().cargoLinesWithoutDimensions()
        );

        assertTrue(
                cargo.spatial().placements().isEmpty()
        );

        var mapper = new ObjectMapper();

        var json = mapper.readTree(
                mapper.writeValueAsString(response)
        );

        assertTrue(

                json.path("payload")
                        .path("peakTotalWeightGrams")
                        .isNull()
        );

        assertTrue(

                json.path("stops")
                        .get(1)
                        .path("cargoAfter")
                        .path("payload")
                        .path("totalWeightGrams")
                        .isNull()
        );
    }

    // ========================================================
    // Response assessment helpers
    // ========================================================

    private TransportationEquipmentAssessmentResponse
    equipmentResponse() {

        return TransportationEquipmentAssessmentResponse.from(

                service.assess(

                        ORGANIZATION,

                        request()
                )
        );
    }

    private TransportationEquipmentAssessmentResponse
    assessThroughController(OrganizationRole role) {

        UUID userId = UUID.randomUUID();

        CharronPrincipal principal = () -> userId;

        TenantContextHolder.establish(

                new TenantContext(

                        userId,

                        ORGANIZATION,

                        UUID.randomUUID(),

                        role,

                        OrganizationAuthorizationService
                                .permissionsForRole(role)
                )
        );

        try {

            var controller =
                    new TransportationEquipmentAssessmentController(

                            service,

                            new OperationalAuthorizationService()
                    );

            return controller.assess(

                    ORGANIZATION,

                    null,

                    FIRST_SHIPMENT,

                    principal,

                    FIRST_REVISION,

                    SECOND_SHIPMENT,

                    SECOND_REVISION,

                    CONSOLIDATED,

                    START,

                    EQUIPMENT_ID,

                    SPACE_ID
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // Fixture configuration
    // ========================================================

    private void configureShipments() {

        firstSnapshot = snapshot(

                FIRST_SHIPMENT,

                "SHIPMENT-A",

                FIRST_REVISION,

                39.70,

                39.72
        );

        secondSnapshot = snapshot(

                SECOND_SHIPMENT,

                "SHIPMENT-B",

                SECOND_REVISION,

                39.71,

                39.73
        );

        firstShipment = shipment(

                firstSnapshot,

                FIRST_REVISION,

                ShipmentStatus.PENDING,

                List.of(
                        new ShipmentCargo(

                                UUID.randomUUID(),

                                CARGO_A,

                                2
                        )
                )
        );

        secondShipment = shipment(

                secondSnapshot,

                SECOND_REVISION,

                ShipmentStatus.PENDING,

                List.of(
                        new ShipmentCargo(

                                UUID.randomUUID(),

                                CARGO_B,

                                1
                        )
                )
        );

        when(geographicRepository.findPendingById(

                ORGANIZATION,

                FIRST_SHIPMENT

        )).thenReturn(Optional.of(firstSnapshot));

        when(geographicRepository.findPendingById(

                ORGANIZATION,

                SECOND_SHIPMENT

        )).thenReturn(Optional.of(secondSnapshot));

        when(shipmentRepository.findById(

                ORGANIZATION,

                FIRST_SHIPMENT

        )).thenReturn(Optional.of(firstShipment));

        when(shipmentRepository.findById(

                ORGANIZATION,

                SECOND_SHIPMENT

        )).thenReturn(Optional.of(secondShipment));
    }

    private void configureEquipment() {

        // Equipment category does not affect these
        // baseline payload and cargo-space tests.

        equipment = new Equipment(

                EQUIPMENT_ID,

                "Planning Equipment",

                EquipmentCategory.values()[0],

                null
        );

        WeightSpecifications weights =
                mock(WeightSpecifications.class);

        when(weights.emptyWeight())

                .thenReturn(
                        new Weight(3_000_000L)
                );

        when(weights.grossWeightRating())

                .thenReturn(
                        new Weight(15_000_000L)
                );

        when(weights.ratedPayloadCapacity())

                .thenReturn(
                        new Weight(12_000_000L)
                );

        when(equipmentRepository.findIdentityById(

                ORGANIZATION,

                EQUIPMENT_ID

        )).thenReturn(Optional.of(equipment));

        when(equipmentRepository
                .findSpecificationsByEquipmentId(

                        ORGANIZATION,

                        EQUIPMENT_ID

                )).thenReturn(Optional.of(

                new EquipmentSpecifications(

                        null,

                        weights
                )
        ));

        space = new CargoSpaceSpecifications(

                CargoSpaceType.ENCLOSED,

                3000,

                1000,

                1000L
        );

        when(cargoSpaceRepository.findById(

                ORGANIZATION,

                SPACE_ID

        )).thenReturn(Optional.of(

                new EquipmentCargoSpaceRepository
                        .EquipmentCargoSpace(

                        SPACE_ID,

                        EQUIPMENT_ID,

                        "Main Cargo Space",

                        space
                )
        ));
    }

    private void configureCargo() {

        when(cargoCatalogLookup.findById(

                ORGANIZATION,

                CARGO_A

        )).thenReturn(Optional.of(

                cargoDetails(
                        CARGO_A,
                        3_000_000L
                )
        ));

        when(cargoCatalogLookup.findById(

                ORGANIZATION,

                CARGO_B

        )).thenReturn(Optional.of(

                cargoDetails(
                        CARGO_B,
                        5_000_000L
                )
        ));
    }

    private void configurePolicies() {

        when(geographicPolicyService.get(ORGANIZATION))

                .thenReturn(

                        GeographicCompatibilityPolicySnapshot
                                .unconfigured(ORGANIZATION)
                );

        when(travelRepository.findByOrganizationId(

                ORGANIZATION

        )).thenReturn(Optional.empty());

        when(handlingRepository.findByScope(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(Optional.empty());

        when(handlingRepository.findLocationProfiles(

                ORGANIZATION,

                locationIds()

        )).thenReturn(Map.of());
    }

    // ========================================================
    // Fixture construction
    // ========================================================

    private static TransportationEquipmentAssessmentService
            .Request request() {

        return new TransportationEquipmentAssessmentService
                .Request(

                FIRST_SHIPMENT,

                FIRST_REVISION,

                SECOND_SHIPMENT,

                SECOND_REVISION,

                CONSOLIDATED,

                START,

                EQUIPMENT_ID,

                SPACE_ID
        );
    }

    private Set<UUID> locationIds() {

        return Set.of(

                firstSnapshot.origin().locationId(),

                firstSnapshot.destination().locationId(),

                secondSnapshot.origin().locationId(),

                secondSnapshot.destination().locationId()
        );
    }

    private static LoadingCargoCatalogLookup.CargoDetails
    cargoDetails(

            UUID cargoId,

            Long weightGrams

    ) {

        return new LoadingCargoCatalogLookup.CargoDetails(

                cargoId,

                "Test cargo",

                1000L,

                1000L,

                1000L,

                weightGrams,

                CargoPackagingType.UNKNOWN,

                null,

                null,

                false,

                null,

                true,

                CargoOrientationPolicy.FIXED_UPRIGHT
        );
    }

    private static PendingShipmentGeographicSnapshot snapshot(

            UUID shipmentId,

            String reference,

            long demandRevision,

            double originLatitude,

            double destinationLatitude

    ) {

        return new PendingShipmentGeographicSnapshot(

                ORGANIZATION,

                shipmentId,

                reference,

                demandRevision,

                endpoint(originLatitude),

                endpoint(destinationLatitude),

                START,

                START,

                START.plus(Duration.ofHours(8))
        );
    }

    private static PendingShipmentGeographicSnapshot.Endpoint
    endpoint(double latitude) {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        latitude,
                        -104.90
                ),

                START
        );
    }

    private static Shipment shipment(

            PendingShipmentGeographicSnapshot snapshot,

            long revision,

            ShipmentStatus status,

            List<ShipmentCargo> cargo

    ) {

        return new Shipment(

                snapshot.shipmentId(),

                snapshot.organizationId(),

                snapshot.reference(),

                snapshot.origin().locationId(),

                snapshot.destination().locationId(),

                snapshot.availableForPickupAt(),

                snapshot.deliveryWindowStart(),

                snapshot.deliveryWindowEnd(),

                status,

                revision,

                cargo,

                START,

                START
        );
    }
}