package com.charron.api.loading.application;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.loading.domain.LoadingPlan;
import com.charron.api.loading.domain.LoadWeightFeasibility;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.loading.domain.LoadingPlanCargo;
import com.charron.api.loading.web.LoadingPreviewRequest;
import com.charron.api.loading.web.LoadingPreviewResponse;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class LoadingPlanArrangementGenerationService {

    private final LoadingPlanService loadingPlanService;
    private final LoadingPlanCargoRepository cargoRepository;
    private final LoadingCargoCatalogLookup catalogLookup;
    private final LoadingPreviewService previewService;
    private final LoadingPlanArrangementService arrangementService;
    private final LoadingMovementLock movementLock;
    private final LoadingPlanEligibilityChecker eligibilityChecker;
    private final LoadingEquipmentPayloadService payloadService;
    private final EquipmentCargoSpaceRepository cargoSpaceRepository;

    public LoadingPlanArrangementGenerationService(
            LoadingPlanService loadingPlanService,
            LoadingPlanCargoRepository cargoRepository,
            LoadingCargoCatalogLookup catalogLookup,
            LoadingPreviewService previewService,
            LoadingPlanArrangementService arrangementService,
            LoadingMovementLock movementLock,
            LoadingPlanEligibilityChecker eligibilityChecker,
            LoadingEquipmentPayloadService payloadService,
            EquipmentCargoSpaceRepository cargoSpaceRepository
    ) {

        this.loadingPlanService =
                Objects.requireNonNull(loadingPlanService);

        this.cargoRepository =
                Objects.requireNonNull(cargoRepository);

        this.catalogLookup =
                Objects.requireNonNull(catalogLookup);

        this.previewService =
                Objects.requireNonNull(previewService);

        this.arrangementService =
                Objects.requireNonNull(arrangementService);

        this.movementLock =
                Objects.requireNonNull(movementLock);

        this.eligibilityChecker =
                Objects.requireNonNull(eligibilityChecker);

        this.payloadService =
                Objects.requireNonNull(payloadService);

        this.cargoSpaceRepository =
                Objects.requireNonNull(cargoSpaceRepository);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LoadingPlanArrangement generateAndSave(
            UUID organizationId,
            UUID loadingPlanId
    ) {

        Objects.requireNonNull(organizationId);

        if (loadingPlanId == null) {
            throw new InvalidLoadingPlanException(
                    "Loading plan ID is required"
            );
        }

        LoadingPlan plan = loadingPlanService.getById(
                organizationId,
                loadingPlanId
        );

        if (!movementLock.acquire(
                organizationId,
                plan.movementId()
        )) {

            throw new LoadingPlanNotFoundException(
                    "Movement does not exist: " + plan.movementId()
            );
        }

        if (!eligibilityChecker.equipmentAssignedToMovement(
                organizationId,
                plan.movementId(),
                plan.equipmentId()
        )) {

            throw new LoadingPlanConflictException(
                    "Equipment is no longer assigned to the movement"
            );
        }

        List<LoadingPlanCargo> assignedCargo =
                cargoRepository.findByLoadingPlanId(
                        organizationId,
                        loadingPlanId
                );

        if (assignedCargo.isEmpty()) {

            throw new InvalidLoadingPlanException(
                    "Add cargo to the loading plan before generating an arrangement"
            );
        }

        var cargoSpace = cargoSpaceRepository.findById(
                organizationId,
                plan.cargoSpaceId()
        ).orElseThrow(
                () -> new LoadingPlanNotFoundException(
                        "Cargo space does not exist: "
                                + plan.cargoSpaceId()
                )
        );

        if (!plan.equipmentId().equals(
                cargoSpace.equipmentId()
        )) {

            throw new LoadingPlanConflictException(
                    "Cargo space does not belong to assigned equipment"
            );
        }

        var specifications = cargoSpace.specifications();

        List<LoadingPreviewRequest.CargoItem> requestCargo =
                new ArrayList<>();

        for (LoadingPlanCargo line : assignedCargo) {

            LoadingCargoCatalogLookup.CargoDetails cargo =
                    catalogLookup.findById(
                                    organizationId,
                                    line.cargoId()
                            )
                            .orElseThrow(() ->
                                    new LoadingPlanNotFoundException(
                                            "Catalog cargo does not exist: "
                                                    + line.cargoId()
                                    )
                            );

            if (cargo.lengthMm() == null
                    || cargo.widthMm() == null
                    || cargo.heightMm() == null
                    || cargo.lengthMm() <= 0
                    || cargo.widthMm() <= 0
                    || cargo.heightMm() <= 0) {

                throw new InvalidLoadingPlanException(
                        "Cargo requires complete positive dimensions: "
                                + cargo.name()
                );
            }

            requestCargo.add(
                    new LoadingPreviewRequest.CargoItem(
                            cargo.id(),
                            cargo.name(),
                            line.quantity(),
                            cargo.lengthMm(),
                            cargo.widthMm(),
                            cargo.heightMm(),
                            cargo.weightGrams(),
                            cargo.packagingType(),
                            cargo.packagingEnclosed(),
                            cargo.packagingPalletized(),
                            cargo.stackable(),
                            cargo.maxSupportedWeightGrams(),
                            cargo.floorPlacementRequired(),
                            cargo.orientationPolicy()
                    )
            );
        }

        LoadingPreviewRequest request =
                new LoadingPreviewRequest(
                        plan.cargoSpaceId(),
                        List.copyOf(requestCargo),
                        specifications
                );

        var payload = payloadService.evaluateMovementEquipment(
                organizationId,
                plan.movementId(),
                plan.equipmentId()
        );

        LoadingPreviewResponse preview;

        if (payload.status()
                == LoadWeightFeasibility.Status.EXCEEDS_CAPACITY) {

            preview = new LoadingPreviewResponse(
                    plan.cargoSpaceId(),
                    "INVALID",
                    payload.reason(),
                    List.of(),
                    "NOT_EVALUATED",
                    LoadingPreviewResponse
                            .PayloadFeasibilityResponse.from(payload)
            );

        } else {

            LoadingPreviewResponse spatial =
                    previewService.previewResolved(
                            request,
                            specifications
                    );

            preview = combineFeasibility(
                    spatial,
                    payload
            );
        }

        return arrangementService.saveGenerated(
                organizationId,
                loadingPlanId,
                request,
                preview
        );
    }

    private LoadingPreviewResponse combineFeasibility(
            LoadingPreviewResponse spatial,
            LoadWeightFeasibility.AggregateResult payload
    ) {

        String overallStatus = spatial.status();
        String reason = spatial.reason();

        if ("VALID".equals(spatial.status())
                && payload.status()
                    == LoadWeightFeasibility.Status.INDETERMINATE) {

            overallStatus = "INDETERMINATE";

            reason = spatial.reason()
                    + "; payload feasibility is indeterminate: "
                    + payload.reason();

        } else if ("VALID".equals(spatial.status())
                && payload.status()
                    == LoadWeightFeasibility.Status.FEASIBLE) {

            reason = spatial.reason()
                    + "; "
                    + payload.reason();
        }

        return new LoadingPreviewResponse(
                spatial.cargoSpaceId(),
                overallStatus,
                reason,
                spatial.placements(),
                spatial.status(),
                LoadingPreviewResponse
                        .PayloadFeasibilityResponse.from(payload)
        );
    }

}