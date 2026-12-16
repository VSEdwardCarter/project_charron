package com.charron.api.loading.application;

import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.loading.domain.LoadingPlan;
import com.charron.api.loading.domain.LoadWeightFeasibility;
import com.charron.api.common.measurement.Weight;
import java.math.BigInteger;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.loading.domain.LoadingPlanCargo;
import com.charron.api.loading.web.LoadingPreviewRequest;
import com.charron.api.loading.web.LoadingPreviewResponse;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LoadingPlanArrangementGenerationServiceTest {

    private LoadingPlanService loadingPlanService;
    private LoadingPlanCargoRepository cargoRepository;
    private LoadingCargoCatalogLookup catalogLookup;
    private LoadingPreviewService previewService;
    private LoadingPlanArrangementService arrangementService;

    private LoadingMovementLock movementLock;
    private LoadingPlanEligibilityChecker eligibilityChecker;
    private LoadingEquipmentPayloadService payloadService;
    private EquipmentCargoSpaceRepository cargoSpaceRepository;

    private final CargoSpaceSpecifications specifications =
            new CargoSpaceSpecifications(
                    CargoSpaceType.ENCLOSED,
                    16000L,
                    2500L,
                    2700L
            );

    private LoadingPlanArrangementGenerationService service;

    private final JsonMapper objectMapper = JsonMapper.builder().build();

    private UUID organizationId;
    private UUID planId;
    private UUID cargoSpaceId;
    private UUID cargoId;

    @BeforeEach
    void setUp() {

        loadingPlanService = mock(LoadingPlanService.class);
        cargoRepository = mock(LoadingPlanCargoRepository.class);
        catalogLookup = mock(LoadingCargoCatalogLookup.class);
        previewService = mock(LoadingPreviewService.class);
        arrangementService = mock(LoadingPlanArrangementService.class);

        movementLock = mock(LoadingMovementLock.class);

        eligibilityChecker = mock(
                LoadingPlanEligibilityChecker.class
        );

        payloadService = mock(
                LoadingEquipmentPayloadService.class
        );

        cargoSpaceRepository = mock(
                EquipmentCargoSpaceRepository.class
        );

        service = new LoadingPlanArrangementGenerationService(
                loadingPlanService,
                cargoRepository,
                catalogLookup,
                previewService,
                arrangementService,
                movementLock,
                eligibilityChecker,
                payloadService,
                cargoSpaceRepository
        );

        organizationId = UUID.randomUUID();
        cargoSpaceId = UUID.randomUUID();
        cargoId = UUID.randomUUID();

        LoadingPlan plan = LoadingPlan.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                cargoSpaceId
        );

        planId = plan.id();

        when(cargoSpaceRepository.findById(
                organizationId,
                cargoSpaceId
        )).thenReturn(Optional.of(
                new EquipmentCargoSpaceRepository.EquipmentCargoSpace(
                        cargoSpaceId,
                        plan.equipmentId(),
                        "Test Trailer Space",
                        specifications
                )
        ));

        when(payloadService.evaluateMovementEquipment(
                organizationId,
                plan.movementId(),
                plan.equipmentId()
        )).thenReturn(
                LoadWeightFeasibility.evaluateAggregate(
                        BigInteger.valueOf(1_500_000L),
                        0,
                        new Weight(10_000_000L)
                )
        );

        when(movementLock.acquire(
                organizationId,
                plan.movementId()
        )).thenReturn(true);

        when(eligibilityChecker.equipmentAssignedToMovement(
                organizationId,
                plan.movementId(),
                plan.equipmentId()
        )).thenReturn(true);

        when(loadingPlanService.getById(organizationId, planId))
                .thenReturn(plan);

        when(cargoRepository.findByLoadingPlanId(
                organizationId, planId
        )).thenReturn(List.of(
                LoadingPlanCargo.create(planId, cargoId, 3)
        ));

        when(catalogLookup.findById(
                organizationId, cargoId
        )).thenReturn(Optional.of(
                new LoadingCargoCatalogLookup.CargoDetails(
                        cargoId,
                        "Test Pallet",
                        1200L,
                        1000L,
                        1500L,
                        500000L,
                        CargoPackagingType.PALLETIZED,
                        false,
                        true,
                        true,
                        750000L,
                        false,
                        CargoOrientationPolicy.ROTATABLE_UPRIGHT
                )
        ));

        when(previewService.previewResolved(any(), eq(specifications)))
                .thenAnswer(invocation -> {

                    LoadingPreviewRequest request =
                            invocation.getArgument(0);

                    return new LoadingPreviewResponse(
                            request.cargoSpaceId(),
                            "VALID",
                            "Cargo placed successfully",
                            List.of()
                    );
                });

        when(arrangementService.saveGenerated(
                eq(organizationId),
                eq(planId),
                any(LoadingPreviewRequest.class),
                any(LoadingPreviewResponse.class)
        )).thenAnswer(invocation -> {

            LoadingPreviewRequest request =
                    invocation.getArgument(2);

            LoadingPreviewResponse preview =
                    invocation.getArgument(3);

            String requestJson =
                    objectMapper.writeValueAsString(request);

            String previewJson =
                    objectMapper.writeValueAsString(preview);

            return LoadingPlanArrangement.create(
                    planId,
                    requestJson,
                    previewJson,
                    preview.status()
            );
        });
    }

    @Test
    void acquiresMovementLockBeforeReadingCargoAssignments() {

        service.generateAndSave(
                organizationId,
                planId
        );

        var order = inOrder(
                movementLock,
                eligibilityChecker,
                cargoRepository,
                previewService,
                arrangementService
        );

        order.verify(movementLock).acquire(
                eq(organizationId),
                any(UUID.class)
        );

        order.verify(eligibilityChecker)
                .equipmentAssignedToMovement(
                        eq(organizationId),
                        any(UUID.class),
                        any(UUID.class)
                );

        order.verify(cargoRepository)
                .findByLoadingPlanId(
                        organizationId,
                        planId
                );

        order.verify(previewService).previewResolved(any(), eq(specifications));

        order.verify(arrangementService).saveGenerated(
                eq(organizationId),
                eq(planId),
                any(LoadingPreviewRequest.class),
                any(LoadingPreviewResponse.class)
        );
    }

    @Test
    void rejectsGenerationWhenMovementLockCannotBeAcquired() {

        when(movementLock.acquire(
                eq(organizationId),
                any(UUID.class)
        )).thenReturn(false);

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.generateAndSave(
                        organizationId,
                        planId
                )
        );

        verifyNoInteractions(
                eligibilityChecker,
                cargoRepository,
                catalogLookup,
                previewService,
                arrangementService
        );
    }

    @Test
    void rejectsGenerationWhenEquipmentIsNoLongerAssigned() {

        when(eligibilityChecker.equipmentAssignedToMovement(
                eq(organizationId),
                any(UUID.class),
                any(UUID.class)
        )).thenReturn(false);

        assertThrows(
                LoadingPlanConflictException.class,
                () -> service.generateAndSave(
                        organizationId,
                        planId
                )
        );

        verifyNoInteractions(
                cargoRepository,
                catalogLookup,
                previewService,
                arrangementService
        );
    }

    private void stubPayload(
            long knownWeightGrams,
            long unknownWeightLines,
            Weight capacity
    ) {

        when(payloadService.evaluateMovementEquipment(
                eq(organizationId),
                any(UUID.class),
                any(UUID.class)
        )).thenReturn(
                LoadWeightFeasibility.evaluateAggregate(
                        BigInteger.valueOf(knownWeightGrams),
                        unknownWeightLines,
                        capacity
                )
        );
    }

    @Test
    void combinesValidSpatialAndPayloadResults() {

        var arrangement = service.generateAndSave(
                organizationId,
                planId
        );

        JsonNode preview = objectMapper.readTree(
                arrangement.previewSnapshot()
        );

        assertEquals(
                "VALID",
                arrangement.status()
        );

        assertEquals(
                "VALID",
                preview.path("spatialStatus").asText()
        );

        JsonNode payload = preview.path("payloadFeasibility");

        assertEquals(
                "FEASIBLE",
                payload.path("status").asText()
        );

        assertEquals(
                "1500000",
                payload.path("knownWeightGrams").asText()
        );

        assertEquals(
                "1500000",
                payload.path("totalWeightGrams").asText()
        );

        assertEquals(
                10_000_000L,
                payload.path("availablePayloadGrams").asLong()
        );

        assertEquals(
                8_500_000L,
                payload.path("remainingPayloadGrams").asLong()
        );

        assertEquals(
                "BASELINE_EQUIPMENT",
                payload.path("capacityBasis").asText()
        );
    }

    @Test
    void rejectsKnownOverloadBeforeSpatialGeneration() {

        stubPayload(
                11_000_000L,
                0,
                new Weight(10_000_000L)
        );

        var arrangement = service.generateAndSave(
                organizationId,
                planId
        );

        JsonNode preview = objectMapper.readTree(
                arrangement.previewSnapshot()
        );

        assertEquals("INVALID", arrangement.status());

        assertEquals(
                "NOT_EVALUATED",
                preview.path("spatialStatus").asText()
        );

        assertEquals(
                "EXCEEDS_CAPACITY",
                preview.path("payloadFeasibility")
                        .path("status").asText()
        );

        assertTrue(
                preview.path("placements").isEmpty()
        );

        verifyNoInteractions(previewService);
    }

    @Test
    void rejectsKnownOverloadEvenWithUnknownCargoWeights() {

        stubPayload(
                11_000_000L,
                2,
                new Weight(10_000_000L)
        );

        var arrangement = service.generateAndSave(
                organizationId,
                planId
        );

        JsonNode payload = objectMapper.readTree(
                arrangement.previewSnapshot()
        ).path("payloadFeasibility");

        assertEquals("INVALID", arrangement.status());

        assertEquals(
                "EXCEEDS_CAPACITY",
                payload.path("status").asText()
        );

        assertEquals(
                2L,
                payload.path("unknownWeightLines").asLong()
        );

        assertTrue(
                payload.path("totalWeightGrams").isNull()
        );

        verifyNoInteractions(previewService);
    }

    @Test
    void preservesSpatialPlacementWhenPayloadIsIndeterminate() {

        stubPayload(
                8_000_000L,
                2,
                new Weight(10_000_000L)
        );

        var placement =
                new LoadingPreviewResponse.CargoPlacementResponse(
                        UUID.randomUUID(),
                        cargoId,
                        cargoSpaceId,
                        0,
                        0,
                        0,
                        0,
                        "ORIGINAL",
                        1200,
                        1000,
                        1500,
                        "Test Pallet"
                );

        when(previewService.previewResolved(any(), eq(specifications))).thenReturn(
                new LoadingPreviewResponse(
                        cargoSpaceId,
                        "VALID",
                        "Cargo placed successfully",
                        List.of(placement)
                )
        );

        var arrangement = service.generateAndSave(
                organizationId,
                planId
        );

        JsonNode preview = objectMapper.readTree(
                arrangement.previewSnapshot()
        );

        assertEquals(
                "INDETERMINATE",
                arrangement.status()
        );

        assertEquals(
                "VALID",
                preview.path("spatialStatus").asText()
        );

        assertEquals(
                "INDETERMINATE",
                preview.path("payloadFeasibility")
                        .path("status").asText()
        );

        assertEquals(
                1,
                preview.path("placements").size()
        );

        assertEquals(
                cargoId.toString(),
                preview.path("placements")
                        .get(0)
                        .path("cargoId").asText()
        );

        verify(previewService).previewResolved(any(), eq(specifications));
    }

    @Test
    void reportsIndeterminateWhenEquipmentCapacityUnknown() {

        stubPayload(
                1_500_000L,
                0,
                null
        );

        var arrangement = service.generateAndSave(
                organizationId,
                planId
        );

        JsonNode preview = objectMapper.readTree(
                arrangement.previewSnapshot()
        );

        assertEquals(
                "INDETERMINATE",
                arrangement.status()
        );

        assertEquals(
                "VALID",
                preview.path("spatialStatus").asText()
        );

        assertTrue(
                preview.path("payloadFeasibility")
                        .path("availablePayloadGrams").isNull()
        );
    }

    @Test
    void preservesSpatialFailureWhenPayloadIsIndeterminate() {

        stubPayload(
                1_500_000L,
                1,
                new Weight(10_000_000L)
        );

        when(previewService.previewResolved(any(), eq(specifications))).thenReturn(
                new LoadingPreviewResponse(
                        cargoSpaceId,
                        "INVALID",
                        "Cargo placement failed validation",
                        List.of()
                )
        );

        var arrangement = service.generateAndSave(
                organizationId,
                planId
        );

        JsonNode preview = objectMapper.readTree(
                arrangement.previewSnapshot()
        );

        assertEquals("INVALID", arrangement.status());

        assertEquals(
                "INVALID",
                preview.path("spatialStatus").asText()
        );

        assertEquals(
                "INDETERMINATE",
                preview.path("payloadFeasibility")
                        .path("status").asText()
        );
    }

    @Test
    void evaluatesPayloadUnderMovementLockBeforeSpatialGeneration() {

        service.generateAndSave(
                organizationId,
                planId
        );

        var plan = loadingPlanService.getById(
                organizationId,
                planId
        );

        var order = inOrder(
                movementLock,
                eligibilityChecker,
                payloadService,
                previewService,
                arrangementService
        );

        order.verify(movementLock).acquire(
                organizationId,
                plan.movementId()
        );

        order.verify(eligibilityChecker)
                .equipmentAssignedToMovement(
                        organizationId,
                        plan.movementId(),
                        plan.equipmentId()
                );

        order.verify(payloadService)
                .evaluateMovementEquipment(
                        organizationId,
                        plan.movementId(),
                        plan.equipmentId()
                );

        order.verify(previewService).previewResolved(any(), eq(specifications));

        order.verify(arrangementService).saveGenerated(
                eq(organizationId),
                eq(planId),
                any(LoadingPreviewRequest.class),
                any(LoadingPreviewResponse.class)
        );
    }

    @Test
    void persistsAuthoritativeCargoSpaceGeometry() {

        var arrangement = service.generateAndSave(
                organizationId,
                planId
        );

        JsonNode geometry = objectMapper.readTree(
                arrangement.requestSnapshot()
        ).path("cargoSpaceSpecifications");

        assertTrue(geometry.isObject());

        assertEquals(
                "ENCLOSED",
                geometry.path("type").asText()
        );

        assertEquals(
                16000L,
                geometry.path("usableLengthMm").asLong()
        );

        assertEquals(
                2500L,
                geometry.path("usableWidthMm").asLong()
        );

        assertEquals(
                2700L,
                geometry.path("usableHeightMm").asLong()
        );
    }

    @Test
    void resolvesCargoSpaceOnceAndUsesIdenticalGeometry() {

        service.generateAndSave(
                organizationId,
                planId
        );

        ArgumentCaptor<LoadingPreviewRequest> captor =
                ArgumentCaptor.forClass(
                        LoadingPreviewRequest.class
                );

        verify(cargoSpaceRepository, times(1)).findById(
                organizationId,
                cargoSpaceId
        );

        verify(previewService).previewResolved(
                captor.capture(),
                same(specifications)
        );

        assertSame(
                specifications,
                captor.getValue().cargoSpaceSpecifications()
        );
    }

    @Test
    void rejectsGenerationWhenCargoSpaceIsMissing() {

        when(cargoSpaceRepository.findById(
                organizationId,
                cargoSpaceId
        )).thenReturn(Optional.empty());

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.generateAndSave(
                        organizationId,
                        planId
                )
        );

        verifyNoInteractions(
                catalogLookup,
                payloadService,
                previewService,
                arrangementService
        );
    }

    @Test
    void rejectsCargoSpaceBelongingToDifferentEquipment() {

        when(cargoSpaceRepository.findById(
                organizationId,
                cargoSpaceId
        )).thenReturn(Optional.of(
                new EquipmentCargoSpaceRepository.EquipmentCargoSpace(
                        cargoSpaceId,
                        UUID.randomUUID(),
                        "Unrelated Equipment Space",
                        specifications
                )
        ));

        assertThrows(
                LoadingPlanConflictException.class,
                () -> service.generateAndSave(
                        organizationId,
                        planId
                )
        );

        verifyNoInteractions(
                catalogLookup,
                payloadService,
                previewService,
                arrangementService
        );
    }

    @Test
    void preservesUndefinedOpenDeckHeightInSnapshot() {

        var plan = loadingPlanService.getById(
                organizationId,
                planId
        );

        var openDeck = new CargoSpaceSpecifications(
                CargoSpaceType.OPEN_DECK,
                16000L,
                2500L,
                null
        );

        when(cargoSpaceRepository.findById(
                organizationId,
                cargoSpaceId
        )).thenReturn(Optional.of(
                new EquipmentCargoSpaceRepository.EquipmentCargoSpace(
                        cargoSpaceId,
                        plan.equipmentId(),
                        "Open Deck",
                        openDeck
                )
        ));

        when(previewService.previewResolved(
                any(),
                eq(openDeck)
        )).thenReturn(
                new LoadingPreviewResponse(
                        cargoSpaceId,
                        "VALID",
                        "Cargo placed",
                        List.of()
                )
        );

        var arrangement = service.generateAndSave(
                organizationId,
                planId
        );

        JsonNode geometry = objectMapper.readTree(
                arrangement.requestSnapshot()
        ).path("cargoSpaceSpecifications");

        assertEquals(
                "OPEN_DECK",
                geometry.path("type").asText()
        );

        assertTrue(
                geometry.path("usableHeightMm").isNull()
        );

        verify(previewService).previewResolved(
                any(),
                same(openDeck)
        );
    }

    @Test
    void generatesAndSavesArrangement() {

        LoadingPlanArrangement result =
                service.generateAndSave(organizationId, planId);

        assertEquals(planId, result.loadingPlanId());

        verify(previewService).previewResolved(any(), eq(specifications));

        verify(arrangementService).saveGenerated(
                eq(organizationId),
                eq(planId),
                any(LoadingPreviewRequest.class),
                any(LoadingPreviewResponse.class)
        );
    }

    @Test
    void usesSavedCargoQuantityAndCatalogMeasurements() {

        service.generateAndSave(organizationId, planId);

        ArgumentCaptor<LoadingPreviewRequest> captor =
                ArgumentCaptor.forClass(
                        LoadingPreviewRequest.class
                );

        verify(previewService).previewResolved(captor.capture(), eq(specifications));

        LoadingPreviewRequest request = captor.getValue();

        assertEquals(cargoSpaceId, request.cargoSpaceId());
        assertEquals(1, request.cargo().size());

        LoadingPreviewRequest.CargoItem item =
                request.cargo().getFirst();

        assertEquals(cargoId, item.cargoId());
        assertEquals("Test Pallet", item.name());
        assertEquals(3L, item.quantity());
        assertEquals(1200L, item.lengthMm());
        assertEquals(1000L, item.widthMm());
        assertEquals(1500L, item.heightMm());
        assertEquals(500000L, item.weightGrams());

        assertEquals(
                CargoPackagingType.PALLETIZED,
                item.packagingType()
        );

        assertEquals(Boolean.FALSE, item.packagingEnclosed());
        assertEquals(Boolean.TRUE, item.packagingPalletized());
        assertEquals(Boolean.TRUE, item.stackable());
        assertEquals(750000L, item.maxSupportedWeightGrams());
        assertEquals(Boolean.FALSE, item.floorPlacementRequired());

        assertEquals(
                CargoOrientationPolicy.ROTATABLE_UPRIGHT,
                item.orientationPolicy()
        );
    }

    @Test
    void savesActualEngineResponse() throws Exception {

        service.generateAndSave(organizationId, planId);

        ArgumentCaptor<LoadingPreviewRequest> requestCaptor =
                ArgumentCaptor.forClass(
                        LoadingPreviewRequest.class
                );

        ArgumentCaptor<LoadingPreviewResponse> previewCaptor =
                ArgumentCaptor.forClass(
                        LoadingPreviewResponse.class
                );

        verify(arrangementService).saveGenerated(
                eq(organizationId),
                eq(planId),
                requestCaptor.capture(),
                previewCaptor.capture()
        );

        JsonNode request =
                objectMapper.readTree(
                        objectMapper.writeValueAsString(
                                requestCaptor.getValue()
                        )
                );

        JsonNode preview =
                objectMapper.readTree(
                        objectMapper.writeValueAsString(
                                previewCaptor.getValue()
                        )
                );

        assertEquals(
                cargoSpaceId.toString(),
                request.path("cargoSpaceId").asText()
        );

        assertEquals(
                cargoId.toString(),
                request.path("cargo")
                        .get(0)
                        .path("cargoId")
                        .asText()
        );

        assertEquals(
                3,
                request.path("cargo")
                        .get(0)
                        .path("quantity")
                        .asInt()
        );

        assertEquals(
                "VALID",
                preview.path("status").asText()
        );

        assertEquals(
                "Cargo placed successfully; "
                        + "Aggregate load weight is within available payload",
                preview.path("reason").asText()
        );

        assertTrue(preview.path("placements").isArray());

        JsonNode saved = request.path("cargo").get(0);

        assertEquals(
                "PALLETIZED",
                saved.path("packagingType").asText()
        );

        assertTrue(saved.path("packagingEnclosed").isBoolean());
        assertFalse(saved.path("packagingEnclosed").booleanValue());
        assertTrue(saved.path("packagingPalletized").booleanValue());
        assertTrue(saved.path("stackable").booleanValue());

        assertEquals(
                750000L,
                saved.path("maxSupportedWeightGrams").longValue()
        );

        assertTrue(saved.path("floorPlacementRequired").isBoolean());
        assertFalse(saved.path("floorPlacementRequired").booleanValue());

        assertEquals(
                "ROTATABLE_UPRIGHT",
                saved.path("orientationPolicy").asText()
        );
    }

    @Test
    void rejectsLoadingPlanWithoutCargo() {

        when(cargoRepository.findByLoadingPlanId(
                organizationId, planId
        )).thenReturn(List.of());

        assertThrows(
                InvalidLoadingPlanException.class,
                () -> service.generateAndSave(
                        organizationId, planId
                )
        );

        verifyNoInteractions(previewService);
        verifyNoInteractions(arrangementService);
    }

    @Test
    void rejectsMissingCatalogCargo() {

        when(catalogLookup.findById(
                organizationId, cargoId
        )).thenReturn(Optional.empty());

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.generateAndSave(
                        organizationId, planId
                )
        );

        verifyNoInteractions(previewService);
        verifyNoInteractions(arrangementService);
    }

    @Test
    void rejectsIncompleteCargoDimensions() {

        when(catalogLookup.findById(
                organizationId, cargoId
        )).thenReturn(Optional.of(
                new LoadingCargoCatalogLookup.CargoDetails(
                        cargoId,
                        "Incomplete Pallet",
                        1200L,
                        null,
                        1500L,
                        500000L
                )
        ));

        assertThrows(
                InvalidLoadingPlanException.class,
                () -> service.generateAndSave(
                        organizationId, planId
                )
        );

        verifyNoInteractions(previewService);
        verifyNoInteractions(arrangementService);
    }

    @Test
    void rejectsUnknownLoadingPlan() {

        when(loadingPlanService.getById(
                organizationId, planId
        )).thenThrow(new LoadingPlanNotFoundException(
                "Loading plan does not exist"
        ));

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.generateAndSave(
                        organizationId, planId
                )
        );

        verifyNoInteractions(previewService);
        verifyNoInteractions(arrangementService);
    }

    @Test
    void preservesInvalidEngineResult() throws Exception {

        doAnswer(invocation -> {

            LoadingPreviewRequest request =
                    invocation.getArgument(0);

            return new LoadingPreviewResponse(
                    request.cargoSpaceId(),
                    "INVALID",
                    "Cargo placement failed validation",
                    List.of()
            );

        }).when(previewService).previewResolved(any(), eq(specifications));

        service.generateAndSave(organizationId, planId);

        ArgumentCaptor<LoadingPreviewResponse> previewCaptor =
                ArgumentCaptor.forClass(
                        LoadingPreviewResponse.class
                );

        verify(arrangementService).saveGenerated(
                eq(organizationId),
                eq(planId),
                any(LoadingPreviewRequest.class),
                previewCaptor.capture()
        );

        JsonNode preview =
                objectMapper.readTree(
                        objectMapper.writeValueAsString(
                                previewCaptor.getValue()
                        )
                );

        assertEquals(
                "INVALID",
                preview.path("status").asText()
        );

        assertEquals(
                "Cargo placement failed validation",
                preview.path("reason").asText()
        );
    }
}