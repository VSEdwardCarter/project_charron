package com.charron.api.loading.domain;

import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class CargoStackingValidator {

    private CargoStackingValidator() {
    }

    static LoadPlanValidator.Result validate(
            List<LoadCargoLine> lines,
            List<LoadCargoPlacement> placements,
            Map<UUID, CargoSpaceSpecifications> cargoSpaces
    ) {

        return validate(
                lines,
                placements,
                cargoSpaces,
                PlacementComputationBudget.measurementOnly()
        );
    }

    static LoadPlanValidator.Result validate(
            List<LoadCargoLine> lines,
            List<LoadCargoPlacement> placements,
            Map<UUID, CargoSpaceSpecifications> cargoSpaces,
            PlacementComputationBudget budget
    ) {

        Map<UUID, LoadCargoLine> linesById =
                new HashMap<>();

        for (LoadCargoLine line : lines) {
            linesById.put(line.id(), line);
        }

        List<Unit> units = new ArrayList<>();

        for (LoadCargoPlacement placement : placements) {

            var cargo = linesById
                    .get(placement.loadCargoLineId())
                    .cargoLine()
                    .cargo();

            var measurements = cargo.getMeasurements();

            units.add(
                    new Unit(
                            placement.placement(),
                            measurements.dimensions(),
                            cargo.getHandlingConstraints(),
                            measurements.weight() == null
                                    ? null
                                    : measurements.weight().grams()
                    )
            );
        }

        // Process the highest cargo first so cumulative loads
        // propagate downward through the supporting units.

        units.sort(
                Comparator.comparingLong(
                        (Unit unit) -> unit.position.zMm()
                ).reversed()
        );

        for (Unit upper : units) {

            if (upper.position.zMm() == 0) {
                continue;
            }

            if (Boolean.TRUE.equals(
                    upper.constraints.floorPlacementRequired()
            )) {

                return invalid(
                        "Cargo requires floor placement"
                );
            }

            if (!upper.constraints.permitsElevatedPlacement()) {

                return indeterminate(
                        "Elevated placement permission is unknown"
                );
            }

            var space = cargoSpaces.get(
                    upper.position.cargoSpaceId()
            );

            if (!space.hasDefinedHeight()) {

                return indeterminate(
                        "Stacking requires known usable height"
                );
            }

            Unit support = findSupport(
                    upper,
                    units,
                    budget
            );

            if (support == null) {

                return invalid(
                        "Elevated cargo lacks complete structural support"
                );
            }

            if (Boolean.FALSE.equals(
                    support.constraints.stackable()
            )) {

                return invalid(
                        "Supporting cargo is not stackable"
                );
            }

            if (support.constraints.maxSupportedWeight() != null
                    && support.constraints
                    .maxSupportedWeight().grams() == 0) {

                return invalid(
                        "Supporting cargo has no load-bearing capacity"
                );
            }

            if (!support.constraints.permitsSupportingCargo()) {

                return indeterminate(
                        "Supporting cargo capacity is unknown"
                );
            }

            if (upper.weightGrams == null
                    || upper.weightGrams <= 0) {

                return indeterminate(
                        "Elevated cargo requires known positive weight"
                );
            }

            long transmittedWeight;

            try {

                transmittedWeight = Math.addExact(
                        upper.weightGrams,
                        upper.supportedWeightGrams
                );

                support.supportedWeightGrams = Math.addExact(
                        support.supportedWeightGrams,
                        transmittedWeight
                );

            } catch (ArithmeticException exception) {

                return invalid(
                        "Cumulative supported weight exceeds "
                                + "representable capacity"
                );
            }

            long capacity = support.constraints
                    .maxSupportedWeight()
                    .grams();

            if (support.supportedWeightGrams > capacity) {

                return invalid(
                        "Cumulative supported weight exceeds "
                                + "cargo load-bearing capacity"
                );
            }
        }

        return new LoadPlanValidator.Result(
                LoadPlanValidator.Status.VALID,
                "All elevated cargo has permissible structural support"
        );
    }

    private static Unit findSupport(
            Unit upper,
            List<Unit> units,
            PlacementComputationBudget budget
    ) {

        for (Unit lower : units) {

            budget.recordSupportComparison();

            if (upper == lower) {
                continue;
            }

            if (!upper.position.cargoSpaceId().equals(
                    lower.position.cargoSpaceId()
            )) {
                continue;
            }

            if (lower.position.zMm()
                    >= upper.position.zMm()) {
                continue;
            }

            // Exact vertical contact without addition overflow.

            if (upper.position.zMm() - lower.position.zMm()
                    != lower.dimensions.heightMm()) {
                continue;
            }

            boolean supportedLength = contains(
                    lower.position.xMm(),
                    lower.length(),
                    upper.position.xMm(),
                    upper.length()
            );

            boolean supportedWidth = contains(
                    lower.position.yMm(),
                    lower.width(),
                    upper.position.yMm(),
                    upper.width()
            );

            if (supportedLength && supportedWidth) {
                return lower;
            }
        }

        return null;
    }

    private static boolean contains(
            long lowerStart,
            long lowerSize,
            long upperStart,
            long upperSize
    ) {

        return upperStart >= lowerStart
                && upperSize <= lowerSize
                && upperStart - lowerStart
                <= lowerSize - upperSize;
    }

    private static LoadPlanValidator.Result invalid(
            String reason
    ) {

        return new LoadPlanValidator.Result(
                LoadPlanValidator.Status.INVALID,
                reason
        );
    }

    private static LoadPlanValidator.Result indeterminate(
            String reason
    ) {

        return new LoadPlanValidator.Result(
                LoadPlanValidator.Status.INDETERMINATE,
                reason
        );
    }

    private static final class Unit {

        private final CargoPlacement position;
        private final Dimensions dimensions;
        private final CargoHandlingConstraints constraints;
        private final Long weightGrams;

        private long supportedWeightGrams;

        private Unit(
                CargoPlacement position,
                Dimensions dimensions,
                CargoHandlingConstraints constraints,
                Long weightGrams
        ) {

            this.position = position;
            this.dimensions = dimensions;
            this.constraints = constraints;
            this.weightGrams = weightGrams;
        }

        private long length() {

            return position.orientation()
                    == CargoSpatialFeasibility.Orientation.ROTATED_90
                    ? dimensions.widthMm()
                    : dimensions.lengthMm();
        }

        private long width() {

            return position.orientation()
                    == CargoSpatialFeasibility.Orientation.ROTATED_90
                    ? dimensions.lengthMm()
                    : dimensions.widthMm();
        }
    }
}