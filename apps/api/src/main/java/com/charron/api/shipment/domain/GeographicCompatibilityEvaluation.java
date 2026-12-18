package com.charron.api.shipment.domain;

import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

public record GeographicCompatibilityEvaluation(

        GeographicCompatibilityPolicy policy,

        ShipmentGeographicSequenceAssessment assessment

) {

    public enum Criterion {

        MAXIMUM_ADDITIONAL_DISTANCE,

        MAXIMUM_RELATIVE_DISTANCE_INCREASE,

        MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION,

        MAXIMUM_EMPTY_TRANSFER_DISTANCE
    }

    public enum CriterionStatus {

        SATISFIED,

        VIOLATED,

        UNCONFIGURED,

        NOT_APPLICABLE,

        UNEVALUABLE
    }

    public enum Status {

        SATISFIES_POLICY,

        VIOLATES_POLICY,

        UNEVALUABLE,

        UNCONFIGURED
    }

    public record CriterionResult(

            Criterion criterion,

            CriterionStatus status,

            OptionalDouble configuredValue,

            OptionalDouble actualValue

    ) {

        public CriterionResult {

            Objects.requireNonNull(criterion);
            Objects.requireNonNull(status);
            Objects.requireNonNull(configuredValue);
            Objects.requireNonNull(actualValue);
        }
    }

    public GeographicCompatibilityEvaluation {

        Objects.requireNonNull(
                policy,
                "Geographic compatibility policy is required"
        );

        Objects.requireNonNull(
                assessment,
                "Geographic sequence assessment is required"
        );
    }

    public List<CriterionResult> criterionResults() {

        boolean consolidated =
                assessment.pattern()
                        == ShipmentGeographicSequence.Pattern.CONSOLIDATED;

        double distanceReduction =
                assessment.estimatedDistanceReductionMeters();

        double additionalDistance =
                Math.max(0.0, -distanceReduction);

        OptionalDouble reductionFraction =
                assessment.estimatedDistanceReductionFraction();

        OptionalDouble relativeIncrease =
                reductionFraction.isPresent()
                        ? OptionalDouble.of(
                        Math.max(
                                0.0,
                                -reductionFraction.getAsDouble()
                        )
                )
                        : OptionalDouble.empty();

        return List.of(

                evaluate(
                        Criterion.MAXIMUM_ADDITIONAL_DISTANCE,
                        policy.maximumAdditionalDistanceMeters(),
                        OptionalDouble.of(additionalDistance),
                        true,
                        true
                ),

                evaluate(
                        Criterion.MAXIMUM_RELATIVE_DISTANCE_INCREASE,
                        policy.maximumRelativeDistanceIncreaseFraction(),
                        relativeIncrease,
                        true,
                        true
                ),

                evaluate(
                        Criterion.MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION,
                        policy.minimumConsolidationDistanceReductionMeters(),
                        OptionalDouble.of(distanceReduction),
                        consolidated,
                        false
                ),

                evaluate(
                        Criterion.MAXIMUM_EMPTY_TRANSFER_DISTANCE,
                        policy.maximumEmptyTransferDistanceMeters(),
                        OptionalDouble.of(
                                assessment.estimatedEmptyTransferDistanceMeters()
                        ),
                        !consolidated,
                        true
                )
        );
    }

    public Status status() {

        List<CriterionResult> results = criterionResults();

        if (hasStatus(results, CriterionStatus.VIOLATED)) {

            return Status.VIOLATES_POLICY;
        }

        if (hasStatus(results, CriterionStatus.UNEVALUABLE)) {

            return Status.UNEVALUABLE;
        }

        if (hasStatus(results, CriterionStatus.SATISFIED)) {

            return Status.SATISFIES_POLICY;
        }

        return Status.UNCONFIGURED;
    }

    private static boolean hasStatus(
            List<CriterionResult> results,
            CriterionStatus status
    ) {

        return results.stream()
                .anyMatch(result -> result.status() == status);
    }

    private static CriterionResult evaluate(
            Criterion criterion,
            OptionalDouble configuredValue,
            OptionalDouble actualValue,
            boolean applicable,
            boolean maximum
    ) {

        if (!applicable) {

            return new CriterionResult(
                    criterion,
                    CriterionStatus.NOT_APPLICABLE,
                    configuredValue,
                    OptionalDouble.empty()
            );
        }

        if (actualValue.isPresent()
                && !Double.isFinite(actualValue.getAsDouble())) {

            actualValue = OptionalDouble.empty();
        }

        if (configuredValue.isEmpty()) {

            return new CriterionResult(
                    criterion,
                    CriterionStatus.UNCONFIGURED,
                    configuredValue,
                    actualValue
            );
        }

        if (actualValue.isEmpty()) {

            return new CriterionResult(
                    criterion,
                    CriterionStatus.UNEVALUABLE,
                    configuredValue,
                    actualValue
            );
        }

        double configured = configuredValue.getAsDouble();

        double actual = actualValue.getAsDouble();

        boolean satisfied = maximum
                ? actual <= configured
                : actual >= configured;

        return new CriterionResult(
                criterion,
                satisfied
                        ? CriterionStatus.SATISFIED
                        : CriterionStatus.VIOLATED,
                configuredValue,
                actualValue
        );
    }
}