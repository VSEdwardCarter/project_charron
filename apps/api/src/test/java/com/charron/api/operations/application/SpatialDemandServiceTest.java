package com.charron.api.operations.application;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;
import com.charron.api.location.infrastructure.H3SpatialIndex;
import com.charron.api.operations.domain.DestinationDemand;
import com.charron.api.operations.domain.SpatialDemandSnapshot;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SpatialDemandServiceTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final Instant WINDOW_START =
            Instant.parse("2027-01-04T00:00:00Z");

    private static final Instant WINDOW_END =
            Instant.parse("2027-01-11T00:00:00Z");

    private DestinationDemandRepository repository;

    private H3SpatialIndex spatialIndex;

    private SpatialDemandService service;

    @BeforeEach
    void setUp() {

        repository = mock(
                DestinationDemandRepository.class
        );

        spatialIndex = new H3SpatialIndex();

        service = new SpatialDemandService(
                repository,
                spatialIndex
        );
    }

    @Test
    void destinationsInSameCellAggregateTogether() {

        DestinationDemand first = destination(
                "Customer A",
                39.7392,
                -104.9903,
                12
        );

        DestinationDemand second = destination(
                "Customer B",
                39.7392,
                -104.9903,
                8
        );

        provideLocations(List.of(first, second));

        SpatialDemandSnapshot snapshot = analyze(7);

        assertEquals(20L, snapshot.totalShipments());
        assertEquals(2, snapshot.totalLocations());
        assertEquals(2, snapshot.activeDestinations());
        assertEquals(1, snapshot.cells().size());

        var cell = snapshot.cells().getFirst();

        assertEquals(20L, cell.shipmentCount());
        assertEquals(2, cell.destinationCount());
        assertEquals(7, cell.resolution());

        assertEquals(
                spatialIndex.cell(first.coordinates(), 7),
                cell.cellId()
        );

        assertEquals(
                spatialIndex.boundary(cell.cellId()),
                cell.boundary()
        );
    }

    @Test
    void geographicallySeparatedDestinationsUseDifferentCells() {

        provideLocations(List.of(
                destination(
                        "Denver Customer",
                        39.7392,
                        -104.9903,
                        25
                ),
                destination(
                        "Grand Junction Customer",
                        39.0639,
                        -108.5506,
                        15
                )
        ));

        SpatialDemandSnapshot snapshot = analyze(7);

        assertEquals(40L, snapshot.totalShipments());
        assertEquals(2, snapshot.activeDestinations());
        assertEquals(2, snapshot.cells().size());

        assertNotEquals(
                snapshot.cells().get(0).cellId(),
                snapshot.cells().get(1).cellId()
        );
    }

    @Test
    void outboundOnlyLocationsRemainVisibleWithoutCreatingCells() {

        DestinationDemand distributionCenter =
                new DestinationDemand(
                        UUID.randomUUID(),
                        "Distribution Center",
                        LocationType.DISTRIBUTION_CENTER,
                        new GeographicCoordinates(
                                39.7392,
                                -104.9903
                        ),
                        0,
                        10
                );

        DestinationDemand customer =
                new DestinationDemand(
                        UUID.randomUUID(),
                        "Customer",
                        LocationType.CUSTOMER_SITE,
                        new GeographicCoordinates(
                                38.8339,
                                -104.8214
                        ),
                        10,
                        0
                );

        provideLocations(
                List.of(distributionCenter, customer)
        );

        SpatialDemandSnapshot snapshot = analyze(7);

        assertEquals(2, snapshot.totalLocations());
        assertEquals(1, snapshot.activeDestinations());
        assertEquals(10L, snapshot.totalShipments());
        assertEquals(1, snapshot.cells().size());

        assertTrue(
                snapshot.locations()
                        .contains(distributionCenter)
        );

        assertEquals(
                spatialIndex.cell(customer.coordinates(), 7),
                snapshot.cells().getFirst().cellId()
        );
    }

    @Test
    void unbalancedOutboundDemandIsRejected() {

        provideLocations(List.of(
                new DestinationDemand(
                        UUID.randomUUID(),
                        "Unbalanced Customer",
                        LocationType.CUSTOMER_SITE,
                        new GeographicCoordinates(
                                39.7392,
                                -104.9903
                        ),
                        10,
                        9
                )
        ));

        assertThrows(
                IllegalArgumentException.class,
                () -> analyze(7)
        );
    }

    @Test
    void negativeOutboundDemandIsRejected() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DestinationDemand(
                        UUID.randomUUID(),
                        "Invalid Location",
                        LocationType.CUSTOMER_SITE,
                        new GeographicCoordinates(
                                39.7392,
                                -104.9903
                        ),
                        0,
                        -1
                )
        );
    }

    @Test
    void locationsWithoutDemandProduceNoCells() {

        provideLocations(List.of(
                destination(
                        "Inactive Customer",
                        39.7392,
                        -104.9903,
                        0
                )
        ));

        SpatialDemandSnapshot snapshot = analyze(7);

        assertEquals(1, snapshot.totalLocations());
        assertEquals(0, snapshot.activeDestinations());
        assertEquals(0L, snapshot.totalShipments());

        assertTrue(snapshot.cells().isEmpty());
        assertFalse(snapshot.locations().isEmpty());
    }

    @Test
    void emptyWorkspaceProducesEmptySnapshot() {

        provideLocations(List.of());

        SpatialDemandSnapshot snapshot = analyze(7);

        assertEquals(0L, snapshot.totalShipments());
        assertEquals(0, snapshot.totalLocations());
        assertEquals(0, snapshot.activeDestinations());

        assertTrue(snapshot.locations().isEmpty());
        assertTrue(snapshot.cells().isEmpty());
    }

    @Test
    void changingResolutionPreservesShipmentTotals() {

        provideLocations(List.of(
                destination(
                        "Customer A",
                        39.7392,
                        -104.9903,
                        12
                ),
                destination(
                        "Customer B",
                        39.7393,
                        -104.9904,
                        18
                ),
                destination(
                        "Customer C",
                        38.8339,
                        -104.8214,
                        30
                ),
                destination(
                        "Inactive Customer",
                        40.5853,
                        -105.0844,
                        0
                )
        ));

        for (int resolution = 0;
             resolution <= 15;
             resolution++) {

            SpatialDemandSnapshot snapshot =
                    analyze(resolution);

            assertEquals(
                    60L,
                    snapshot.totalShipments()
            );

            assertEquals(
                    4,
                    snapshot.totalLocations()
            );

            assertEquals(
                    3,
                    snapshot.activeDestinations()
            );

            assertEquals(
                    resolution,
                    snapshot.resolution()
            );

            assertEquals(
                    60L,
                    snapshot.cells()
                            .stream()
                            .mapToLong(
                                    cell -> cell.shipmentCount()
                            )
                            .sum()
            );

            assertTrue(
                    snapshot.cells()
                            .stream()
                            .allMatch(
                                    cell ->
                                            cell.boundary().size() >= 3
                            )
            );
        }
    }

    @Test
    void higherResolutionSeparatesNearbyDestinations() {

        provideLocations(List.of(
                destination(
                        "Customer A",
                        39.7392,
                        -104.9903,
                        12
                ),
                destination(
                        "Customer B",
                        39.7393,
                        -104.9904,
                        18
                )
        ));

        SpatialDemandSnapshot coarse = analyze(3);

        SpatialDemandSnapshot fine = analyze(15);

        assertEquals(1, coarse.cells().size());
        assertEquals(2, fine.cells().size());

        assertEquals(
                coarse.totalShipments(),
                fine.totalShipments()
        );
    }

    @Test
    void analysisExecutesExactlyOneRepositoryQuery() {

        provideLocations(List.of(
                destination(
                        "Customer",
                        39.7392,
                        -104.9903,
                        10
                )
        ));

        analyze(7);

        verify(repository, times(1))
                .findPendingDemand(
                        ORGANIZATION_ID,
                        WINDOW_START,
                        WINDOW_END
                );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void invalidResolutionIsRejectedBeforeDatabaseAccess() {

        for (int resolution : new int[]{-1, 16}) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> analyze(resolution)
            );
        }

        verifyNoInteractions(repository);
    }

    @Test
    void invalidWindowIsRejectedBeforeDatabaseAccess() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.analyze(
                        ORGANIZATION_ID,
                        WINDOW_END,
                        WINDOW_START,
                        7
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.analyze(
                        ORGANIZATION_ID,
                        WINDOW_START,
                        WINDOW_START,
                        7
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void excessiveWindowIsRejectedBeforeDatabaseAccess() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.analyze(
                        ORGANIZATION_ID,
                        WINDOW_START,
                        WINDOW_START.plus(
                                367,
                                ChronoUnit.DAYS
                        ),
                        7
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void maximumSupportedWindowIsAccepted() {

        Instant maximumEnd = WINDOW_START.plus(
                366,
                ChronoUnit.DAYS
        );

        when(repository.findPendingDemand(
                ORGANIZATION_ID,
                WINDOW_START,
                maximumEnd
        )).thenReturn(List.of());

        SpatialDemandSnapshot snapshot =
                service.analyze(
                        ORGANIZATION_ID,
                        WINDOW_START,
                        maximumEnd,
                        7
                );

        assertEquals(
                maximumEnd,
                snapshot.windowEnd()
        );
    }

    // ========================================================
    // Test helpers
    // ========================================================

    private DestinationDemand destination(
            String name,
            double latitude,
            double longitude,
            long shipmentCount
    ) {

        return new DestinationDemand(
                UUID.randomUUID(),
                name,
                LocationType.CUSTOMER_SITE,
                new GeographicCoordinates(
                        latitude,
                        longitude
                ),
                shipmentCount,
                shipmentCount
        );
    }

    private void provideLocations(
            List<DestinationDemand> locations
    ) {

        when(repository.findPendingDemand(
                ORGANIZATION_ID,
                WINDOW_START,
                WINDOW_END
        )).thenReturn(locations);
    }

    private SpatialDemandSnapshot analyze(
            int resolution
    ) {

        return service.analyze(
                ORGANIZATION_ID,
                WINDOW_START,
                WINDOW_END,
                resolution
        );
    }
}