package com.charron.api.loading.application;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.loading.domain.LoadingPlan;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.loading.domain.LoadingPlanCargo;
import com.charron.api.loading.web.LoadingPreviewResponse;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class LoadingPlanArrangementFreshnessService {

    private final LoadingPlanService loadingPlanService;
    private final LoadingPlanCargoRepository cargoRepository;
    private final LoadingCargoCatalogLookup catalogLookup;
    private final JsonMapper objectMapper;
    private final LoadingEquipmentPayloadService payloadService;
    private final EquipmentCargoSpaceRepository cargoSpaceRepository;
    private final LoadingPlanEligibilityChecker eligibilityChecker;

    public LoadingPlanArrangementFreshnessService(
            LoadingPlanService loadingPlanService,
            LoadingPlanCargoRepository cargoRepository,
            LoadingCargoCatalogLookup catalogLookup,
            JsonMapper objectMapper,
            LoadingEquipmentPayloadService payloadService,
            EquipmentCargoSpaceRepository cargoSpaceRepository,
            LoadingPlanEligibilityChecker eligibilityChecker
    ) {

        this.loadingPlanService =
                Objects.requireNonNull(loadingPlanService);

        this.cargoRepository =
                Objects.requireNonNull(cargoRepository);

        this.catalogLookup =
                Objects.requireNonNull(catalogLookup);

        this.objectMapper =
                Objects.requireNonNull(objectMapper);

        this.payloadService =
                Objects.requireNonNull(payloadService);

        this.cargoSpaceRepository =
                Objects.requireNonNull(cargoSpaceRepository);

        this.eligibilityChecker =
                Objects.requireNonNull(eligibilityChecker);
    }

    @Transactional(readOnly = true)
    public boolean isCurrent(
            UUID organizationId,
            LoadingPlanArrangement arrangement
    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(
                arrangement,
                "Arrangement is required"
        );

        LoadingPlan plan = loadingPlanService.getById(
                organizationId,
                arrangement.loadingPlanId()
        );

        if (!eligibilityChecker.movementExists(
                organizationId,
                plan.movementId()
        )) {
            return false;
        }

        if (!eligibilityChecker.equipmentAssignedToMovement(
                organizationId,
                plan.movementId(),
                plan.equipmentId()
        )) {
            return false;
        }

        JsonNode request;

        try {

            request = objectMapper.readTree(
                    arrangement.requestSnapshot()
            );

        } catch (Exception exception) {

            return false;
        }

        if (request == null || !request.isObject()) {
            return false;
        }

        if (!plan.cargoSpaceId().toString().equals(
                request.path("cargoSpaceId").asText()
        )) {
            return false;
        }

        if (!matchesCargoSpace(
                organizationId,
                plan,
                request
        )) {
            return false;
        }

        JsonNode savedCargo = request.path("cargo");

        if (!savedCargo.isArray() || savedCargo.isEmpty()) {
            return false;
        }

        List<LoadingPlanCargo> currentLines =
                cargoRepository.findByLoadingPlanId(
                        organizationId,
                        arrangement.loadingPlanId()
                );

        if (savedCargo.size() != currentLines.size()) {
            return false;
        }

        Map<UUID, LoadingPlanCargo> currentByCargoId =
                new HashMap<>();

        for (LoadingPlanCargo line : currentLines) {

            if (currentByCargoId.putIfAbsent(
                    line.cargoId(),
                    line
            ) != null) {
                return false;
            }
        }

        for (JsonNode saved : savedCargo) {

            if (!saved.isObject()) {
                return false;
            }

            UUID cargoId;

            try {

                cargoId = UUID.fromString(
                        saved.path("cargoId").asText()
                );

            } catch (IllegalArgumentException exception) {

                return false;
            }

            LoadingPlanCargo current =
                    currentByCargoId.remove(cargoId);

            if (current == null) {
                return false;
            }

            JsonNode savedQuantity = saved.path("quantity");

            if (!savedQuantity.canConvertToInt()
                    || !savedQuantity.isIntegralNumber()
                    || savedQuantity.intValue() != current.quantity()) {

                return false;
            }

            var catalogItem = catalogLookup.findById(
                    organizationId,
                    cargoId
            );

            if (catalogItem.isEmpty()) {
                return false;
            }

            var cargo = catalogItem.orElseThrow();

            if (!Objects.equals(
                    saved.path("name").asText(null),
                    cargo.name()
            )) {
                return false;
            }

            if (!matchesLong(
                    saved.path("lengthMm"),
                    cargo.lengthMm()
            )) {
                return false;
            }

            if (!matchesLong(
                    saved.path("widthMm"),
                    cargo.widthMm()
            )) {
                return false;
            }

            if (!matchesLong(
                    saved.path("heightMm"),
                    cargo.heightMm()
            )) {
                return false;
            }

            if (!matchesLong(
                    saved.path("weightGrams"),
                    cargo.weightGrams()
            )) {
                return false;
            }

            // Legacy snapshots lack explicit handling classifications.

            if (!matchesText(
                    saved.path("packagingType"),
                    cargo.packagingType().name()
            )) {
                return false;
            }

            if (!matchesBoolean(
                    saved.path("packagingEnclosed"),
                    cargo.packagingEnclosed()
            )) {
                return false;
            }

            if (!matchesBoolean(
                    saved.path("packagingPalletized"),
                    cargo.packagingPalletized()
            )) {
                return false;
            }

            if (!matchesBoolean(
                    saved.path("stackable"),
                    cargo.stackable()
            )) {
                return false;
            }

            if (!matchesLong(
                    saved.path("maxSupportedWeightGrams"),
                    cargo.maxSupportedWeightGrams()
            )) {
                return false;
            }

            if (!matchesBoolean(
                    saved.path("floorPlacementRequired"),
                    cargo.floorPlacementRequired()
            )) {
                return false;
            }

            if (!matchesText(
                    saved.path("orientationPolicy"),
                    cargo.orientationPolicy().name()
            )) {
                return false;
            }
        }

        if (!currentByCargoId.isEmpty()) {
            return false;
        }

        return matchesPayload(
                organizationId,
                plan,
                arrangement
        );
    }

    private boolean matchesCargoSpace(
            UUID organizationId,
            LoadingPlan plan,
            JsonNode request
    ) {

        JsonNode saved =
                request.path("cargoSpaceSpecifications");

        // Legacy arrangements require regeneration.

        if (!saved.isObject()) {
            return false;
        }

        var storedSpace = cargoSpaceRepository.findById(
                organizationId,
                plan.cargoSpaceId()
        );

        if (storedSpace.isEmpty()) {
            return false;
        }

        var space = storedSpace.orElseThrow();

        if (!plan.equipmentId().equals(space.equipmentId())) {
            return false;
        }

        var specifications = space.specifications();

        if (!matchesText(
                saved.path("type"),
                specifications.type().name()
        )) {
            return false;
        }

        if (!matchesLong(
                saved.path("usableLengthMm"),
                specifications.usableLengthMm()
        )) {
            return false;
        }

        if (!matchesLong(
                saved.path("usableWidthMm"),
                specifications.usableWidthMm()
        )) {
            return false;
        }

        // Explicit null represents an undefined height.
        // A missing property represents an incomplete snapshot.

        if (!saved.has("usableHeightMm")) {
            return false;
        }

        return matchesLong(
                saved.path("usableHeightMm"),
                specifications.usableHeightMm()
        );
    }

    private boolean matchesPayload(
            UUID organizationId,
            LoadingPlan plan,
            LoadingPlanArrangement arrangement
    ) {

        JsonNode savedPreview;

        try {

            savedPreview = objectMapper.readTree(
                    arrangement.previewSnapshot()
            );

        } catch (Exception exception) {

            return false;
        }

        if (savedPreview == null
                || !savedPreview.isObject()) {

            return false;
        }

        JsonNode savedPayload =
                savedPreview.path("payloadFeasibility");

        // Legacy arrangements require regeneration.

        if (!savedPayload.isObject()) {
            return false;
        }

        var currentPayload =
                payloadService.evaluateMovementEquipment(
                        organizationId,
                        plan.movementId(),
                        plan.equipmentId()
                );

        var response =
                LoadingPreviewResponse
                        .PayloadFeasibilityResponse
                        .from(currentPayload);

        JsonNode currentSnapshot = objectMapper.readTree(
                objectMapper.writeValueAsString(response)
        );

        return savedPayload.equals(currentSnapshot);
    }

    private boolean matchesText(
            JsonNode node,
            String expected
    ) {

        return node.isTextual()
                && Objects.equals(node.asText(), expected);
    }

    private boolean matchesBoolean(
            JsonNode node,
            Boolean expected
    ) {

        if (expected == null) {
            return node.isMissingNode() || node.isNull();
        }

        return node.isBoolean()
                && node.booleanValue() == expected;
    }

    private boolean matchesLong(
            JsonNode node,
            Long expected
    ) {

        if (expected == null) {
            return node.isMissingNode() || node.isNull();
        }

        return node.isIntegralNumber()
                && node.canConvertToLong()
                && node.longValue() == expected;
    }
}