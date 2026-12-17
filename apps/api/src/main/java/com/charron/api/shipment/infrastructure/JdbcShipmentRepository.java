package com.charron.api.shipment.infrastructure;

import com.charron.api.shipment.application.ShipmentRepository;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcShipmentRepository
        implements ShipmentRepository {

    private static final int MAX_PAGE_SIZE = 100;

    private final JdbcTemplate jdbcTemplate;

    public JdbcShipmentRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    // ========================================================
    // Shipment aggregate persistence
    // ========================================================

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(
            UUID organizationId,
            Shipment shipment
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                shipment,
                "Shipment is required"
        );

        if (!organizationId.equals(shipment.organizationId())) {

            throw new IllegalArgumentException(
                    "Shipment organization does not match "
                            + "the persistence organization"
            );
        }

        if (shipment.demandRevision() != 0L) {

            throw new IllegalArgumentException(
                    "New shipments must begin with revision zero"
            );
        }

        int inserted = jdbcTemplate.update("""
                INSERT INTO public.shipments (
                    id,
                    organization_id,
                    reference,
                    origin_location_id,
                    destination_location_id,
                    available_for_pickup_at,
                    delivery_window_start,
                    delivery_window_end,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,

                shipment.id(),
                organizationId,
                shipment.reference(),
                shipment.originLocationId(),
                shipment.destinationLocationId(),

                OffsetDateTime.ofInstant(
                        shipment.availableForPickupAt(),
                        ZoneOffset.UTC
                ),

                OffsetDateTime.ofInstant(
                        shipment.deliveryWindowStart(),
                        ZoneOffset.UTC
                ),

                OffsetDateTime.ofInstant(
                        shipment.deliveryWindowEnd(),
                        ZoneOffset.UTC
                ),

                shipment.status().name(),

                OffsetDateTime.ofInstant(
                        shipment.createdAt(),
                        ZoneOffset.UTC
                ),

                OffsetDateTime.ofInstant(
                        shipment.updatedAt(),
                        ZoneOffset.UTC
                )
        );

        if (inserted != 1) {

            throw new IllegalStateException(
                    "Expected exactly one shipment insertion"
            );
        }

        for (ShipmentCargo line : shipment.cargo()) {

            insertCargoLine(
                    organizationId,
                    shipment.id(),
                    line
            );
        }
    }

    private void insertCargoLine(
            UUID organizationId,
            UUID shipmentId,
            ShipmentCargo line
    ) {

        int inserted = jdbcTemplate.update("""
                INSERT INTO public.shipment_cargo (
                    id,
                    organization_id,
                    shipment_id,
                    cargo_id,
                    quantity
                )
                VALUES (?, ?, ?, ?, ?)
                """,

                line.id(),
                organizationId,
                shipmentId,
                line.cargoId(),
                line.quantity()
        );

        if (inserted != 1) {

            throw new IllegalStateException(
                    "Expected exactly one shipment cargo insertion"
            );
        }
    }

    // ========================================================
    // Individual shipment retrieval
    // ========================================================

    @Override
    public Optional<Shipment> findById(
            UUID organizationId,
            UUID shipmentId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                shipmentId,
                "Shipment ID is required"
        );

        List<Shipment> shipments = jdbcTemplate.query("""
                SELECT
                    shipment.id AS shipment_id,
                    shipment.organization_id,
                    shipment.reference,
                    shipment.origin_location_id,
                    shipment.destination_location_id,
                    shipment.available_for_pickup_at,
                    shipment.delivery_window_start,
                    shipment.delivery_window_end,
                    shipment.status,
                    shipment.demand_revision,
                    shipment.created_at,
                    shipment.updated_at,
                    line.id AS cargo_line_id,
                    line.cargo_id,
                    line.quantity
                FROM public.shipments shipment
                LEFT JOIN public.shipment_cargo line
                    ON line.organization_id =
                        shipment.organization_id
                    AND line.shipment_id = shipment.id
                WHERE shipment.organization_id = ?
                  AND shipment.id = ?
                ORDER BY line.id
                """,

                JdbcShipmentRepository::readShipments,

                organizationId,
                shipmentId
        );

        return shipments.stream().findFirst();
    }

    // ========================================================
    // Shipment aggregate locking
    // ========================================================

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Shipment> findByIdForUpdate(
            UUID organizationId,
            UUID shipmentId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                shipmentId,
                "Shipment ID is required"
        );

        List<UUID> locked = jdbcTemplate.query("""
                SELECT id
                FROM public.shipments
                WHERE organization_id = ?
                  AND id = ?
                FOR UPDATE
                """,

                (rs, rowNum) ->
                        rs.getObject("id", UUID.class),

                organizationId,
                shipmentId
        );

        if (locked.isEmpty()) {

            return Optional.empty();
        }

        return findById(
                organizationId,
                shipmentId
        );
    }

    // ========================================================
    // Shipment aggregate modification
    // ========================================================

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean update(
            UUID organizationId,
            Shipment current,
            Shipment replacement
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                current,
                "Current shipment is required"
        );

        Objects.requireNonNull(
                replacement,
                "Replacement shipment is required"
        );

        if (!organizationId.equals(current.organizationId())
                || !organizationId.equals(
                        replacement.organizationId()
                )) {

            throw new IllegalArgumentException(
                    "Shipment organization does not match "
                            + "the persistence organization"
            );
        }

        if (!current.id().equals(replacement.id())) {

            throw new IllegalArgumentException(
                    "Shipment identity cannot change"
            );
        }

        if (!current.createdAt().equals(
                replacement.createdAt()
        )) {

            throw new IllegalArgumentException(
                    "Shipment creation timestamp cannot change"
            );
        }

        if (current.demandRevision()
                != replacement.demandRevision()) {

            throw new IllegalArgumentException(
                    "Replacement shipment must preserve "
                            + "the expected demand revision"
            );
        }

        if (current.status() != ShipmentStatus.PENDING
                || replacement.status()
                    != ShipmentStatus.PENDING) {

            throw new IllegalArgumentException(
                    "Only pending shipments can be modified"
            );
        }

        if (replacement.cargo().isEmpty()) {

            throw new IllegalArgumentException(
                    "Shipment must contain at least one cargo type"
            );
        }

        if (replacement.updatedAt().isBefore(
                current.updatedAt()
        )) {

            throw new IllegalArgumentException(
                    "Shipment update timestamp cannot move backwards"
            );
        }

        Map<UUID, ShipmentCargo> existing =
                new LinkedHashMap<>();

        Map<UUID, ShipmentCargo> desired =
                new LinkedHashMap<>();

        for (ShipmentCargo line : current.cargo()) {

            existing.put(
                    line.cargoId(),
                    line
            );
        }

        for (ShipmentCargo line : replacement.cargo()) {

            ShipmentCargo previous =
                    existing.get(line.cargoId());

            if (previous != null
                    && !previous.id().equals(line.id())) {

                throw new IllegalArgumentException(
                        "Existing shipment cargo line identity "
                                + "cannot change"
                );
            }

            desired.put(
                    line.cargoId(),
                    line
            );
        }

        // Update the header only against the expected
        // revision and lifecycle state.

        int updated = jdbcTemplate.update("""
                UPDATE public.shipments
                SET reference = ?,
                    origin_location_id = ?,
                    destination_location_id = ?,
                    available_for_pickup_at = ?,
                    delivery_window_start = ?,
                    delivery_window_end = ?,
                    updated_at = GREATEST(updated_at, ?)
                WHERE organization_id = ?
                  AND id = ?
                  AND status = 'PENDING'
                  AND demand_revision = ?
                """,

                replacement.reference(),
                replacement.originLocationId(),
                replacement.destinationLocationId(),

                OffsetDateTime.ofInstant(
                        replacement.availableForPickupAt(),
                        ZoneOffset.UTC
                ),

                OffsetDateTime.ofInstant(
                        replacement.deliveryWindowStart(),
                        ZoneOffset.UTC
                ),

                OffsetDateTime.ofInstant(
                        replacement.deliveryWindowEnd(),
                        ZoneOffset.UTC
                ),

                OffsetDateTime.ofInstant(
                        replacement.updatedAt(),
                        ZoneOffset.UTC
                ),

                organizationId,
                current.id(),
                current.demandRevision()
        );

        if (updated != 1) {

            return false;
        }

        // Remove cargo no longer requested.

        for (ShipmentCargo previous : existing.values()) {

            if (!desired.containsKey(previous.cargoId())) {

                deleteCargoLine(
                        organizationId,
                        current.id(),
                        previous
                );
            }
        }

        // Insert new cargo or update changed quantities.

        for (ShipmentCargo line : desired.values()) {

            ShipmentCargo previous =
                    existing.get(line.cargoId());

            if (previous == null) {

                insertCargoLine(
                        organizationId,
                        current.id(),
                        line
                );

            } else if (previous.quantity() != line.quantity()) {

                updateCargoQuantity(
                        organizationId,
                        current.id(),
                        previous,
                        line.quantity()
                );
            }
        }

        return true;
    }

    private void deleteCargoLine(
            UUID organizationId,
            UUID shipmentId,
            ShipmentCargo previous
    ) {

        int deleted = jdbcTemplate.update("""
                DELETE FROM public.shipment_cargo
                WHERE organization_id = ?
                  AND shipment_id = ?
                  AND id = ?
                  AND cargo_id = ?
                  AND quantity = ?
                """,

                organizationId,
                shipmentId,
                previous.id(),
                previous.cargoId(),
                previous.quantity()
        );

        if (deleted != 1) {

            throw new IllegalStateException(
                    "Expected exactly one shipment cargo deletion"
            );
        }
    }

    private void updateCargoQuantity(
            UUID organizationId,
            UUID shipmentId,
            ShipmentCargo previous,
            int quantity
    ) {

        int updated = jdbcTemplate.update("""
                UPDATE public.shipment_cargo
                SET quantity = ?
                WHERE organization_id = ?
                  AND shipment_id = ?
                  AND id = ?
                  AND cargo_id = ?
                  AND quantity = ?
                """,

                quantity,
                organizationId,
                shipmentId,
                previous.id(),
                previous.cargoId(),
                previous.quantity()
        );

        if (updated != 1) {

            throw new IllegalStateException(
                    "Expected exactly one shipment cargo update"
            );
        }
    }

    // ========================================================
    // Shipment cancellation
    // ========================================================

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean cancel(
            UUID organizationId,
            UUID shipmentId,
            long expectedDemandRevision,
            Instant updatedAt
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                shipmentId,
                "Shipment ID is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Shipment update timestamp is required"
        );

        if (expectedDemandRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected demand revision cannot be negative"
            );
        }

        int updated = jdbcTemplate.update("""
                UPDATE public.shipments
                SET status = 'CANCELLED',
                    updated_at = GREATEST(updated_at, ?)
                WHERE organization_id = ?
                  AND id = ?
                  AND status = 'PENDING'
                  AND demand_revision = ?
                """,

                OffsetDateTime.ofInstant(
                        updatedAt,
                        ZoneOffset.UTC
                ),

                organizationId,
                shipmentId,
                expectedDemandRevision
        );

        return updated == 1;
    }

    // ========================================================
    // Paginated shipment retrieval
    // ========================================================

    @Override
    public List<Shipment> findPage(
            UUID organizationId,
            Optional<ShipmentStatus> status,
            Optional<String> reference,
            int limit,
            long offset
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                status,
                "Shipment status filter is required"
        );

        if (limit < 1 || limit > MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(
                    "Shipment page size must be between 1 and "
                            + MAX_PAGE_SIZE
            );
        }

        if (offset < 0) {

            throw new IllegalArgumentException(
                    "Shipment page offset cannot be negative"
            );
        }

        Objects.requireNonNull(
                reference,
                "Shipment reference filter is required"
        );

        String referenceValue = reference
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .orElse(null);

        if (referenceValue != null
                && referenceValue.codePointCount(
                        0,
                        referenceValue.length()
                ) > 100) {

            throw new IllegalArgumentException(
                    "Shipment reference filter must not "
                            + "exceed 100 characters"
            );
        }

        String statusValue = status
                .map(ShipmentStatus::name)
                .orElse(null);

        return jdbcTemplate.query("""
                WITH shipment_page AS (
                    SELECT
                        id,
                        organization_id,
                        reference,
                        origin_location_id,
                        destination_location_id,
                        available_for_pickup_at,
                        delivery_window_start,
                        delivery_window_end,
                        status,
                        demand_revision,
                        created_at,
                        updated_at
                    FROM public.shipments
                    WHERE organization_id = ?
                      AND (
                          CAST(? AS VARCHAR) IS NULL
                          OR status = ?
                      )
                      AND (
                          CAST(? AS TEXT) IS NULL
                          OR strpos(
                              lower(reference),
                              lower(CAST(? AS TEXT))
                          ) > 0
                      )
                    ORDER BY created_at DESC, id DESC
                    LIMIT ?
                    OFFSET ?
                )
                SELECT
                    shipment.id AS shipment_id,
                    shipment.organization_id,
                    shipment.reference,
                    shipment.origin_location_id,
                    shipment.destination_location_id,
                    shipment.available_for_pickup_at,
                    shipment.delivery_window_start,
                    shipment.delivery_window_end,
                    shipment.status,
                    shipment.demand_revision,
                    shipment.created_at,
                    shipment.updated_at,
                    line.id AS cargo_line_id,
                    line.cargo_id,
                    line.quantity
                FROM shipment_page shipment
                LEFT JOIN public.shipment_cargo line
                    ON line.organization_id =
                        shipment.organization_id
                    AND line.shipment_id = shipment.id
                ORDER BY
                    shipment.created_at DESC,
                    shipment.id DESC,
                    line.id
                """,

                JdbcShipmentRepository::readShipments,

                organizationId,
                statusValue,
                statusValue,
                referenceValue,
                referenceValue,
                limit,
                offset
        );
    }

    // ========================================================
    // Aggregate reconstruction
    // ========================================================

    private static List<Shipment> readShipments(
            ResultSet resultSet
    ) throws SQLException {

        Map<UUID, ShipmentAccumulator> shipments =
                new LinkedHashMap<>();

        while (resultSet.next()) {

            UUID shipmentId = resultSet.getObject(
                    "shipment_id",
                    UUID.class
            );

            ShipmentAccumulator accumulator =
                    shipments.get(shipmentId);

            if (accumulator == null) {

                accumulator = readShipmentHeader(resultSet);

                shipments.put(
                        shipmentId,
                        accumulator
                );
            }

            UUID cargoLineId = resultSet.getObject(
                    "cargo_line_id",
                    UUID.class
            );

            if (cargoLineId != null) {

                accumulator.cargo().add(
                        new ShipmentCargo(
                                cargoLineId,
                                resultSet.getObject(
                                        "cargo_id",
                                        UUID.class
                                ),
                                resultSet.getInt("quantity")
                        )
                );
            }
        }

        return shipments.values()
                .stream()
                .map(ShipmentAccumulator::toShipment)
                .toList();
    }

    private static ShipmentAccumulator readShipmentHeader(
            ResultSet resultSet
    ) throws SQLException {

        return new ShipmentAccumulator(

                resultSet.getObject(
                        "shipment_id",
                        UUID.class
                ),

                resultSet.getObject(
                        "organization_id",
                        UUID.class
                ),

                resultSet.getString("reference"),

                resultSet.getObject(
                        "origin_location_id",
                        UUID.class
                ),

                resultSet.getObject(
                        "destination_location_id",
                        UUID.class
                ),

                readInstant(
                        resultSet,
                        "available_for_pickup_at"
                ),

                readInstant(
                        resultSet,
                        "delivery_window_start"
                ),

                readInstant(
                        resultSet,
                        "delivery_window_end"
                ),

                ShipmentStatus.valueOf(
                        resultSet.getString("status")
                ),

                resultSet.getLong("demand_revision"),

                readInstant(
                        resultSet,
                        "created_at"
                ),

                readInstant(
                        resultSet,
                        "updated_at"
                ),

                new ArrayList<>()
        );
    }

    private static Instant readInstant(
            ResultSet resultSet,
            String column
    ) throws SQLException {

        return resultSet.getObject(
                column,
                OffsetDateTime.class
        ).toInstant();
    }

    // ========================================================
    // Internal reconstruction state
    // ========================================================

    private record ShipmentAccumulator(

            UUID id,
            UUID organizationId,
            String reference,

            UUID originLocationId,
            UUID destinationLocationId,

            Instant availableForPickupAt,
            Instant deliveryWindowStart,
            Instant deliveryWindowEnd,

            ShipmentStatus status,

            long demandRevision,

            Instant createdAt,
            Instant updatedAt,

            List<ShipmentCargo> cargo

    ) {

        private Shipment toShipment() {

            return new Shipment(

                    id,
                    organizationId,
                    reference,

                    originLocationId,
                    destinationLocationId,

                    availableForPickupAt,
                    deliveryWindowStart,
                    deliveryWindowEnd,

                    status,
                    demandRevision,
                    cargo,

                    createdAt,
                    updatedAt
            );
        }
    }
}