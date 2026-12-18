package com.charron.api.shipment.domain;

import org.junit.jupiter.api.Test;

import java.util.OptionalDouble;
import java.util.UUID;

import static com.charron.api.shipment.domain.GeographicCompatibilityEvaluation.Criterion.*;
import static com.charron.api.shipment.domain.ShipmentGeographicSequence.*;
import static org.junit.jupiter.api.Assertions.*;

class GeographicCompatibilityEvaluationTest {

    private final UUID organizationId = UUID.randomUUID();

    private final OptionalDouble absent =
            OptionalDouble.empty();

    private final ShipmentGeographicRelationship relationship =
            new ShipmentGeographicRelationship(
                    200.0,
                    200.0,
                    100.0,
                    100.0,
                    300.0,
                    100.0
            );

    private final ShipmentGeographicSequence consolidated =
            FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private final ShipmentGeographicSequence sequential =
            FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY;

    @Test
    void satisfiesConsolidationPolicyAtConfiguredBoundary() {

        GeographicCompatibilityEvaluation evaluation =
                evaluate(
                        consolidated,
                        OptionalDouble.of(0.0),
                        OptionalDouble.of(0.0),
                        OptionalDouble.of(100.0),
                        OptionalDouble.of(10.0)
                );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.SATISFIES_POLICY,
                evaluation.status()
        );

        assertEquals(
                4,
                evaluation.criterionResults().size()
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_ADDITIONAL_DISTANCE,
                GeographicCompatibilityEvaluation.CriterionStatus.SATISFIED
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_RELATIVE_DISTANCE_INCREASE,
                GeographicCompatibilityEvaluation.CriterionStatus.SATISFIED
        );

        assertCriterionStatus(
                evaluation,
                MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION,
                GeographicCompatibilityEvaluation.CriterionStatus.SATISFIED
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_EMPTY_TRANSFER_DISTANCE,
                GeographicCompatibilityEvaluation.CriterionStatus.NOT_APPLICABLE
        );
    }

    @Test
    void violatesMinimumConsolidationReduction() {

        GeographicCompatibilityEvaluation evaluation =
                evaluate(
                        consolidated,
                        absent,
                        absent,
                        OptionalDouble.of(101.0),
                        absent
                );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.VIOLATES_POLICY,
                evaluation.status()
        );

        assertCriterionStatus(
                evaluation,
                MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION,
                GeographicCompatibilityEvaluation.CriterionStatus.VIOLATED
        );
    }

    @Test
    void satisfiesSequentialPolicyAtConfiguredBoundaries() {

        GeographicCompatibilityEvaluation evaluation =
                evaluate(
                        sequential,
                        OptionalDouble.of(100.0),
                        OptionalDouble.of(0.25),
                        OptionalDouble.of(500.0),
                        OptionalDouble.of(100.0)
                );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.SATISFIES_POLICY,
                evaluation.status()
        );

        assertCriterionStatus(
                evaluation,
                MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION,
                GeographicCompatibilityEvaluation.CriterionStatus.NOT_APPLICABLE
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_EMPTY_TRANSFER_DISTANCE,
                GeographicCompatibilityEvaluation.CriterionStatus.SATISFIED
        );
    }

    @Test
    void identifiesViolatedSequentialCriteria() {

        GeographicCompatibilityEvaluation evaluation =
                evaluate(
                        sequential,
                        OptionalDouble.of(99.0),
                        OptionalDouble.of(0.24),
                        absent,
                        OptionalDouble.of(99.0)
                );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.VIOLATES_POLICY,
                evaluation.status()
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_ADDITIONAL_DISTANCE,
                GeographicCompatibilityEvaluation.CriterionStatus.VIOLATED
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_RELATIVE_DISTANCE_INCREASE,
                GeographicCompatibilityEvaluation.CriterionStatus.VIOLATED
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_EMPTY_TRANSFER_DISTANCE,
                GeographicCompatibilityEvaluation.CriterionStatus.VIOLATED
        );
    }

    @Test
    void unconfiguredPolicyDoesNotDeclareCompatibility() {

        GeographicCompatibilityEvaluation evaluation =
                evaluate(
                        consolidated,
                        absent,
                        absent,
                        absent,
                        absent
                );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.UNCONFIGURED,
                evaluation.status()
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_ADDITIONAL_DISTANCE,
                GeographicCompatibilityEvaluation.CriterionStatus.UNCONFIGURED
        );
    }

    @Test
    void configuredButNonApplicableCriteriaDoNotDeclareCompatibility() {

        GeographicCompatibilityEvaluation evaluation =
                evaluate(
                        sequential,
                        absent,
                        absent,
                        OptionalDouble.of(100.0),
                        absent
                );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.UNCONFIGURED,
                evaluation.status()
        );
    }

    @Test
    void zeroBaselineMakesRelativeCriterionUnevaluable() {

        ShipmentGeographicRelationship zeroDistance =
                new ShipmentGeographicRelationship(
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0
                );

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(
                        organizationId,
                        OptionalDouble.of(0.0),
                        OptionalDouble.of(0.1),
                        absent,
                        absent
                );

        GeographicCompatibilityEvaluation evaluation =
                new GeographicCompatibilityEvaluation(
                        policy,
                        new ShipmentGeographicSequenceAssessment(
                                consolidated,
                                zeroDistance
                        )
                );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.UNEVALUABLE,
                evaluation.status()
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_ADDITIONAL_DISTANCE,
                GeographicCompatibilityEvaluation.CriterionStatus.SATISFIED
        );

        assertCriterionStatus(
                evaluation,
                MAXIMUM_RELATIVE_DISTANCE_INCREASE,
                GeographicCompatibilityEvaluation.CriterionStatus.UNEVALUABLE
        );
    }

    @Test
    void knownViolationTakesPrecedenceOverUnevaluableCriterion() {

        ShipmentGeographicRelationship zeroDistance =
                new ShipmentGeographicRelationship(
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0
                );

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(
                        organizationId,
                        absent,
                        OptionalDouble.of(0.1),
                        OptionalDouble.of(1.0),
                        absent
                );

        GeographicCompatibilityEvaluation evaluation =
                new GeographicCompatibilityEvaluation(
                        policy,
                        new ShipmentGeographicSequenceAssessment(
                                consolidated,
                                zeroDistance
                        )
                );

        assertEquals(
                GeographicCompatibilityEvaluation.Status.VIOLATES_POLICY,
                evaluation.status()
        );

        assertCriterionStatus(
                evaluation,
                MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION,
                GeographicCompatibilityEvaluation.CriterionStatus.VIOLATED
        );
    }

    @Test
    void exposesConfiguredAndActualMeasurements() {

        GeographicCompatibilityEvaluation evaluation =
                evaluate(
                        sequential,
                        OptionalDouble.of(150.0),
                        absent,
                        absent,
                        absent
                );

        GeographicCompatibilityEvaluation.CriterionResult result =
                evaluation.criterionResults()
                        .stream()
                        .filter(criterion ->
                                criterion.criterion()
                                        == MAXIMUM_ADDITIONAL_DISTANCE
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                150.0,
                result.configuredValue().orElseThrow()
        );

        assertEquals(
                100.0,
                result.actualValue().orElseThrow()
        );
    }

    private GeographicCompatibilityEvaluation evaluate(
            ShipmentGeographicSequence sequence,
            OptionalDouble maximumAdditional,
            OptionalDouble maximumRelative,
            OptionalDouble minimumConsolidationReduction,
            OptionalDouble maximumEmptyTransfer
    ) {

        return new GeographicCompatibilityEvaluation(
                new GeographicCompatibilityPolicy(
                        organizationId,
                        maximumAdditional,
                        maximumRelative,
                        minimumConsolidationReduction,
                        maximumEmptyTransfer
                ),
                new ShipmentGeographicSequenceAssessment(
                        sequence,
                        relationship
                )
        );
    }

    private static void assertCriterionStatus(
            GeographicCompatibilityEvaluation evaluation,
            GeographicCompatibilityEvaluation.Criterion criterion,
            GeographicCompatibilityEvaluation.CriterionStatus expected
    ) {

        GeographicCompatibilityEvaluation.CriterionResult result =
                evaluation.criterionResults()
                        .stream()
                        .filter(candidate ->
                                candidate.criterion() == criterion
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(expected, result.status());
    }
}