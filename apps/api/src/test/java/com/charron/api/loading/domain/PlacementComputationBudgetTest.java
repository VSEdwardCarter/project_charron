package com.charron.api.loading.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlacementComputationBudgetTest {

    @Test
    void recordsIndividualOperationCategories() {

        var budget =
                PlacementComputationBudget.measurementOnly();

        budget.recordCandidateEvaluation();
        budget.recordCandidateEvaluation();

        budget.recordCollisionComparison();
        budget.recordCollisionComparison();
        budget.recordCollisionComparison();

        budget.recordSupportComparison();

        var result = budget.snapshot();

        assertEquals(2, result.candidateEvaluations());
        assertEquals(3, result.collisionComparisons());
        assertEquals(1, result.supportComparisons());
        assertEquals(6, result.totalWork());
    }

    @Test
    void permitsWorkAtExactBudgetLimit() {

        var budget =
                PlacementComputationBudget.limited(3);

        budget.recordCandidateEvaluation();
        budget.recordCollisionComparison();
        budget.recordSupportComparison();

        assertEquals(3, budget.snapshot().totalWork());
    }

    @Test
    void rejectsWorkBeyondConfiguredBudget() {

        var budget =
                PlacementComputationBudget.limited(1);

        budget.recordCandidateEvaluation();

        assertThrows(
                PlacementComputationLimitException.class,
                budget::recordCollisionComparison
        );

        assertEquals(1, budget.snapshot().totalWork());
        assertEquals(0, budget.snapshot().collisionComparisons());
    }

    @Test
    void rejectsInvalidBudgetConfiguration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> PlacementComputationBudget.limited(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> PlacementComputationBudget.limited(-1)
        );
    }

    @Test
    void maintainsIndependentRequestBudgets() {

        var first =
                PlacementComputationBudget.measurementOnly();

        var second =
                PlacementComputationBudget.measurementOnly();

        first.recordCandidateEvaluation();

        assertEquals(1, first.snapshot().totalWork());
        assertEquals(0, second.snapshot().totalWork());
    }

    @Test
    void producesIndependentSnapshots() {

        var budget =
                PlacementComputationBudget.measurementOnly();

        budget.recordCandidateEvaluation();

        var original = budget.snapshot();

        budget.recordCollisionComparison();

        assertEquals(1, original.totalWork());
        assertEquals(2, budget.snapshot().totalWork());
    }

    @Test
    void computationalExhaustionIsNotPlacementFailure() {

        var budget =
                PlacementComputationBudget.limited(1);

        budget.recordCandidateEvaluation();

        var exception = assertThrows(
                PlacementComputationLimitException.class,
                budget::recordSupportComparison
        );

        assertFalse(
                IllegalStateException.class.isInstance(exception)
        );
    }
}