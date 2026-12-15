package com.charron.api.operations.infrastructure;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;
import com.charron.api.operations.application.DestinationDemandRepository;
import com.charron.api.operations.domain.DestinationDemand;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcDestinationDemandRepository
        implements DestinationDemandRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcDestinationDemandRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    @Override
    public List<DestinationDemand> findPendingDemand(
            UUID organizationId,
            Instant windowStart,
            Instant windowEnd
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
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

        return jdbcTemplate.query("""
                WITH pending_shipments AS (
                    SELECT
                        origin_location_id,
                        destination_location_id
                    FROM public.shipments
                    WHERE organization_id = ?
                      AND status = 'PENDING'
                      AND delivery_window_start < ?
                      AND delivery_window_end > ?
                ),
                inbound_demand AS (
                    SELECT
                        destination_location_id,
                        COUNT(*) AS shipment_count
                    FROM pending_shipments
                    GROUP BY destination_location_id
                ),
                outbound_demand AS (
                    SELECT
                        origin_location_id,
                        COUNT(*) AS shipment_count
                    FROM pending_shipments
                    GROUP BY origin_location_id
                )
                SELECT
                    location.id,
                    location.name,
                    location.location_type,
                    location.latitude,
                    location.longitude,
                    COALESCE(
                        inbound.shipment_count,
                        0
                    ) AS shipment_count,
                    COALESCE(
                        outbound.shipment_count,
                        0
                    ) AS outbound_shipment_count
                FROM public.operational_locations location
                LEFT JOIN inbound_demand inbound
                    ON inbound.destination_location_id = location.id
                LEFT JOIN outbound_demand outbound
                    ON outbound.origin_location_id = location.id
                WHERE location.organization_id = ?
                ORDER BY location.name, location.id
                """,

                (rs, rowNum) -> new DestinationDemand(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        LocationType.valueOf(
                                rs.getString("location_type")
                        ),
                        new GeographicCoordinates(
                                rs.getDouble("latitude"),
                                rs.getDouble("longitude")
                        ),
                        rs.getLong("shipment_count"),
                        rs.getLong("outbound_shipment_count")
                ),

                organizationId,
                OffsetDateTime.ofInstant(
                        windowEnd,
                        ZoneOffset.UTC
                ),
                OffsetDateTime.ofInstant(
                        windowStart,
                        ZoneOffset.UTC
                ),
                organizationId
        );
    }
}