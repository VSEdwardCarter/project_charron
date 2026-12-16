package com.charron.api.loading.application;

import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.loading.domain.LoadingPlan;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.loading.domain.LoadingPlanCargo;
import com.charron.api.loading.domain.LoadWeightFeasibility;
import com.charron.api.loading.web.LoadingPreviewResponse;
import com.charron.api.common.measurement.Weight;

import java.math.BigInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoadingPlanArrangementFreshnessServiceTest {

    private LoadingPlanService loadingPlanService;
    private LoadingPlanCargoRepository cargoRepository;
    private LoadingCargoCatalogLookup catalogLookup;
    private LoadingEquipmentPayloadService payloadService;
    private EquipmentCargoSpaceRepository cargoSpaceRepository;
    private LoadingPlanEligibilityChecker eligibilityChecker;

    private final CargoSpaceSpecifications specifications =
            new CargoSpaceSpecifications(
                    CargoSpaceType.ENCLOSED,
                    16000L,
                    2500L,
                    2700L
            );
    private LoadingPlanArrangementFreshnessService service;

    private final JsonMapper objectMapper = new JsonMapper();

    private UUID organizationId;
    private UUID planId;
    private UUID movementId;
    private UUID equipmentId;
    private UUID cargoSpaceId;
    private UUID cargoId;

    private LoadingPlanArrangement arrangement;

    @BeforeEach
    void setUp() {

        loadingPlanService = mock(LoadingPlanService.class);
        cargoRepository = mock(LoadingPlanCargoRepository.class);
        catalogLookup = mock(LoadingCargoCatalogLookup.class);

        payloadService = mock(
                LoadingEquipmentPayloadService.class
        );

        cargoSpaceRepository = mock(
                EquipmentCargoSpaceRepository.class
        );

        eligibilityChecker = mock(
                LoadingPlanEligibilityChecker.class
        );

        service = new LoadingPlanArrangementFreshnessService(
                loadingPlanService,
                cargoRepository,
                catalogLookup,
                objectMapper,
                payloadService,
                cargoSpaceRepository,
                eligibilityChecker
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
        movementId = plan.movementId();
        equipmentId = plan.equipmentId();

        when(eligibilityChecker.movementExists(
                organizationId,
                movementId
        )).thenReturn(true);

        when(eligibilityChecker.equipmentAssignedToMovement(
                organizationId,
                movementId,
                equipmentId
        )).thenReturn(true);

        stubCargoSpace(specifications);

        stubPayload(
                1_500_000L,
                0,
                new Weight(10_000_000L)
        );

        when(loadingPlanService.getById(
                organizationId, planId
        )).thenReturn(plan);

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
                        500000L
                )
        ));

        arrangement = newArrangement(3);
    }

    private LoadingPlanArrangement newArrangement(int quantity) {

        String request = """
                {
                  "cargoSpaceId": "%s",
                  "cargoSpaceSpecifications": {
                    "type": "ENCLOSED",
                    "usableLengthMm": 16000,
                    "usableWidthMm": 2500,
                    "usableHeightMm": 2700
                  },
                  "cargo": [
                    {
                      "cargoId": "%s",
                      "name": "Test Pallet",
                      "quantity": %d,
                      "lengthMm": 1200,
                      "widthMm": 1000,
                      "heightMm": 1500,
                      "weightGrams": 500000,
                      "packagingType": "UNKNOWN",
                      "packagingEnclosed": null,
                      "packagingPalletized": null,
                      "stackable": null,
                      "maxSupportedWeightGrams": null,
                      "floorPlacementRequired": null,
                      "orientationPolicy": "UNKNOWN"
                    }
                  ]
                }
                """.formatted(cargoSpaceId, cargoId, quantity);

        String preview = previewSnapshot(
                1_500_000L,
                0,
                new Weight(10_000_000L)
        );

        return LoadingPlanArrangement.create(
                planId,
                request,
                preview,
                "VALID"
        );
    }

    private void stubCargoSpace(
            CargoSpaceSpecifications currentSpecifications
    ) {

        when(cargoSpaceRepository.findById(
                organizationId,
                cargoSpaceId
        )).thenReturn(Optional.of(
                new EquipmentCargoSpaceRepository.EquipmentCargoSpace(
                        cargoSpaceId,
                        equipmentId,
                        "Test Cargo Space",
                        currentSpecifications
                )
        ));
    }

    private void stubPayload(
            long knownWeightGrams,
            long unknownWeightLines,
            Weight capacity
    ) {

        when(payloadService.evaluateMovementEquipment(
                organizationId,
                movementId,
                equipmentId
        )).thenReturn(
                LoadWeightFeasibility.evaluateAggregate(
                        BigInteger.valueOf(knownWeightGrams),
                        unknownWeightLines,
                        capacity
                )
        );
    }

    private String previewSnapshot(
            long knownWeightGrams,
            long unknownWeightLines,
            Weight capacity
    ) {

        var payload = LoadWeightFeasibility.evaluateAggregate(
                BigInteger.valueOf(knownWeightGrams),
                unknownWeightLines,
                capacity
        );

        String overallStatus = switch (payload.status()) {
            case FEASIBLE -> "VALID";
            case EXCEEDS_CAPACITY -> "INVALID";
            case INDETERMINATE -> "INDETERMINATE";
        };

        String spatialStatus =
                payload.status()
                        == LoadWeightFeasibility.Status.EXCEEDS_CAPACITY
                        ? "NOT_EVALUATED"
                        : "VALID";

        var preview = new LoadingPreviewResponse(
                cargoSpaceId,
                overallStatus,
                payload.reason(),
                List.of(),
                spatialStatus,
                LoadingPreviewResponse
                        .PayloadFeasibilityResponse.from(payload)
        );

        return objectMapper.writeValueAsString(preview);
    }

    private LoadingPlanArrangement arrangementWithPayload(
            long knownWeightGrams,
            long unknownWeightLines,
            Weight capacity
    ) {

        String preview = previewSnapshot(
                knownWeightGrams,
                unknownWeightLines,
                capacity
        );

        return LoadingPlanArrangement.create(
                planId,
                arrangement.requestSnapshot(),
                preview,
                objectMapper.readTree(preview)
                        .path("status").asText()
        );
    }

    @Test
    void staleWhenAggregateEquipmentWeightIncreases() {

        stubPayload(
                2_500_000L,
                0,
                new Weight(10_000_000L)
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenAggregateEquipmentWeightDecreases() {

        var saved = arrangementWithPayload(
                2_500_000L,
                0,
                new Weight(10_000_000L)
        );

        assertFalse(
                service.isCurrent(organizationId, saved)
        );
    }

    @Test
    void staleWhenEquipmentPayloadCapacityChanges() {

        stubPayload(
                1_500_000L,
                0,
                new Weight(12_000_000L)
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenEquipmentBecomesOverloaded() {

        stubPayload(
                11_000_000L,
                0,
                new Weight(10_000_000L)
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenAdditionalCargoWeightIsUnknown() {

        stubPayload(
                1_500_000L,
                1,
                new Weight(10_000_000L)
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenPreviouslyUnknownWeightBecomesKnown() {

        var saved = arrangementWithPayload(
                1_500_000L,
                1,
                new Weight(10_000_000L)
        );

        stubPayload(
                2_000_000L,
                0,
                new Weight(10_000_000L)
        );

        assertFalse(
                service.isCurrent(organizationId, saved)
        );
    }

    @Test
    void staleWhenEquipmentCapacityBecomesUnknown() {

        stubPayload(
                1_500_000L,
                0,
                null
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void currentWhenIndeterminatePayloadRemainsUnchanged() {

        var saved = arrangementWithPayload(
                1_500_000L,
                1,
                new Weight(10_000_000L)
        );

        stubPayload(
                1_500_000L,
                1,
                new Weight(10_000_000L)
        );

        assertTrue(
                service.isCurrent(organizationId, saved)
        );
    }

    @Test
    void currentWhenOverloadedPayloadRemainsUnchanged() {

        var saved = arrangementWithPayload(
                11_000_000L,
                0,
                new Weight(10_000_000L)
        );

        stubPayload(
                11_000_000L,
                0,
                new Weight(10_000_000L)
        );

        assertTrue(
                service.isCurrent(organizationId, saved)
        );
    }

    @Test
    void staleWhenLegacyPreviewLacksPayloadAssessment() {

        String legacyPreview = objectMapper.writeValueAsString(
                new LoadingPreviewResponse(
                        cargoSpaceId,
                        "VALID",
                        "Cargo placed",
                        List.of()
                )
        );

        var legacy = LoadingPlanArrangement.create(
                planId,
                arrangement.requestSnapshot(),
                legacyPreview,
                "VALID"
        );

        assertFalse(
                service.isCurrent(organizationId, legacy)
        );

        verifyNoInteractions(payloadService);
    }

    @Test
    void staleWhenSavedPreviewIsMalformed() {

        var malformed = LoadingPlanArrangement.create(
                planId,
                arrangement.requestSnapshot(),
                "{ invalid json }",
                "VALID"
        );

        assertFalse(
                service.isCurrent(organizationId, malformed)
        );

        verifyNoInteractions(payloadService);
    }

    @Test
    void evaluatesPayloadWithinCorrectEquipmentAndMovement() {

        assertTrue(
                service.isCurrent(organizationId, arrangement)
        );

        verify(payloadService).evaluateMovementEquipment(
                organizationId,
                movementId,
                equipmentId
        );

        verifyNoMoreInteractions(payloadService);
    }

    @Test
    void skipsPayloadEvaluationWhenLocalCargoIsAlreadyStale() {

        when(cargoRepository.findByLoadingPlanId(
                organizationId,
                planId
        )).thenReturn(List.of());

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );

        verifyNoInteractions(payloadService);
    }

    private LoadingPlanArrangement arrangementWithGeometry(
            CargoSpaceSpecifications geometry
    ) {

        var request = objectMapper.createObjectNode();

        var original = objectMapper.readTree(
                arrangement.requestSnapshot()
        );

        request.setAll(
                (tools.jackson.databind.node.ObjectNode) original
        );

        request.set(
                "cargoSpaceSpecifications",
                objectMapper.valueToTree(geometry)
        );

        return LoadingPlanArrangement.create(
                planId,
                objectMapper.writeValueAsString(request),
                arrangement.previewSnapshot(),
                "VALID"
        );
    }

    @Test
    void staleWhenCargoSpaceLengthChanges() {

        stubCargoSpace(
                new CargoSpaceSpecifications(
                        CargoSpaceType.ENCLOSED,
                        14000L,
                        2500L,
                        2700L
                )
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenCargoSpaceWidthChanges() {

        stubCargoSpace(
                new CargoSpaceSpecifications(
                        CargoSpaceType.ENCLOSED,
                        16000L,
                        2300L,
                        2700L
                )
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenCargoSpaceHeightChanges() {

        stubCargoSpace(
                new CargoSpaceSpecifications(
                        CargoSpaceType.ENCLOSED,
                        16000L,
                        2500L,
                        2500L
                )
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenCargoSpaceTypeChanges() {

        stubCargoSpace(
                new CargoSpaceSpecifications(
                        CargoSpaceType.OPEN_DECK,
                        16000L,
                        2500L,
                        2700L
                )
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void currentWhenUndefinedOpenDeckHeightRemainsUnchanged() {

        var openDeck = new CargoSpaceSpecifications(
                CargoSpaceType.OPEN_DECK,
                16000L,
                2500L,
                null
        );

        stubCargoSpace(openDeck);

        var saved = arrangementWithGeometry(openDeck);

        assertTrue(
                service.isCurrent(organizationId, saved)
        );
    }

    @Test
    void staleWhenUndefinedHeightBecomesDefined() {

        var saved = arrangementWithGeometry(
                new CargoSpaceSpecifications(
                        CargoSpaceType.OPEN_DECK,
                        16000L,
                        2500L,
                        null
                )
        );

        stubCargoSpace(
                new CargoSpaceSpecifications(
                        CargoSpaceType.OPEN_DECK,
                        16000L,
                        2500L,
                        2700L
                )
        );

        assertFalse(
                service.isCurrent(organizationId, saved)
        );
    }

    @Test
    void staleWhenDefinedHeightBecomesUndefined() {

        var saved = arrangementWithGeometry(
                new CargoSpaceSpecifications(
                        CargoSpaceType.OPEN_DECK,
                        16000L,
                        2500L,
                        2700L
                )
        );

        stubCargoSpace(
                new CargoSpaceSpecifications(
                        CargoSpaceType.OPEN_DECK,
                        16000L,
                        2500L,
                        null
                )
        );

        assertFalse(
                service.isCurrent(organizationId, saved)
        );
    }

    @Test
    void staleWhenCargoSpaceIsMissing() {

        when(cargoSpaceRepository.findById(
                organizationId,
                cargoSpaceId
        )).thenReturn(Optional.empty());

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );

        verifyNoInteractions(payloadService);
    }

    @Test
    void staleWhenCargoSpaceBelongsToDifferentEquipment() {

        when(cargoSpaceRepository.findById(
                organizationId,
                cargoSpaceId
        )).thenReturn(Optional.of(
                new EquipmentCargoSpaceRepository.EquipmentCargoSpace(
                        cargoSpaceId,
                        UUID.randomUUID(),
                        "Unrelated Cargo Space",
                        specifications
                )
        ));

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );

        verifyNoInteractions(payloadService);
    }

    @Test
    void staleWhenLegacyRequestLacksGeometry() {

        var request =
                (tools.jackson.databind.node.ObjectNode)
                        objectMapper.readTree(
                                arrangement.requestSnapshot()
                        );

        request.remove("cargoSpaceSpecifications");

        var legacy = LoadingPlanArrangement.create(
                planId,
                objectMapper.writeValueAsString(request),
                arrangement.previewSnapshot(),
                "VALID"
        );

        assertFalse(
                service.isCurrent(organizationId, legacy)
        );

        verifyNoInteractions(
                cargoSpaceRepository,
                payloadService
        );
    }

    @Test
    void staleWhenHeightPropertyIsMissingRatherThanExplicitlyNull() {

        var openDeck = new CargoSpaceSpecifications(
                CargoSpaceType.OPEN_DECK,
                16000L,
                2500L,
                null
        );

        stubCargoSpace(openDeck);

        var saved = arrangementWithGeometry(openDeck);

        var request =
                (tools.jackson.databind.node.ObjectNode)
                        objectMapper.readTree(
                                saved.requestSnapshot()
                        );

        var geometry =
                (tools.jackson.databind.node.ObjectNode)
                        request.path("cargoSpaceSpecifications");

        geometry.remove("usableHeightMm");

        var incomplete = LoadingPlanArrangement.create(
                planId,
                objectMapper.writeValueAsString(request),
                saved.previewSnapshot(),
                "VALID"
        );

        assertFalse(
                service.isCurrent(organizationId, incomplete)
        );
    }

    @Test
    void skipsCargoAndPayloadLookupsWhenGeometryIsStale() {

        stubCargoSpace(
                new CargoSpaceSpecifications(
                        CargoSpaceType.ENCLOSED,
                        8000L,
                        2500L,
                        2700L
                )
        );

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );

        verifyNoInteractions(
                cargoRepository,
                catalogLookup,
                payloadService
        );
    }

    @Test
    void staleWhenMovementNoLongerExists() {

        when(eligibilityChecker.movementExists(
                organizationId,
                movementId
        )).thenReturn(false);

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );

        verify(eligibilityChecker, never())
                .equipmentAssignedToMovement(
                        organizationId,
                        movementId,
                        equipmentId
                );

        verifyNoInteractions(
                cargoSpaceRepository,
                cargoRepository,
                catalogLookup,
                payloadService
        );
    }

    @Test
    void staleWhenEquipmentNoLongerAssignedToMovement() {

        when(eligibilityChecker.equipmentAssignedToMovement(
                organizationId,
                movementId,
                equipmentId
        )).thenReturn(false);

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );

        verifyNoInteractions(
                cargoSpaceRepository,
                cargoRepository,
                catalogLookup,
                payloadService
        );
    }

    @Test
    void verifiesEligibilityBeforeOtherFreshnessChecks() {

        assertTrue(
                service.isCurrent(organizationId, arrangement)
        );

        var order = inOrder(
                loadingPlanService,
                eligibilityChecker,
                cargoSpaceRepository,
                cargoRepository,
                catalogLookup,
                payloadService
        );

        order.verify(loadingPlanService).getById(
                organizationId,
                planId
        );

        order.verify(eligibilityChecker).movementExists(
                organizationId,
                movementId
        );

        order.verify(eligibilityChecker)
                .equipmentAssignedToMovement(
                        organizationId,
                        movementId,
                        equipmentId
                );

        order.verify(cargoSpaceRepository).findById(
                organizationId,
                cargoSpaceId
        );

        order.verify(cargoRepository).findByLoadingPlanId(
                organizationId,
                planId
        );

        order.verify(catalogLookup).findById(
                organizationId,
                cargoId
        );

        order.verify(payloadService)
                .evaluateMovementEquipment(
                        organizationId,
                        movementId,
                        equipmentId
                );
    }

    @Test
    void currentWhenCargoAndCatalogUnchanged() {

        assertTrue(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenLegacySnapshotLacksHandlingCharacteristics() {

        String legacyRequest = arrangement.requestSnapshot()
                .replace(
                        "\"packagingType\": \"UNKNOWN\",",
                        ""
                );

        assertNotEquals(
                arrangement.requestSnapshot(),
                legacyRequest,
                "Legacy fixture must differ from the original snapshot"
        );

        assertFalse(
                new JsonMapper()
                        .readTree(legacyRequest)
                        .path("cargo")
                        .get(0)
                        .has("packagingType"),
                "Legacy fixture must omit packagingType"
        );

        LoadingPlanArrangement legacy =
                LoadingPlanArrangement.create(
                        planId,
                        legacyRequest,
                        arrangement.previewSnapshot(),
                        "VALID"
                );

        assertFalse(
                service.isCurrent(organizationId, legacy)
        );
    }

    @Test
    void staleWhenPackagingChanges() {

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
                        null,
                        null,
                        null,
                        null,
                        null,
                        CargoOrientationPolicy.UNKNOWN
                )
        ));

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenOrientationPolicyChanges() {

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
                        CargoPackagingType.UNKNOWN,
                        null,
                        null,
                        null,
                        null,
                        null,
                        CargoOrientationPolicy.FIXED_UPRIGHT
                )
        ));

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenHandlingCapacityChanges() {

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
                        CargoPackagingType.UNKNOWN,
                        null,
                        null,
                        true,
                        750000L,
                        null,
                        CargoOrientationPolicy.UNKNOWN
                )
        ));

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenQuantityChanges() {

        when(cargoRepository.findByLoadingPlanId(
                organizationId, planId
        )).thenReturn(List.of(
                LoadingPlanCargo.create(planId, cargoId, 5)
        ));

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenCargoRemoved() {

        when(cargoRepository.findByLoadingPlanId(
                organizationId, planId
        )).thenReturn(List.of());

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenCatalogDimensionsChange() {

        when(catalogLookup.findById(
                organizationId, cargoId
        )).thenReturn(Optional.of(
                new LoadingCargoCatalogLookup.CargoDetails(
                        cargoId,
                        "Test Pallet",
                        1400L,
                        1000L,
                        1500L,
                        500000L
                )
        ));

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenCatalogWeightChanges() {

        when(catalogLookup.findById(
                organizationId, cargoId
        )).thenReturn(Optional.of(
                new LoadingCargoCatalogLookup.CargoDetails(
                        cargoId,
                        "Test Pallet",
                        1200L,
                        1000L,
                        1500L,
                        600000L
                )
        ));

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenCatalogCargoMissing() {

        when(catalogLookup.findById(
                organizationId, cargoId
        )).thenReturn(Optional.empty());

        assertFalse(
                service.isCurrent(organizationId, arrangement)
        );
    }

    @Test
    void staleWhenRequestContainsWrongCargoSpace() {

        String incorrectRequest = arrangement.requestSnapshot()
                .replace(
                        cargoSpaceId.toString(),
                        UUID.randomUUID().toString()
                );

        LoadingPlanArrangement incorrect =
                LoadingPlanArrangement.create(
                        planId,
                        incorrectRequest,
                        arrangement.previewSnapshot(),
                        "VALID"
                );

        assertFalse(
                service.isCurrent(organizationId, incorrect)
        );
    }

    @Test
    void staleWhenSavedRequestIsMalformed() {

        LoadingPlanArrangement malformed =
                LoadingPlanArrangement.create(
                        planId,
                        "{ invalid json }",
                        arrangement.previewSnapshot(),
                        "VALID"
                );

        assertFalse(
                service.isCurrent(organizationId, malformed)
        );
    }
}