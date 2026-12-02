package com.charron.api.loading.application;

import com.charron.api.loading.domain.LoadingPlan;
import com.charron.api.loading.domain.LoadingPlanCargo;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class LoadingPlanCargoService {

    private final LoadingPlanCargoRepository cargoRepository;
    private final LoadingPlanService loadingPlanService;
    private final LoadingMovementLock movementLock;
    private final LoadingCargoCatalogLookup catalogLookup;

    public LoadingPlanCargoService(
            LoadingPlanCargoRepository cargoRepository,
            LoadingPlanService loadingPlanService,
            LoadingMovementLock movementLock,
            LoadingCargoCatalogLookup catalogLookup
    ) {

        this.cargoRepository =
                Objects.requireNonNull(cargoRepository);

        this.loadingPlanService =
                Objects.requireNonNull(loadingPlanService);

        this.movementLock =
                Objects.requireNonNull(movementLock);

        this.catalogLookup =
                Objects.requireNonNull(catalogLookup);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LoadingPlanCargo addCargo(
            UUID organizationId,
            UUID loadingPlanId,
            UUID cargoId,
            int quantity
    ) {

        requireId(organizationId, "Organization");
        requireId(loadingPlanId, "Loading plan");
        requireId(cargoId, "Cargo");

        validateQuantity(quantity);

        lockParentMovement(
                organizationId,
                loadingPlanId
        );

        if (catalogLookup.findById(
                organizationId,
                cargoId
        ).isEmpty()) {

            throw new LoadingPlanNotFoundException(
                    "Catalog cargo does not exist: " + cargoId
            );
        }

        if (cargoRepository.existsByLoadingPlanAndCargo(
                organizationId,
                loadingPlanId,
                cargoId
        )) {

            throw new LoadingPlanConflictException(
                    "Cargo is already assigned to this loading plan"
            );
        }

        LoadingPlanCargo cargoLine =
                LoadingPlanCargo.create(
                        loadingPlanId,
                        cargoId,
                        quantity
                );

        cargoRepository.insert(
                organizationId,
                cargoLine
        );

        return cargoLine;
    }

    @Transactional(readOnly = true)
    public List<LoadingPlanCargo> getCargo(
            UUID organizationId,
            UUID loadingPlanId
    ) {

        requireId(organizationId, "Organization");
        requireId(loadingPlanId, "Loading plan");

        loadingPlanService.getById(
                organizationId,
                loadingPlanId
        );

        return cargoRepository.findByLoadingPlanId(
                organizationId,
                loadingPlanId
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LoadingPlanCargo updateQuantity(
            UUID organizationId,
            UUID loadingPlanId,
            UUID cargoLineId,
            int quantity
    ) {

        requireId(organizationId, "Organization");
        requireId(loadingPlanId, "Loading plan");
        requireId(cargoLineId, "Cargo line");

        validateQuantity(quantity);

        lockParentMovement(
                organizationId,
                loadingPlanId
        );

        LoadingPlanCargo existing = findCargoLine(
                organizationId,
                loadingPlanId,
                cargoLineId
        );

        LoadingPlanCargo updated =
                existing.withQuantity(quantity);

        cargoRepository.updateQuantity(
                organizationId,
                updated
        );

        return updated;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void removeCargo(
            UUID organizationId,
            UUID loadingPlanId,
            UUID cargoLineId
    ) {

        requireId(organizationId, "Organization");
        requireId(loadingPlanId, "Loading plan");
        requireId(cargoLineId, "Cargo line");

        lockParentMovement(
                organizationId,
                loadingPlanId
        );

        findCargoLine(
                organizationId,
                loadingPlanId,
                cargoLineId
        );

        cargoRepository.deleteById(
                organizationId,
                cargoLineId
        );
    }

    private void lockParentMovement(
            UUID organizationId,
            UUID loadingPlanId
    ) {

        LoadingPlan plan = loadingPlanService.getById(
                organizationId,
                loadingPlanId
        );

        if (!movementLock.acquire(
                organizationId,
                plan.movementId()
        )) {

            throw new LoadingPlanNotFoundException(
                    "Movement does not exist: "
                            + plan.movementId()
            );
        }
    }

    private LoadingPlanCargo findCargoLine(
            UUID organizationId,
            UUID loadingPlanId,
            UUID cargoLineId
    ) {

        LoadingPlanCargo cargoLine = cargoRepository
                .findById(
                        organizationId,
                        cargoLineId
                )
                .orElseThrow(
                        () -> new LoadingPlanNotFoundException(
                                "Cargo line does not exist: "
                                        + cargoLineId
                        )
                );

        if (!cargoLine.loadingPlanId().equals(loadingPlanId)) {

            throw new LoadingPlanNotFoundException(
                    "Cargo line does not belong to loading plan: "
                            + loadingPlanId
            );
        }

        return cargoLine;
    }

    private void validateQuantity(int quantity) {

        if (quantity <= 0) {
            throw new InvalidLoadingPlanException(
                    "Cargo quantity must be greater than zero"
            );
        }
    }

    private void requireId(UUID id, String field) {

        if (id == null) {
            throw new InvalidLoadingPlanException(
                    field + " ID is required"
            );
        }
    }
}