package com.charron.api.loading.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoLine;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class CargoPlacementBenchmark {

    private static final UUID SPACE_ID = UUID.randomUUID();

    private static final int WARMUP_RUNS = 2;
    private static final int MEASURED_RUNS = 5;

    private static final int[] DEFAULT_QUANTITIES = {
            10, 50, 100, 250, 500, 1000
    };

    private enum Workload {
        HORIZONTAL,
        MIXED,
        VERTICAL,
        INFEASIBLE
    }

    private record Scenario(
            Workload workload,
            int quantity,
            List<LoadCargoLine> lines,
            CargoSpaceSpecifications space,
            boolean expectedSuccess
    ) {
    }

    private record Measurement(
            double generationMs,
            double validationMs,
            int placements,
            long elevatedPlacements,
            String status,
            PlacementComputationBudget.Snapshot generationWork,
            PlacementComputationBudget.Snapshot totalWork
    ) {
    }

    private CargoPlacementBenchmark() {
    }

    public static void main(String[] args) {

        Locale.setDefault(Locale.ROOT);

        int maximumQuantity = args.length == 0
                ? 100
                : Integer.parseInt(args[0]);

        if (maximumQuantity < 10
                || maximumQuantity > 1000) {

            throw new IllegalArgumentException(
                    "Maximum quantity must be between 10 and 1000"
            );
        }

        System.out.println("CHARRON CARGO PLACEMENT BENCHMARK");

        System.out.printf(
                "Java: %s%n",
                System.getProperty("java.version")
        );

        System.out.printf(
                "Available processors: %d%n",
                Runtime.getRuntime().availableProcessors()
        );

        System.out.printf(
                "Maximum heap: %.1f MiB%n",
                Runtime.getRuntime().maxMemory()
                        / 1024.0 / 1024.0
        );

        System.out.printf(
                "Warmup runs: %d%n",
                WARMUP_RUNS
        );

        System.out.printf(
                "Measured runs: %d%n",
                MEASURED_RUNS
        );

        System.out.println();

        System.out.println(
                "workload,quantity,status,placements,"
                        + "elevated_placements,"
                        + "generation_median_ms,"
                        + "generation_max_ms,"
                        + "validation_median_ms,"
                        + "validation_max_ms,"
                        + "candidate_evaluations,"
                        + "collision_comparisons,"
                        + "support_comparisons,"
                        + "generation_work,"
                        + "additional_validation_work,"
                        + "total_work"
        );

        for (Workload workload : Workload.values()) {

            for (int quantity : DEFAULT_QUANTITIES) {

                if (quantity > maximumQuantity) {
                    continue;
                }

                Scenario scenario = createScenario(
                        workload,
                        quantity
                );

                benchmark(scenario);
            }
        }

        System.out.printf(
                "Enforced computational budget: %,d operations%n",
                PlacementComputationBudget.DEFAULT_MAXIMUM_WORK
        );

        System.out.println("BENCHMARK COMPLETE");
    }

    private static void benchmark(Scenario scenario) {

        for (int i = 0; i < WARMUP_RUNS; i++) {

            measure(scenario);
        }

        List<Measurement> results = new ArrayList<>();

        for (int i = 0; i < MEASURED_RUNS; i++) {

            results.add(measure(scenario));
        }

        double[] generation = results.stream()
                .mapToDouble(Measurement::generationMs)
                .sorted()
                .toArray();

        double[] validation = results.stream()
                .mapToDouble(Measurement::validationMs)
                .sorted()
                .toArray();

        Measurement representative = results.getFirst();

        for (Measurement measurement : results) {

            if (!representative.status().equals(
                    measurement.status()
            ) || representative.placements()
                    != measurement.placements()
                    || representative.elevatedPlacements()
                    != measurement.elevatedPlacements()
                    || !representative.generationWork().equals(
                            measurement.generationWork()
                    )
                    || !representative.totalWork().equals(
                            measurement.totalWork()
                    )) {

                throw new IllegalStateException(
                        "Inconsistent benchmark outcomes: "
                                + scenario.workload()
                                + " / "
                                + scenario.quantity()
                );
            }
        }

        var generationWork = representative.generationWork();
        var totalWork = representative.totalWork();

        long additionalValidationWork =
                totalWork.totalWork()
                        - generationWork.totalWork();

        System.out.printf(
                "%s,%d,%s,%d,%d,%.3f,%.3f,%.3f,%.3f,"
                        + "%d,%d,%d,%d,%d,%d%n",
                scenario.workload(),
                scenario.quantity(),
                representative.status(),
                representative.placements(),
                representative.elevatedPlacements(),
                median(generation),
                maximum(generation),
                median(validation),
                maximum(validation),
                totalWork.candidateEvaluations(),
                totalWork.collisionComparisons(),
                totalWork.supportComparisons(),
                generationWork.totalWork(),
                additionalValidationWork,
                totalWork.totalWork()
        );

        System.out.flush();
    }

    private static Measurement measure(Scenario scenario) {

        var budget =
                PlacementComputationBudget.limited(
                        PlacementComputationBudget.DEFAULT_MAXIMUM_WORK
                );

        long generationStart = System.nanoTime();

        List<LoadCargoPlacement> placements;

        try {

            placements = MixedCargoPlacementGenerator.generate(
                    scenario.lines(),
                    SPACE_ID,
                    scenario.space(),
                    MixedCargoPlacementGenerator.DEFAULT_MAX_MODELED_UNITS,
                    budget
            );

        } catch (IllegalStateException exception) {

            double elapsed = millisecondsSince(
                    generationStart
            );

            if (scenario.expectedSuccess()) {

                throw new IllegalStateException(
                        "Unexpected benchmark placement failure: "
                                + scenario.workload()
                                + " / "
                                + scenario.quantity(),
                        exception
                );
            }

            var failedWork = budget.snapshot();

            return new Measurement(
                    elapsed,
                    0,
                    0,
                    0,
                    "NOT_PLACED",
                    failedWork,
                    failedWork
            );
        }

        double generationMs = millisecondsSince(
                generationStart
        );

        var generationWork = budget.snapshot();

        if (!scenario.expectedSuccess()) {

            throw new IllegalStateException(
                    "Expected infeasible workload was placed"
            );
        }

        if (placements.size() != scenario.quantity()) {

            throw new IllegalStateException(
                    "Unexpected number of cargo placements"
            );
        }

        long validationStart = System.nanoTime();

        var validation = LoadPlanValidator.validate(
                scenario.lines(),
                placements,
                Map.of(SPACE_ID, scenario.space()),
                budget
        );

        double validationMs = millisecondsSince(
                validationStart
        );

        if (validation.status()
                != LoadPlanValidator.Status.VALID) {

            throw new IllegalStateException(
                    "Generated benchmark arrangement failed validation: "
                            + validation.reason()
            );
        }

        long elevated = placements.stream()
                .filter(
                        placement ->
                                placement.placement().zMm() > 0
                )
                .count();

        if (scenario.workload() == Workload.VERTICAL
                && elevated == 0) {

            throw new IllegalStateException(
                    "Vertical workload did not require stacking"
            );
        }

        if ((scenario.workload() == Workload.HORIZONTAL
                || scenario.workload() == Workload.MIXED)
                && elevated != 0) {

            throw new IllegalStateException(
                    "Floor-only workload produced elevated placements"
            );
        }

        return new Measurement(
                generationMs,
                validationMs,
                placements.size(),
                elevated,
                validation.status().name(),
                generationWork,
                budget.snapshot()
        );
    }

    private static Scenario createScenario(
            Workload workload,
            int quantity
    ) {

        return switch (workload) {

            case HORIZONTAL ->
                    horizontalScenario(quantity);

            case MIXED ->
                    mixedScenario(quantity);

            case VERTICAL ->
                    verticalScenario(quantity);

            case INFEASIBLE ->
                    infeasibleScenario(quantity);
        };
    }

    private static Scenario horizontalScenario(
            int quantity
    ) {

        long length = 13_600L;
        long width = 2_400L;

        return new Scenario(
                Workload.HORIZONTAL,
                quantity,
                List.of(
                        cargoLine(
                                "Uniform floor cargo",
                                quantity,
                                150L,
                                150L,
                                150L,
                                false
                        )
                ),
                space(length, width, 2700L),
                true
        );
    }

    private static Scenario mixedScenario(
            int quantity
    ) {

        int first = quantity / 3;
        int second = quantity / 3;
        int third = quantity - first - second;

        List<LoadCargoLine> lines = List.of(
                cargoLine(
                        "Mixed cargo A",
                        first,
                        200L,
                        100L,
                        150L,
                        false
                ),
                cargoLine(
                        "Mixed cargo B",
                        second,
                        100L,
                        200L,
                        200L,
                        false
                ),
                cargoLine(
                        "Mixed cargo C",
                        third,
                        150L,
                        150L,
                        250L,
                        false
                )
        );

        return new Scenario(
                Workload.MIXED,
                quantity,
                lines,
                space(13600L, 4800L, 2700L),
                true
        );
    }

    private static Scenario verticalScenario(
            int quantity
    ) {

        long floorSlots = (quantity + 1L) / 2;

        long columns = Math.min(
                floorSlots,
                40L
        );

        long rows = (floorSlots + columns - 1)
                / columns;

        return new Scenario(
                Workload.VERTICAL,
                quantity,
                List.of(
                        cargoLine(
                                "Stackable cargo",
                                quantity,
                                300L,
                                300L,
                                500L,
                                true
                        )
                ),
                space(
                        columns * 300L,
                        rows * 300L,
                        1000L
                ),
                true
        );
    }

    private static Scenario infeasibleScenario(
            int quantity
    ) {

        long floorSlots = quantity - 1L;

        return new Scenario(
                Workload.INFEASIBLE,
                quantity,
                List.of(
                        cargoLine(
                                "Nonstackable cargo",
                                quantity,
                                300L,
                                300L,
                                500L,
                                false
                        )
                ),
                space(
                        floorSlots * 300L,
                        300L,
                        1000L
                ),
                false
        );
    }

    private static CargoSpaceSpecifications space(
            long length,
            long width,
            long height
    ) {

        return new CargoSpaceSpecifications(
                CargoSpaceType.ENCLOSED,
                length,
                width,
                height
        );
    }

    private static LoadCargoLine cargoLine(
            String name,
            int quantity,
            long length,
            long width,
            long height,
            boolean stackable
    ) {

        Cargo cargo = new Cargo(
                UUID.randomUUID(),
                name,
                null,
                null
        );

        cargo.setMeasurements(
                new CargoMeasurements(
                        new Weight(10_000L),
                        new Dimensions(
                                length,
                                width,
                                height
                        )
                )
        );

        cargo.setHandlingConstraints(
                new CargoHandlingConstraints(
                        stackable,
                        stackable
                                ? new Weight(100_000L)
                                : null,
                        !stackable,
                        CargoOrientationPolicy.ROTATABLE_UPRIGHT
                )
        );

        return new LoadCargoLine(
                UUID.randomUUID(),
                new CargoLine(cargo, quantity)
        );
    }

    private static double millisecondsSince(
            long start
    ) {

        return (System.nanoTime() - start)
                / 1_000_000.0;
    }

    private static double median(double[] values) {

        int middle = values.length / 2;

        if (values.length % 2 == 0) {

            return (
                    values[middle - 1]
                            + values[middle]
            ) / 2.0;
        }

        return values[middle];
    }

    private static double maximum(double[] values) {

        return Arrays.stream(values)
                .max()
                .orElseThrow();
    }
}