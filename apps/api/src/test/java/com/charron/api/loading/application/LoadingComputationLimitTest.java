package com.charron.api.loading.application;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.loading.web.LoadingPreviewRequest;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class LoadingComputationLimitTest {

    private final UUID spaceId = UUID.randomUUID();

    private final EquipmentCargoSpaceRepository repository =
            mock(EquipmentCargoSpaceRepository.class);

    private LoadingPreviewRequest.CargoItem item(int quantity) {

        return new LoadingPreviewRequest.CargoItem(
                UUID.randomUUID(),
                "Computation Limit Test Cargo",
                quantity,
                100,
                100,
                100,
                1000L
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

    private LoadingPreviewRequest request(
            LoadingPreviewRequest.CargoItem... items
    ) {

        return new LoadingPreviewRequest(
                spaceId,
                List.of(items)
        );
    }

    @Test
    void permitsQuantityBelowConfiguredLimit() {

        var service = new LoadingPreviewService(
                repository,
                10
        );

        var response = service.previewResolved(
                request(item(9)),
                space()
        );

        assertEquals("VALID", response.status());
        assertEquals(9, response.placements().size());
    }

    @Test
    void permitsQuantityAtConfiguredLimit() {

        var service = new LoadingPreviewService(
                repository,
                10
        );

        var response = service.previewResolved(
                request(item(10)),
                space()
        );

        assertEquals("VALID", response.status());
        assertEquals(10, response.placements().size());
    }

    @Test
    void reportsIndeterminateAboveConfiguredLimit() {

        var service = new LoadingPreviewService(
                repository,
                10
        );

        var response = service.previewResolved(
                request(item(11)),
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
    void appliesLimitAcrossAllCargoLines() {

        var service = new LoadingPreviewService(
                repository,
                10
        );

        var response = service.previewResolved(
                request(
                        item(6),
                        item(5)
                ),
                space()
        );

        assertEquals("INDETERMINATE", response.status());
        assertTrue(response.placements().isEmpty());
    }

    @Test
    void permitsAggregateQuantityAtLimit() {

        var service = new LoadingPreviewService(
                repository,
                10
        );

        var response = service.previewResolved(
                request(
                        item(6),
                        item(4)
                ),
                space()
        );

        assertEquals("VALID", response.status());
        assertEquals(10, response.placements().size());
    }

    @Test
    void preservesMathematicalRejectionBeforeModelingLimit() {

        var service = new LoadingPreviewService(
                repository,
                10
        );

        var smallSpace = new CargoSpaceSpecifications(
                CargoSpaceType.ENCLOSED,
                100,
                100,
                100L
        );

        var response = service.previewResolved(
                request(item(11)),
                smallSpace
        );

        assertEquals("NOT_PLACED", response.status());
        assertTrue(response.placements().isEmpty());

        assertTrue(
                response.reason().contains(
                        "Required cargo floor area exceeds"
                )
        );
    }

    @Test
    void enforcesDefaultLimit() {

        var service = new LoadingPreviewService(repository);

        var response = service.previewResolved(
                request(item(1001)),
                space()
        );

        assertEquals("INDETERMINATE", response.status());

        assertTrue(
                response.reason().contains("1000")
        );
    }

    @Test
    void rejectsZeroConfiguredLimit() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new LoadingPreviewService(
                        repository,
                        0
                )
        );
    }

    @Test
    void rejectsNegativeConfiguredLimit() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new LoadingPreviewService(
                        repository,
                        -1
                )
        );
    }
}