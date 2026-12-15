package com.charron.api.operations.application;

import com.charron.api.location.infrastructure.H3SpatialIndex;
import com.charron.api.operations.domain.DestinationDemand;
import com.charron.api.operations.domain.SpatialDemandCell;
import com.charron.api.operations.domain.SpatialDemandSnapshot;
import com.charron.api.operations.domain.SpatialDemandQuery;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class SpatialDemandService {

    private final DestinationDemandRepository repository;

    private final H3SpatialIndex spatialIndex;

    public SpatialDemandService(
            DestinationDemandRepository repository,
            H3SpatialIndex spatialIndex
    ) {

        this.repository = Objects.requireNonNull(
                repository,
                "Destination demand repository is required"
        );

        this.spatialIndex = Objects.requireNonNull(
                spatialIndex,
                "H3 spatial index is required"
        );
    }

    public SpatialDemandSnapshot analyze(
            UUID organizationId,
            Instant windowStart,
            Instant windowEnd,
            int resolution
    ) {

        return analyze(
                organizationId,
                new SpatialDemandQuery(
                        windowStart,
                        windowEnd,
                        resolution
                )
        );
    }

    public SpatialDemandSnapshot analyze(
            UUID organizationId,
            SpatialDemandQuery query
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                query,
                "Spatial demand query is required"
        );

        Instant windowStart = query.windowStart();

        Instant windowEnd = query.windowEnd();

        int resolution = query.resolution();

        List<DestinationDemand> locations =
                repository.findPendingDemand(
                        organizationId,
                        windowStart,
                        windowEnd
                );

        Map<String, CellAccumulator> accumulators =
                new TreeMap<>();

        long totalShipments = 0L;

        int activeDestinations = 0;

        for (DestinationDemand location : locations) {

            if (location.shipmentCount() == 0L) {
                continue;
            }

            String cellId = spatialIndex.cell(
                    location.coordinates(),
                    resolution
            );

            accumulators.computeIfAbsent(
                    cellId,
                    ignored -> new CellAccumulator()
            ).add(location.shipmentCount());

            totalShipments = Math.addExact(
                    totalShipments,
                    location.shipmentCount()
            );

            activeDestinations = Math.incrementExact(
                    activeDestinations
            );
        }

        List<SpatialDemandCell> cells =
                accumulators.entrySet()
                        .stream()
                        .map(entry -> new SpatialDemandCell(
                                entry.getKey(),
                                resolution,
                                entry.getValue().shipmentCount,
                                entry.getValue().destinationCount,
                                spatialIndex.boundary(
                                        entry.getKey()
                                )
                        ))
                        .toList();

        return new SpatialDemandSnapshot(
                windowStart,
                windowEnd,
                resolution,
                totalShipments,
                locations.size(),
                activeDestinations,
                locations,
                cells
        );
    }

    private static final class CellAccumulator {

        private long shipmentCount;

        private int destinationCount;

        private void add(long shipments) {

            shipmentCount = Math.addExact(
                    shipmentCount,
                    shipments
            );

            destinationCount = Math.incrementExact(
                    destinationCount
            );
        }
    }
}