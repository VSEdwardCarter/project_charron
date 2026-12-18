package com.charron.api.shipment.application;

import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryPopulation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShipmentGeographicRepository {

    int MAX_QUERY_ROWS = 10_001;

    Optional<ShipmentGeographicDiscoveryPopulation> findDiscoveryPopulation(
            UUID organizationId,
            UUID referenceShipmentId,
            Instant windowStart,
            Instant windowEnd,
            int limit
    );

    Optional<PendingShipmentGeographicSnapshot> findPendingById(
            UUID organizationId,
            UUID shipmentId
    );

    List<PendingShipmentGeographicSnapshot> findPendingCandidates(
            UUID organizationId,
            UUID referenceShipmentId,
            Instant windowStart,
            Instant windowEnd,
            int limit
    );
}