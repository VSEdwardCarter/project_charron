package com.charron.api.loading.domain;

public final class PlacementComputationBudget {

    public static final long DEFAULT_MAXIMUM_WORK = 500_000_000L;

    private final long maximumWork;

    private long candidateEvaluations;
    private long collisionComparisons;
    private long supportComparisons;
    private long totalWork;

    public record Snapshot(
            long candidateEvaluations,
            long collisionComparisons,
            long supportComparisons,
            long totalWork,
            long maximumWork
    ) {
    }

    private PlacementComputationBudget(long maximumWork) {

        if (maximumWork <= 0) {
            throw new IllegalArgumentException(
                    "Maximum computational work must be positive"
            );
        }

        this.maximumWork = maximumWork;
    }

    public static PlacementComputationBudget measurementOnly() {

        return new PlacementComputationBudget(
                Long.MAX_VALUE
        );
    }

    public static PlacementComputationBudget limited(
            long maximumWork
    ) {

        return new PlacementComputationBudget(
                maximumWork
        );
    }

    public void recordCandidateEvaluation() {

        consumeWork();

        candidateEvaluations++;
    }

    public void recordCollisionComparison() {

        consumeWork();

        collisionComparisons++;
    }

    public void recordSupportComparison() {

        consumeWork();

        supportComparisons++;
    }

    private void consumeWork() {

        if (totalWork >= maximumWork) {

            throw new PlacementComputationLimitException(
                    "Placement computational work budget exhausted "
                            + "after " + totalWork
                            + " operations"
            );
        }

        totalWork++;
    }

    public Snapshot snapshot() {

        return new Snapshot(
                candidateEvaluations,
                collisionComparisons,
                supportComparisons,
                totalWork,
                maximumWork
        );
    }
}