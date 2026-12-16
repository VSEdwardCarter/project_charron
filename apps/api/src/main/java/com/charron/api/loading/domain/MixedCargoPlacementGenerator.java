
package com.charron.api.loading.domain;

import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class MixedCargoPlacementGenerator {

    public static final int DEFAULT_MAX_MODELED_UNITS = 1000;

    private MixedCargoPlacementGenerator() {
    }

    public static List<LoadCargoPlacement> generate(
            List<LoadCargoLine> lines,
            UUID cargoSpaceId,
            CargoSpaceSpecifications space
    ) {

        return generate(
                lines,
                cargoSpaceId,
                space,
                DEFAULT_MAX_MODELED_UNITS
        );
    }

    public static List<LoadCargoPlacement> generate(
            List<LoadCargoLine> lines,
            UUID cargoSpaceId,
            CargoSpaceSpecifications space,
            int maxModeledUnits
    ) {

        return generate(
                lines,
                cargoSpaceId,
                space,
                maxModeledUnits,
                PlacementComputationBudget.measurementOnly()
        );
    }

    public static List<LoadCargoPlacement> generate(
            List<LoadCargoLine> lines,
            UUID cargoSpaceId,
            CargoSpaceSpecifications space,
            int maxModeledUnits,
            PlacementComputationBudget budget
    ) {

        Objects.requireNonNull(
                budget,
                "Placement computation budget is required"
        );

        if (maxModeledUnits <= 0) {
            throw new IllegalArgumentException(
                    "Maximum modeled cargo units must be positive"
            );
        }

        Objects.requireNonNull(lines, "Cargo lines are required");
        Objects.requireNonNull(cargoSpaceId, "Cargo space ID is required");
        Objects.requireNonNull(space, "Cargo space is required");

        validateInputs(lines, space);

        validateMathematicalCapacity(lines, space);

        validateModelingLimit(lines, maxModeledUnits);

        List<List<LoadCargoLine>> strategies = List.of(

                List.copyOf(lines),

                ordered(
                        lines,
                        Comparator.comparing(
                                MixedCargoPlacementGenerator::footprint
                        ).reversed()
                ),

                ordered(
                        lines,
                        Comparator.comparingLong(
                                MixedCargoPlacementGenerator::longestSide
                        ).reversed()
                ),

                ordered(
                        lines,
                        Comparator.comparingLong(
                                MixedCargoPlacementGenerator::shortestSide
                        ).reversed()
                )
        );

        List<List<LoadCargoLine>> attempted = new ArrayList<>();

        for (List<LoadCargoLine> strategy : strategies) {

            // Avoid repeating identical cargo sequences.

            if (attempted.contains(strategy)) {
                continue;
            }

            attempted.add(strategy);

            List<LoadCargoPlacement> placements;

            try {

                placements = generateRows(
                        strategy,
                        cargoSpaceId,
                        space,
                        budget
                );

            } catch (IllegalStateException exception) {

                continue;
            }

            var validation = LoadPlanValidator.validate(
                    lines,
                    placements,
                    Map.of(cargoSpaceId, space),
                    budget
            );

            if (validation.status()
                    == LoadPlanValidator.Status.VALID) {

                return placements;
            }
        }

        if (space.hasDefinedHeight()
                && permitsAnyElevatedPlacement(lines)) {

            List<LoadCargoPlacement> verticalPlacements = null;

            try {

                verticalPlacements =
                        VerticalCargoPlacementStrategy.generate(
                                lines,
                                cargoSpaceId,
                                space,
                                budget
                        );

            } catch (IllegalStateException exception) {

                // The vertical heuristic could not find
                // a permissible complete arrangement.
            }

            if (verticalPlacements != null) {

                var validation = LoadPlanValidator.validate(
                        lines,
                        verticalPlacements,
                        Map.of(cargoSpaceId, space),
                        budget
                );

                if (validation.status()
                        == LoadPlanValidator.Status.VALID) {

                    return verticalPlacements;
                }
            }
        }

        throw new IllegalStateException(
                "Unable to place all cargo units "
                        + "using available floor placement strategies "
                        + "or controlled vertical placement"
        );
    }

    private static void validateInputs(
            List<LoadCargoLine> lines,
            CargoSpaceSpecifications space
    ) {

        for (LoadCargoLine line : lines) {

            Objects.requireNonNull(
                    line,
                    "Cargo line cannot be null"
            );

            CargoMeasurements measurements =
                    line.cargoLine().cargo().getMeasurements();

            if (measurements == null
                    || !measurements.hasDimensions()) {

                throw new IllegalStateException(
                        "Cargo dimensions are unknown for line "
                                + line.id()
                );
            }

            if (space.hasDefinedHeight()
                    && measurements.dimensions().heightMm()
                    > space.usableHeightMm()) {

                throw new IllegalStateException(
                        "Cargo exceeds usable height"
                );
            }


        }
    }

    private static void validateModelingLimit(
            List<LoadCargoLine> lines,
            int maxModeledUnits
    ) {

        long remaining = maxModeledUnits;

        for (LoadCargoLine line : lines) {

            if (line.quantity() > remaining) {

                throw new PlacementComputationLimitException(
                        "Placement modeling limit exceeded: maximum "
                                + maxModeledUnits
                                + " individual cargo units per arrangement"
                );
            }

            remaining -= line.quantity();
        }
    }

    private static void validateMathematicalCapacity(
            List<LoadCargoLine> lines,
            CargoSpaceSpecifications space
    ) {

        BigInteger availableFloorArea =
                BigInteger.valueOf(space.usableLengthMm())
                        .multiply(
                                BigInteger.valueOf(
                                        space.usableWidthMm()
                                )
                        );

        BigInteger requiredFloorArea = BigInteger.ZERO;

        BigInteger totalCargoVolume = BigInteger.ZERO;

        for (LoadCargoLine line : lines) {

            Dimensions dimensions = dimensions(line);

            BigInteger quantity =
                    BigInteger.valueOf(line.quantity());

            BigInteger cargoFootprint =
                    footprint(line).multiply(quantity);

            if (!line.cargoLine()
                    .cargo()
                    .getHandlingConstraints()
                    .permitsElevatedPlacement()) {

                requiredFloorArea =
                        requiredFloorArea.add(cargoFootprint);
            }

            if (space.hasDefinedHeight()) {

                totalCargoVolume = totalCargoVolume.add(
                        cargoFootprint.multiply(
                                BigInteger.valueOf(
                                        dimensions.heightMm()
                                )
                        )
                );
            }
        }

        if (requiredFloorArea.compareTo(
                availableFloorArea
        ) > 0) {

            throw new IllegalStateException(
                    "Required cargo floor area exceeds "
                            + "available cargo space floor area"
            );
        }

        if (space.hasDefinedHeight()) {

            BigInteger availableVolume =
                    availableFloorArea.multiply(
                            BigInteger.valueOf(
                                    space.usableHeightMm()
                            )
                    );

            if (totalCargoVolume.compareTo(
                    availableVolume
            ) > 0) {

                throw new IllegalStateException(
                        "Total cargo volume exceeds "
                                + "available cargo space volume"
                );
            }
        }
    }

    private static boolean permitsAnyElevatedPlacement(
            List<LoadCargoLine> lines
    ) {

        return lines.stream().anyMatch(
                line -> line.cargoLine()
                        .cargo()
                        .getHandlingConstraints()
                        .permitsElevatedPlacement()
        );
    }

    private static List<LoadCargoLine> ordered(
            List<LoadCargoLine> lines,
            Comparator<LoadCargoLine> comparator
    ) {

        return lines.stream()
                .sorted(comparator)
                .toList();
    }

    private static Dimensions dimensions(LoadCargoLine line) {

        return line.cargoLine()
                .cargo()
                .getMeasurements()
                .dimensions();
    }

    private static BigInteger footprint(LoadCargoLine line) {

        Dimensions dimensions = dimensions(line);

        return BigInteger.valueOf(dimensions.lengthMm())
                .multiply(
                        BigInteger.valueOf(dimensions.widthMm())
                );
    }

    private static long longestSide(LoadCargoLine line) {

        Dimensions dimensions = dimensions(line);

        return Math.max(
                dimensions.lengthMm(),
                dimensions.widthMm()
        );
    }

    private static long shortestSide(LoadCargoLine line) {

        Dimensions dimensions = dimensions(line);

        return Math.min(
                dimensions.lengthMm(),
                dimensions.widthMm()
        );
    }

    private static List<LoadCargoPlacement> generateRows(
            List<LoadCargoLine> lines,
            UUID cargoSpaceId,
            CargoSpaceSpecifications space,
            PlacementComputationBudget budget
    ) {

        long x = 0;
        long y = 0;
        long rowWidth = 0;

        List<LoadCargoPlacement> placements = new ArrayList<>();

        for (LoadCargoLine line : lines) {
            Dimensions dimensions = dimensions(line);

            boolean rotationPermitted =
                    line.cargoLine()
                            .cargo()
                            .getHandlingConstraints()
                            .permitsHorizontalRotation();

            for (long unit = 0; unit < line.quantity(); unit++) {
                OrientationChoice choice = chooseOrientation(
                        dimensions,
                        space,
                        x,
                        y,
                        rotationPermitted,
                        budget
                );

                if (choice == null) {
                    // Start a new row.
                    y = Math.addExact(y, rowWidth);
                    x = 0;
                    rowWidth = 0;

                    choice = chooseOrientation(
                            dimensions,
                            space,
                            x,
                            y,
                            rotationPermitted,
                            budget
                    );
                }

                if (choice == null) {
                    throw new IllegalStateException(
                            "Unable to place all cargo units "
                                    + "using the row placement strategy"
                    );
                }

                CargoPlacement placement = new CargoPlacement(
                        line.cargoId(),
                        cargoSpaceId,
                        unit,
                        x,
                        y,
                        0,
                        choice.orientation()
                );

                placements.add(
                        new LoadCargoPlacement(
                                line.id(),
                                placement
                        )
                );

                x = Math.addExact(x, choice.lengthMm());

                rowWidth = Math.max(
                        rowWidth,
                        choice.widthMm()
                );
            }
        }

        return List.copyOf(placements);
    }

    private static OrientationChoice chooseOrientation(
            Dimensions cargo,
            CargoSpaceSpecifications space,
            long x,
            long y,
            boolean rotationPermitted,
            PlacementComputationBudget budget
    ) {

        budget.recordCandidateEvaluation();

        if (fits(
                cargo.lengthMm(),
                cargo.widthMm(),
                space,
                x,
                y
        )) {
            return new OrientationChoice(
                    cargo.lengthMm(),
                    cargo.widthMm(),
                    CargoSpatialFeasibility.Orientation.ORIGINAL
            );
        }

        if (!rotationPermitted) {
            return null;
        }

        budget.recordCandidateEvaluation();

        if (fits(
                cargo.widthMm(),
                cargo.lengthMm(),
                space,
                x,
                y
        )) {
            return new OrientationChoice(
                    cargo.widthMm(),
                    cargo.lengthMm(),
                    CargoSpatialFeasibility.Orientation.ROTATED_90
            );
        }

        return null;
    }

    private static boolean fits(
            long length,
            long width,
            CargoSpaceSpecifications space,
            long x,
            long y
    ) {
        return length <= space.usableLengthMm()
                && x <= space.usableLengthMm() - length
                && width <= space.usableWidthMm()
                && y <= space.usableWidthMm() - width;
    }

    private record OrientationChoice(
            long lengthMm,
            long widthMm,
            CargoSpatialFeasibility.Orientation orientation
    ) {
    }


}
