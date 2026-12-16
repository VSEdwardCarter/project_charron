package com.charron.api.loading.domain;

import com.charron.api.common.measurement.Dimensions;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

final class VerticalCargoPlacementStrategy {

    private VerticalCargoPlacementStrategy() {
    }

    private record Point(long x, long y, long z) {
    }

    private record PlacedUnit(
            LoadCargoPlacement placement,
            Dimensions dimensions
    ) {

        CargoPlacement position() {
            return placement.placement();
        }

        long length() {
            return placedLength(
                    dimensions,
                    position().orientation()
            );
        }

        long width() {
            return placedWidth(
                    dimensions,
                    position().orientation()
            );
        }
    }

    static List<LoadCargoPlacement> generate(
            List<LoadCargoLine> lines,
            UUID cargoSpaceId,
            CargoSpaceSpecifications space
    ) {

        return generate(
                lines,
                cargoSpaceId,
                space,
                PlacementComputationBudget.measurementOnly()
        );
    }

    static List<LoadCargoPlacement> generate(
            List<LoadCargoLine> lines,
            UUID cargoSpaceId,
            CargoSpaceSpecifications space,
            PlacementComputationBudget budget
    ) {

        if (!space.hasDefinedHeight()) {
            throw new IllegalStateException(
                    "Vertical placement requires known usable height"
            );
        }

        List<LoadCargoLine> ordered = lines.stream()
                .sorted(
                        Comparator
                                .comparingInt(
                                        VerticalCargoPlacementStrategy
                                                ::placementPriority
                                )
                                .thenComparing(
                                        Comparator.comparing(
                                                VerticalCargoPlacementStrategy
                                                        ::footprint
                                        ).reversed()
                                )
                )
                .toList();

        List<PlacedUnit> placedUnits = new ArrayList<>();

        List<LoadCargoPlacement> placements =
                new ArrayList<>();

        Map<UUID, CargoSpaceSpecifications> spaces =
                Map.of(cargoSpaceId, space);

        for (LoadCargoLine line : ordered) {

            Dimensions dimensions = dimensions(line);

            for (long index = 0;
                 index < line.quantity();
                 index++) {

                PlacedUnit candidate = findPlacement(
                        line,
                        index,
                        dimensions,
                        cargoSpaceId,
                        space,
                        lines,
                        spaces,
                        placedUnits,
                        placements,
                        budget
                );

                if (candidate == null) {

                    throw new IllegalStateException(
                            "Unable to place cargo using "
                                    + "controlled vertical placement"
                    );
                }

                placedUnits.add(candidate);
                placements.add(candidate.placement());
            }
        }

        return List.copyOf(placements);
    }

    private static int placementPriority(
            LoadCargoLine line
    ) {

        var constraints = line.cargoLine()
                .cargo()
                .getHandlingConstraints();

        if (!constraints.permitsElevatedPlacement()) {
            return 0;
        }

        if (constraints.permitsSupportingCargo()) {
            return 1;
        }

        return 2;
    }

    private static PlacedUnit findPlacement(
            LoadCargoLine line,
            long index,
            Dimensions dimensions,
            UUID cargoSpaceId,
            CargoSpaceSpecifications space,
            List<LoadCargoLine> lines,
            Map<UUID, CargoSpaceSpecifications> spaces,
            List<PlacedUnit> placedUnits,
            List<LoadCargoPlacement> placements,
            PlacementComputationBudget budget
    ) {

        var constraints = line.cargoLine()
                .cargo()
                .getHandlingConstraints();

        var orientations = constraints.permitsHorizontalRotation()
                ? List.of(
                CargoSpatialFeasibility.Orientation.ORIGINAL,
                CargoSpatialFeasibility.Orientation.ROTATED_90
        )
                : List.of(
                CargoSpatialFeasibility.Orientation.ORIGINAL
        );

        var points = candidatePoints(placedUnits);

        for (Point point : points) {

            if (point.z() > 0
                    && !constraints.permitsElevatedPlacement()) {
                continue;
            }

            for (var orientation : orientations) {

                budget.recordCandidateEvaluation();

                long length = placedLength(
                        dimensions,
                        orientation
                );

                long width = placedWidth(
                        dimensions,
                        orientation
                );

                if (!fits(
                        point,
                        length,
                        width,
                        dimensions.heightMm(),
                        space
                )) {
                    continue;
                }

                if (collides(
                        point,
                        length,
                        width,
                        dimensions.heightMm(),
                        placedUnits,
                        budget
                )) {
                    continue;
                }

                var placement = new LoadCargoPlacement(
                        line.id(),
                        new CargoPlacement(
                                line.cargoId(),
                                cargoSpaceId,
                                index,
                                point.x(),
                                point.y(),
                                point.z(),
                                orientation
                        )
                );

                // Reuse structural validation for elevated
                // candidates, including cumulative weight.

                if (point.z() > 0) {

                    var trial = new ArrayList<>(placements);

                    trial.add(placement);

                    var support =
                            CargoStackingValidator.validate(
                                    lines,
                                    trial,
                                    spaces,
                                    budget
                            );

                    if (support.status()
                            != LoadPlanValidator.Status.VALID) {
                        continue;
                    }
                }

                return new PlacedUnit(
                        placement,
                        dimensions
                );
            }
        }

        return null;
    }

    private static TreeSet<Point> candidatePoints(
            List<PlacedUnit> placedUnits
    ) {

        // Floor first, then progressively higher surfaces.

        TreeSet<Point> points = new TreeSet<>(
                Comparator.comparingLong(Point::z)
                        .thenComparingLong(Point::y)
                        .thenComparingLong(Point::x)
        );

        points.add(new Point(0, 0, 0));

        for (PlacedUnit unit : placedUnits) {

            var p = unit.position();

            long right = Math.addExact(
                    p.xMm(),
                    unit.length()
            );

            long back = Math.addExact(
                    p.yMm(),
                    unit.width()
            );

            long top = Math.addExact(
                    p.zMm(),
                    unit.dimensions().heightMm()
            );

            // Adjacent horizontal placement candidates.

            points.add(
                    new Point(right, p.yMm(), p.zMm())
            );

            points.add(
                    new Point(p.xMm(), back, p.zMm())
            );

            // Candidate on the supporting surface.

            points.add(
                    new Point(p.xMm(), p.yMm(), top)
            );
        }

        return points;
    }

    private static boolean fits(
            Point point,
            long length,
            long width,
            long height,
            CargoSpaceSpecifications space
    ) {

        return length <= space.usableLengthMm()
                && point.x()
                <= space.usableLengthMm() - length

                && width <= space.usableWidthMm()
                && point.y()
                <= space.usableWidthMm() - width

                && height <= space.usableHeightMm()
                && point.z()
                <= space.usableHeightMm() - height;
    }

    private static boolean collides(
            Point point,
            long length,
            long width,
            long height,
            List<PlacedUnit> placedUnits,
            PlacementComputationBudget budget
    ) {

        for (PlacedUnit existing : placedUnits) {

            budget.recordCollisionComparison();

            var position = existing.position();

            if (overlap(
                    point.x(),
                    length,
                    position.xMm(),
                    existing.length()
            ) && overlap(
                    point.y(),
                    width,
                    position.yMm(),
                    existing.width()
            ) && overlap(
                    point.z(),
                    height,
                    position.zMm(),
                    existing.dimensions().heightMm()
            )) {

                return true;
            }
        }

        return false;
    }

    private static boolean overlap(
            long firstStart,
            long firstSize,
            long secondStart,
            long secondSize
    ) {

        if (firstStart <= secondStart) {
            return secondStart - firstStart < firstSize;
        }

        return firstStart - secondStart < secondSize;
    }

    private static Dimensions dimensions(
            LoadCargoLine line
    ) {

        return line.cargoLine()
                .cargo()
                .getMeasurements()
                .dimensions();
    }

    private static BigInteger footprint(
            LoadCargoLine line
    ) {

        Dimensions dimensions = dimensions(line);

        return BigInteger
                .valueOf(dimensions.lengthMm())
                .multiply(
                        BigInteger.valueOf(
                                dimensions.widthMm()
                        )
                );
    }

    private static long placedLength(
            Dimensions dimensions,
            CargoSpatialFeasibility.Orientation orientation
    ) {

        return orientation
                == CargoSpatialFeasibility.Orientation.ROTATED_90
                ? dimensions.widthMm()
                : dimensions.lengthMm();
    }

    private static long placedWidth(
            Dimensions dimensions,
            CargoSpatialFeasibility.Orientation orientation
    ) {

        return orientation
                == CargoSpatialFeasibility.Orientation.ROTATED_90
                ? dimensions.lengthMm()
                : dimensions.widthMm();
    }
}