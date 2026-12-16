package com.charron.api.loading.application;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.loading.web.LoadingPreviewRequest;
import com.charron.api.loading.web.LoadingPreviewResponse;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class LoadingComputationBudgetEnforcementTest {

    private final UUID spaceId = UUID.randomUUID();

    private final EquipmentCargoSpaceRepository repository =
            mock(EquipmentCargoSpaceRepository.class);

    private LoadingPreviewRequest request(int quantity) {

        return new LoadingPreviewRequest(
                spaceId,
                List.of(
                        new LoadingPreviewRequest.CargoItem(
                                UUID.randomUUID(),
                                "Budget Enforcement Cargo",
                                quantity,
                                100,
                                100,
                                100,
                                1000L
                        )
                )
        );
    }

    private CargoSpaceSpecifications space() {

        return new CargoSpaceSpecifications(
                CargoSpaceType.ENCLOSED,
                10000,
                10000,
                1000L
        );
    }

    private LoadingPreviewService service(long maximumWork) {

        return new LoadingPreviewService(
                repository,
                1000,
                maximumWork
        );
    }

    private void assertBudgetExhausted(
            LoadingPreviewResponse response,
            long expectedWork
    ) {

        assertEquals(
                "INDETERMINATE",
                response.status()
        );

        assertTrue(response.placements().isEmpty());

        assertTrue(
                response.reason().contains(
                        "Placement computational work budget exhausted"
                ),
                response.reason()
        );

        assertTrue(
                response.reason().contains(
                        "after " + expectedWork + " operations"
                ),
                response.reason()
        );
    }

    @Test
    void exhaustsBudgetDuringCandidateGeneration() {

        var response = service(5).previewResolved(
                request(10),
                space()
        );

        assertBudgetExhausted(response, 5);
    }

    @Test
    void exhaustsBudgetDuringInternalCollisionValidation() {

        var response = service(20).previewResolved(
                request(10),
                space()
        );

        assertBudgetExhausted(response, 20);
    }

    @Test
    void exhaustsBudgetDuringIndependentValidation() {

        var response = service(75).previewResolved(
                request(10),
                space()
        );

        assertBudgetExhausted(response, 75);
    }

    @Test
    void rejectsWorkOneOperationBeyondBudget() {

        var response = service(99).previewResolved(
                request(10),
                space()
        );

        assertBudgetExhausted(response, 99);
    }

    @Test
    void acceptsExactComputationalBudget() {

        var response = service(100).previewResolved(
                request(10),
                space()
        );

        assertEquals("VALID", response.status());
        assertEquals(10, response.placements().size());
    }

    @Test
    void acceptsWorkBelowComputationalBudget() {

        var response = service(101).previewResolved(
                request(10),
                space()
        );

        assertEquals("VALID", response.status());
        assertEquals(10, response.placements().size());
    }

    @Test
    void createsIndependentBudgetForEveryRequest() {

        var service = service(100);

        var first = service.previewResolved(
                request(10),
                space()
        );

        var second = service.previewResolved(
                request(10),
                space()
        );

        assertEquals("VALID", first.status());
        assertEquals("VALID", second.status());

        assertEquals(10, first.placements().size());
        assertEquals(10, second.placements().size());
    }

    @Test
    void exhaustedRequestDoesNotAffectSubsequentRequest() {

        var service = service(100);

        var exhausted = service.previewResolved(
                request(11),
                space()
        );

        assertBudgetExhausted(exhausted, 100);

        var successful = service.previewResolved(
                request(10),
                space()
        );

        assertEquals("VALID", successful.status());
        assertEquals(10, successful.placements().size());
    }

    @Test
    void preservesMathematicalRejectionWithMinimalBudget() {

        var smallSpace = new CargoSpaceSpecifications(
                CargoSpaceType.ENCLOSED,
                100,
                100,
                100L
        );

        var response = service(1).previewResolved(
                request(10),
                smallSpace
        );

        assertEquals("NOT_PLACED", response.status());

        assertTrue(response.placements().isEmpty());

        assertTrue(
                response.reason().contains(
                        "Required cargo floor area exceeds"
                ),
                response.reason()
        );
    }

    @Test
    void preservesModeledQuantityLimit() {

        var service = new LoadingPreviewService(
                repository,
                5,
                100
        );

        var response = service.previewResolved(
                request(10),
                space()
        );

        assertEquals("INDETERMINATE", response.status());

        assertTrue(response.placements().isEmpty());

        assertTrue(
                response.reason().contains(
                        "Placement modeling limit exceeded"
                )
        );
    }

    @Test
    void rejectsZeroWorkBudget() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service(0)
        );
    }

    @Test
    void rejectsNegativeWorkBudget() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service(-1)
        );
    }
}