package com.charron.api.shipment.application;

import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShipmentRepository {

    void insert(
            UUID organizationId,
            Shipment shipment
    );

    Optional<Shipment> findById(
            UUID organizationId,
            UUID shipmentId
    );

    Optional<Shipment> findByIdForUpdate(
            UUID organizationId,
            UUID shipmentId
    );

    boolean update(
            UUID organizationId,
            Shipment current,
            Shipment replacement
    );

    boolean cancel(
            UUID organizationId,
            UUID shipmentId,
            long expectedDemandRevision,
            Instant updatedAt
    );

    List<Shipment> findPage(
            UUID organizationId,
            Optional<ShipmentStatus> status,
            Optional<String> reference,
            int limit,
            long offset
    );
}