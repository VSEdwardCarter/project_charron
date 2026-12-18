package com.charron.api.shipment.infrastructure;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.shipment.application.ShipmentGeographicRepository;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryPopulation;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;

@Repository
public class JdbcShipmentGeographicRepository
        implements ShipmentGeographicRepository {

    private static final String GEOGRAPHIC_SELECT = """
            SELECT
                shipment.organization_id,
                shipment.id AS shipment_id,
                shipment.reference,
                shipment.demand_revision,

                shipment.available_for_pickup_at,
                shipment.delivery_window_start,
                shipment.delivery_window_end,

                origin.id AS origin_location_id,
                origin.latitude AS origin_latitude,
                origin.longitude AS origin_longitude,
                origin.updated_at AS origin_updated_at,

                destination.id AS destination_location_id,
                destination.latitude AS destination_latitude,
                destination.longitude AS destination_longitude,
                destination.updated_at AS destination_updated_at

            FROM public.shipments shipment

            JOIN public.operational_locations origin
              ON origin.organization_id = shipment.organization_id
             AND origin.id = shipment.origin_location_id

            JOIN public.operational_locations destination
              ON destination.organization_id = shipment.organization_id
             AND destination.id = shipment.destination_location_id

            WHERE shipment.organization_id = ?
              AND shipment.status = 'PENDING'
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcShipmentGeographicRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    @Override
    public Optional<PendingShipmentGeographicSnapshot> findPendingById(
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

        List<PendingShipmentGeographicSnapshot> results =
                jdbcTemplate.query(

                        GEOGRAPHIC_SELECT + """
                                  AND shipment.id = ?
                                """,

                        this::mapSnapshot,

                        organizationId,

                        shipmentId
                );

        if (results.size() > 1) {

            throw new IllegalStateException(
                    "Expected at most one pending shipment"
            );
        }

        return results.stream().findFirst();
    }

    @Override
    public List<PendingShipmentGeographicSnapshot> findPendingCandidates(
            UUID organizationId,
            UUID referenceShipmentId,
            Instant windowStart,
            Instant windowEnd,
            int limit
    ) {

        validateCandidateQuery(
                organizationId,
                referenceShipmentId,
                windowStart,
                windowEnd,
                limit
        );

        return List.copyOf(
                jdbcTemplate.query(

                        GEOGRAPHIC_SELECT + """
                                  AND shipment.id <> ?
                                  AND shipment.delivery_window_start < ?
                                  AND shipment.delivery_window_end > ?

                                ORDER BY
                                    shipment.delivery_window_end,
                                    shipment.id

                                LIMIT ?
                                """,

                        this::mapSnapshot,

                        organizationId,

                        referenceShipmentId,

                        OffsetDateTime.ofInstant(
                                windowEnd,
                                ZoneOffset.UTC
                        ),

                        OffsetDateTime.ofInstant(
                                windowStart,
                                ZoneOffset.UTC
                        ),

                        limit
                )
        );
    }

    @Override
    public Optional<ShipmentGeographicDiscoveryPopulation>
    findDiscoveryPopulation(

            UUID organizationId,

            UUID referenceShipmentId,

            Instant windowStart,

            Instant windowEnd,

            int limit

    ) {

        validateCandidateQuery(
                organizationId,
                referenceShipmentId,
                windowStart,
                windowEnd,
                limit
        );

        String sql = """
                WITH reference_shipment AS (

                    %s

                      AND shipment.id = ?

                ),

                candidate_shipments AS (

                    %s

                      AND shipment.id <> ?
                      AND shipment.delivery_window_start < ?
                      AND shipment.delivery_window_end > ?

                      AND EXISTS (
                          SELECT 1
                          FROM reference_shipment
                      )

                    ORDER BY
                        shipment.delivery_window_end,
                        shipment.id

                    LIMIT ?

                ),

                discovery_population AS (

                    SELECT
                        TRUE AS reference_row,
                        reference_shipment.*
                    FROM reference_shipment

                    UNION ALL

                    SELECT
                        FALSE AS reference_row,
                        candidate_shipments.*
                    FROM candidate_shipments

                )

                SELECT

                    population.*,

                    policy.policy_revision,

                    policy.maximum_additional_distance_meters,

                    policy.maximum_relative_distance_increase_fraction,

                    policy.minimum_consolidation_distance_reduction_meters,

                    policy.maximum_empty_transfer_distance_meters

                FROM discovery_population population

                LEFT JOIN public.geographic_compatibility_policies policy
                  ON population.reference_row
                 AND policy.organization_id = population.organization_id

                ORDER BY
                    population.reference_row DESC,
                    population.delivery_window_end,
                    population.shipment_id

                """.formatted(
                        GEOGRAPHIC_SELECT,
                        GEOGRAPHIC_SELECT
                );

        return jdbcTemplate.query(

                sql,

                resultSet -> {

                    if (!resultSet.next()) {

                        return Optional.empty();
                    }

                    if (!resultSet.getBoolean("reference_row")) {

                        throw new IllegalStateException(
                                "Discovery population is missing "
                                        + "the reference shipment"
                        );
                    }

                    PendingShipmentGeographicSnapshot reference =
                            mapSnapshot(
                                    resultSet,
                                    0
                            );

                    GeographicCompatibilityPolicySnapshot policy =
                            mapPolicySnapshot(
                                    resultSet,
                                    organizationId
                            );

                    List<PendingShipmentGeographicSnapshot> candidates =
                            new ArrayList<>();

                    while (resultSet.next()) {

                        if (resultSet.getBoolean("reference_row")) {

                            throw new IllegalStateException(
                                    "Discovery population contains "
                                            + "multiple reference shipments"
                            );
                        }

                        candidates.add(
                                mapSnapshot(
                                        resultSet,
                                        candidates.size() + 1
                                )
                        );
                    }

                    return Optional.of(
                            new ShipmentGeographicDiscoveryPopulation(
                                    reference,
                                    policy,
                                    candidates
                            )
                    );
                },

                organizationId,

                referenceShipmentId,

                organizationId,

                referenceShipmentId,

                OffsetDateTime.ofInstant(
                        windowEnd,
                        ZoneOffset.UTC
                ),

                OffsetDateTime.ofInstant(
                        windowStart,
                        ZoneOffset.UTC
                ),

                limit
        );
    }

    private GeographicCompatibilityPolicySnapshot mapPolicySnapshot(
            ResultSet resultSet,
            UUID organizationId
    ) throws SQLException {

        long revision =
                resultSet.getLong("policy_revision");

        if (resultSet.wasNull()) {

            return GeographicCompatibilityPolicySnapshot
                    .unconfigured(organizationId);
        }

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(

                        organizationId,

                        optionalDouble(
                                resultSet,
                                "maximum_additional_distance_meters"
                        ),

                        optionalDouble(
                                resultSet,
                                "maximum_relative_distance_increase_fraction"
                        ),

                        optionalDouble(
                                resultSet,
                                "minimum_consolidation_distance_reduction_meters"
                        ),

                        optionalDouble(
                                resultSet,
                                "maximum_empty_transfer_distance_meters"
                        )
                );

        return new GeographicCompatibilityPolicySnapshot(
                policy,
                revision
        );
    }

    private static OptionalDouble optionalDouble(
            ResultSet resultSet,
            String column
    ) throws SQLException {

        double value = resultSet.getDouble(column);

        return resultSet.wasNull()
                ? OptionalDouble.empty()
                : OptionalDouble.of(value);
    }

    private static void validateCandidateQuery(

            UUID organizationId,

            UUID referenceShipmentId,

            Instant windowStart,

            Instant windowEnd,

            int limit

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                referenceShipmentId,
                "Reference shipment ID is required"
        );

        Objects.requireNonNull(
                windowStart,
                "Window start is required"
        );

        Objects.requireNonNull(
                windowEnd,
                "Window end is required"
        );

        if (!windowStart.isBefore(windowEnd)) {

            throw new IllegalArgumentException(
                    "Window start must precede window end"
            );
        }

        if (limit < 1 || limit > MAX_QUERY_ROWS) {

            throw new IllegalArgumentException(
                    "Query limit must be between 1 and "
                            + MAX_QUERY_ROWS
            );
        }
    }

    private PendingShipmentGeographicSnapshot mapSnapshot(
            ResultSet resultSet,
            int rowNumber
    ) throws SQLException {

        PendingShipmentGeographicSnapshot.Endpoint origin =
                new PendingShipmentGeographicSnapshot.Endpoint(

                        resultSet.getObject(
                                "origin_location_id",
                                UUID.class
                        ),

                        new GeographicCoordinates(
                                resultSet.getDouble(
                                        "origin_latitude"
                                ),
                                resultSet.getDouble(
                                        "origin_longitude"
                                )
                        ),

                        instant(
                                resultSet,
                                "origin_updated_at"
                        )
                );

        PendingShipmentGeographicSnapshot.Endpoint destination =
                new PendingShipmentGeographicSnapshot.Endpoint(

                        resultSet.getObject(
                                "destination_location_id",
                                UUID.class
                        ),

                        new GeographicCoordinates(
                                resultSet.getDouble(
                                        "destination_latitude"
                                ),
                                resultSet.getDouble(
                                        "destination_longitude"
                                )
                        ),

                        instant(
                                resultSet,
                                "destination_updated_at"
                        )
                );

        return new PendingShipmentGeographicSnapshot(

                resultSet.getObject(
                        "organization_id",
                        UUID.class
                ),

                resultSet.getObject(
                        "shipment_id",
                        UUID.class
                ),

                resultSet.getString("reference"),

                resultSet.getLong("demand_revision"),

                origin,

                destination,

                instant(
                        resultSet,
                        "available_for_pickup_at"
                ),

                instant(
                        resultSet,
                        "delivery_window_start"
                ),

                instant(
                        resultSet,
                        "delivery_window_end"
                )
        );
    }

    private static Instant instant(
            ResultSet resultSet,
            String column
    ) throws SQLException {

        return resultSet.getObject(
                column,
                OffsetDateTime.class
        ).toInstant();
    }
}