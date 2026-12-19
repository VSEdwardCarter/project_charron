package com.charron.api.planning.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoLine;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.loading.domain.CargoSpatialFeasibility;
import com.charron.api.loading.domain.LoadCargoLine;
import com.charron.api.loading.domain.LoadCargoPlacement;
import com.charron.api.loading.domain.LoadPlanValidator;
import com.charron.api.loading.domain.MixedCargoPlacementGenerator;
import com.charron.api.loading.domain.PlacementComputationBudget;
import com.charron.api.loading.domain.PlacementComputationLimitException;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class ShipmentSequenceSpatialAssessment {

    // ========================================================
    // Spatial assessment outcomes
    // ========================================================

    public enum Status {

        FITS,

        DOES_NOT_FIT,

        INDETERMINATE
    }

    public enum Reason {

        EMPTY_PLANNED_LOAD,

        VALIDATED_ARRANGEMENT,

        CARGO_SPACE_UNKNOWN,

        CARGO_COMPOSITION_UNKNOWN,

        CARGO_DIMENSIONS_UNKNOWN,

        INDIVIDUAL_CARGO_EXCEEDS_SPACE,

        KNOWN_CARGO_VOLUME_EXCEEDS_SPACE,

        MODELED_UNIT_LIMIT,

        COMPUTATION_LIMIT,

        ARRANGEMENT_NOT_FOUND,

        ARRANGEMENT_NOT_VALIDATED,

        NUMERIC_LIMIT
    }

    // ========================================================
    // Cargo state spatial evidence
    // ========================================================

    public record SpatialState(

            ShipmentSequenceCargoContext.CargoState cargoState,

            Status status,

            Reason reason,

            String explanation,

            BigInteger knownCargoVolumeCubicMm,

            BigInteger availableVolumeCubicMm,

            List<ShipmentSequenceCargoContext.CargoLine>
            cargoLinesWithoutDimensions,

            List<LoadCargoPlacement> placements

    ) {

        public SpatialState {

            Objects.requireNonNull(cargoState);

            Objects.requireNonNull(status);

            Objects.requireNonNull(reason);

            Objects.requireNonNull(explanation);

            Objects.requireNonNull(
                    knownCargoVolumeCubicMm
            );

            cargoLinesWithoutDimensions = List.copyOf(
                    cargoLinesWithoutDimensions
            );

            placements = List.copyOf(placements);

            if (status != Status.FITS
                    && !placements.isEmpty()) {

                throw new IllegalArgumentException(
                        "Unvalidated arrangements cannot "
                                + "be retained as spatial evidence"
                );
            }
        }

        public boolean hasCompleteCargoDimensions() {

            return cargoLinesWithoutDimensions.isEmpty()

                    && cargoState
                    .hasCompleteCargoComposition();
        }

        public Set<UUID> shipmentsWithoutCargoComposition() {

            return cargoState
                    .shipmentsWithoutCargoComposition();
        }
    }

    // ========================================================
    // Stop-specific spatial assessment
    // ========================================================

    public record StopSpatialAssessment(

            ShipmentSequenceCargoContext.StopCargoContext
            cargoContext,

            SpatialState before,

            SpatialState after

    ) {

        public StopSpatialAssessment {

            Objects.requireNonNull(cargoContext);

            Objects.requireNonNull(before);

            Objects.requireNonNull(after);

            if (!cargoContext.cargoBefore().equals(
                    before.cargoState()
            )) {

                throw new IllegalArgumentException(
                        "Spatial state before stop does not "
                                + "match the planned cargo state"
                );
            }

            if (!cargoContext.cargoAfter().equals(
                    after.cargoState()
            )) {

                throw new IllegalArgumentException(
                        "Spatial state after stop does not "
                                + "match the planned cargo state"
                );
            }
        }

        public ShipmentPlanningSequence.Stop stop() {

            return cargoContext.stop();
        }
    }

    // ========================================================
    // Sequence spatial assessment
    // ========================================================

    private final ShipmentSequenceCargoContext cargoContext;

    private final UUID cargoSpaceId;

    private final CargoSpaceSpecifications cargoSpace;

    private final List<StopSpatialAssessment> stops;

    private ShipmentSequenceSpatialAssessment(

            ShipmentSequenceCargoContext cargoContext,

            UUID cargoSpaceId,

            CargoSpaceSpecifications cargoSpace,

            List<StopSpatialAssessment> stops

    ) {

        this.cargoContext = Objects.requireNonNull(
                cargoContext
        );

        this.cargoSpaceId = Objects.requireNonNull(
                cargoSpaceId
        );

        this.cargoSpace = cargoSpace;

        this.stops = List.copyOf(stops);
    }

    // ========================================================
    // Assessment derivation
    // ========================================================

    public static ShipmentSequenceSpatialAssessment assess(

            ShipmentSequenceCargoContext cargoContext,

            Map<UUID, Cargo> cargoCatalog,

            UUID cargoSpaceId,

            CargoSpaceSpecifications cargoSpace,

            int maxModeledUnits,

            PlacementComputationBudget budget

    ) {

        Objects.requireNonNull(
                cargoContext,
                "Shipment sequence cargo context is required"
        );

        Objects.requireNonNull(
                cargoSpaceId,
                "Cargo space ID is required"
        );

        Objects.requireNonNull(
                budget,
                "Placement computation budget is required"
        );

        if (maxModeledUnits <= 0) {

            throw new IllegalArgumentException(
                    "Maximum modeled units must be positive"
            );
        }

        Map<UUID, Cargo> catalog = Map.copyOf(
                Objects.requireNonNull(cargoCatalog)
        );

        catalog.forEach((id, cargo) -> {

            if (!id.equals(cargo.getId())) {

                throw new IllegalArgumentException(
                        "Cargo catalog identity does not "
                                + "match its lookup key"
                );
            }
        });

        validateCargoLineIdentities(
                cargoContext
        );

        List<StopSpatialAssessment> stops =
                new ArrayList<>();

        SpatialState previous = null;

        for (var cargoStop : cargoContext.stops()) {

            SpatialState before = previous == null

                    ? evaluateState(

                    cargoStop.cargoBefore(),

                    catalog,

                    cargoSpaceId,

                    cargoSpace,

                    maxModeledUnits,

                    budget
            )

                    : previous;

            SpatialState after = evaluateState(

                    cargoStop.cargoAfter(),

                    catalog,

                    cargoSpaceId,

                    cargoSpace,

                    maxModeledUnits,

                    budget
            );

            stops.add(
                    new StopSpatialAssessment(

                            cargoStop,

                            before,

                            after
                    )
            );

            previous = after;
        }

        return new ShipmentSequenceSpatialAssessment(

                cargoContext,

                cargoSpaceId,

                cargoSpace,

                stops
        );
    }

    // ========================================================
    // Cargo state evaluation
    // ========================================================

    private static SpatialState evaluateState(

            ShipmentSequenceCargoContext.CargoState cargoState,

            Map<UUID, Cargo> catalog,

            UUID cargoSpaceId,

            CargoSpaceSpecifications cargoSpace,

            int maxModeledUnits,

            PlacementComputationBudget budget

    ) {

        BigInteger knownVolume = BigInteger.ZERO;

        BigInteger availableVolume =
                resolveAvailableVolume(cargoSpace);

        List<ShipmentSequenceCargoContext.CargoLine>
                unknownDimensions = new ArrayList<>();

        List<LoadCargoLine> loadingLines =
                new ArrayList<>();

        String individualConstraintViolation = null;

        // ====================================================
        // Resolve known cargo and necessary constraints
        // ====================================================

        for (var line : cargoState.cargoLines()) {

            Cargo cargo = catalog.get(
                    line.cargoId()
            );

            if (cargo == null
                    || cargo.getMeasurements() == null
                    || !cargo.getMeasurements().hasDimensions()) {

                unknownDimensions.add(line);

                continue;
            }

            var measurements = cargo.getMeasurements();

            knownVolume = knownVolume.add(

                    volume(measurements.dimensions())

                            .multiply(
                                    BigInteger.valueOf(
                                            line.quantity()
                                    )
                            )
            );

            if (cargoSpace != null) {

                // This evaluator permits horizontal rotation.
                // Use it only as a necessary rejection test.
                //
                // Actual orientation restrictions are
                // enforced by the placement engine and
                // arrangement validator.

                var individual =
                        CargoSpatialFeasibility.evaluate(

                                measurements,

                                cargoSpace
                        );

                if (individual.status() ==
                        CargoSpatialFeasibility.Status
                                .DOES_NOT_FIT

                        && individualConstraintViolation == null) {

                    individualConstraintViolation =

                            "Cargo " + line.cargoId()

                                    + ": "

                                    + individual.reason();
                }
            }

            loadingLines.add(

                    new LoadCargoLine(

                            line.shipmentCargoId(),

                            new CargoLine(

                                    cargo,

                                    line.quantity()
                            )
                    )
            );
        }

        // An empty planned cargo state is spatially empty.
        // A shipment with unknown composition is not empty.

        if (cargoState.isEmpty()) {

            return result(

                    cargoState,
                    Status.FITS,
                    Reason.EMPTY_PLANNED_LOAD,
                    "No planned cargo aboard",
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );
        }

        if (cargoSpace == null) {

            return result(

                    cargoState,
                    Status.INDETERMINATE,
                    Reason.CARGO_SPACE_UNKNOWN,
                    "Cargo space specifications are unknown",
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );
        }

        // Known cargo can establish physical infeasibility
        // even when other cargo characteristics are unknown.

        if (individualConstraintViolation != null) {

            return result(

                    cargoState,
                    Status.DOES_NOT_FIT,
                    Reason.INDIVIDUAL_CARGO_EXCEEDS_SPACE,
                    individualConstraintViolation,
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );
        }

        if (availableVolume != null

                && knownVolume.compareTo(
                availableVolume
        ) > 0) {

            return result(

                    cargoState,
                    Status.DOES_NOT_FIT,
                    Reason.KNOWN_CARGO_VOLUME_EXCEEDS_SPACE,
                    "Known cargo volume exceeds the cargo space volume",
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );
        }

        if (!cargoState.hasCompleteCargoComposition()) {

            return result(

                    cargoState,
                    Status.INDETERMINATE,
                    Reason.CARGO_COMPOSITION_UNKNOWN,
                    "One or more shipments have unspecified cargo composition",
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );
        }

        if (!unknownDimensions.isEmpty()) {

            return result(

                    cargoState,
                    Status.INDETERMINATE,
                    Reason.CARGO_DIMENSIONS_UNKNOWN,
                    "One or more cargo lines have unknown dimensions",
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );
        }

        if (cargoState.knownCargoQuantity() >
                maxModeledUnits) {

            return result(

                    cargoState,
                    Status.INDETERMINATE,
                    Reason.MODELED_UNIT_LIMIT,
                    "The planned load exceeds the modeled cargo unit limit",
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );
        }

        // ====================================================
        // Generate and validate a candidate arrangement
        // ====================================================

        try {

            List<LoadCargoPlacement> placements =
                    MixedCargoPlacementGenerator.generate(

                            loadingLines,

                            cargoSpaceId,

                            cargoSpace,

                            maxModeledUnits,

                            budget
                    );

            var validation = LoadPlanValidator.validate(

                    loadingLines,

                    placements,

                    Map.of(
                            cargoSpaceId,
                            cargoSpace
                    ),

                    budget
            );

            if (validation.status() !=
                    LoadPlanValidator.Status.VALID) {

                return result(

                        cargoState,
                        Status.INDETERMINATE,
                        Reason.ARRANGEMENT_NOT_VALIDATED,
                        validation.reason(),
                        knownVolume,
                        availableVolume,
                        unknownDimensions,
                        List.of()
                );
            }

            return result(

                    cargoState,
                    Status.FITS,
                    Reason.VALIDATED_ARRANGEMENT,
                    validation.reason(),
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    placements
            );

        } catch (PlacementComputationLimitException failure) {

            return result(

                    cargoState,
                    Status.INDETERMINATE,
                    Reason.COMPUTATION_LIMIT,
                    failure.getMessage(),
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );

        } catch (IllegalStateException failure) {

            return result(

                    cargoState,
                    Status.INDETERMINATE,
                    Reason.ARRANGEMENT_NOT_FOUND,
                    failure.getMessage(),
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );

        } catch (ArithmeticException failure) {

            return result(

                    cargoState,
                    Status.INDETERMINATE,
                    Reason.NUMERIC_LIMIT,
                    "Spatial computation exceeded its numeric range",
                    knownVolume,
                    availableVolume,
                    unknownDimensions,
                    List.of()
            );
        }
    }

    // ========================================================
    // Necessary volume constraints
    // ========================================================

    private static BigInteger volume(
            Dimensions dimensions
    ) {

        return BigInteger

                .valueOf(dimensions.lengthMm())

                .multiply(
                        BigInteger.valueOf(
                                dimensions.widthMm()
                        )
                )

                .multiply(
                        BigInteger.valueOf(
                                dimensions.heightMm()
                        )
                );
    }

    private static BigInteger resolveAvailableVolume(
            CargoSpaceSpecifications cargoSpace
    ) {

        if (cargoSpace == null
                || !cargoSpace.hasDefinedHeight()) {

            return null;
        }

        return volume(
                cargoSpace.usableDimensions()
        );
    }

    // ========================================================
    // Shipment cargo line identity
    // ========================================================

    private static void validateCargoLineIdentities(
            ShipmentSequenceCargoContext cargoContext
    ) {

        Map<UUID, UUID> owners = new java.util.HashMap<>();

        for (var stop : cargoContext.stops()) {

            for (var line : stop.cargoAfter().cargoLines()) {

                UUID previous = owners.putIfAbsent(

                        line.shipmentCargoId(),

                        line.shipmentId()
                );

                if (previous != null
                        && !previous.equals(line.shipmentId())) {

                    throw new IllegalArgumentException(
                            "Shipment cargo line ID is shared "
                                    + "by multiple shipments"
                    );
                }
            }
        }
    }

    // ========================================================
    // Result construction
    // ========================================================

    private static SpatialState result(

            ShipmentSequenceCargoContext.CargoState cargoState,

            Status status,

            Reason reason,

            String explanation,

            BigInteger knownVolume,

            BigInteger availableVolume,

            List<ShipmentSequenceCargoContext.CargoLine>
                    unknownDimensions,

            List<LoadCargoPlacement> placements

    ) {

        return new SpatialState(

                cargoState,

                status,

                reason,

                explanation == null
                        ? reason.name()
                        : explanation,

                knownVolume,

                availableVolume,

                unknownDimensions,

                placements
        );
    }

    // ========================================================
    // Assessment access
    // ========================================================

    public ShipmentSequenceCargoContext cargoContext() {

        return cargoContext;
    }

    public ShipmentPlanningSequence sequence() {

        return cargoContext.sequence();
    }

    public UUID cargoSpaceId() {

        return cargoSpaceId;
    }

    public CargoSpaceSpecifications cargoSpace() {

        return cargoSpace;
    }

    public List<StopSpatialAssessment> stops() {

        return stops;
    }

    public StopSpatialAssessment stop(
            ShipmentPlanningSequence.Action action
    ) {

        Objects.requireNonNull(action);

        return stops.stream()

                .filter(stop ->
                        stop.stop().action() == action
                )

                .findFirst()

                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Action is not part of sequence"
                        )
                );
    }

    // ========================================================
    // Sequence-level spatial outcome
    // ========================================================

    public Status status() {

        boolean indeterminate = false;

        for (var stop : stops) {

            if (stop.after().status() ==
                    Status.DOES_NOT_FIT) {

                return Status.DOES_NOT_FIT;
            }

            if (stop.after().status() ==
                    Status.INDETERMINATE) {

                indeterminate = true;
            }
        }

        return indeterminate

                ? Status.INDETERMINATE

                : Status.FITS;
    }
}