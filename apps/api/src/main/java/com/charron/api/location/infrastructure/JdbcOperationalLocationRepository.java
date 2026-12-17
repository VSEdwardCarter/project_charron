package com.charron.api.location.infrastructure;

import com.charron.api.location.application.OperationalLocationRepository;
import com.charron.api.location.domain.CoordinateSource;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;
import com.charron.api.location.domain.OperationalLocation;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcOperationalLocationRepository
        implements OperationalLocationRepository {

    private static final RowMapper<OperationalLocation>
            LOCATION_ROW_MAPPER = (rs, rowNum) ->
            new OperationalLocation(
                    rs.getObject("id", UUID.class),
                    rs.getObject("organization_id", UUID.class),
                    rs.getObject("geographic_reference_id", UUID.class),
                    rs.getString("name"),
                    LocationType.valueOf(
                            rs.getString("location_type")
                    ),
                    rs.getString("street_address"),
                    rs.getString("street_address_line_2"),
                    rs.getString("city"),
                    rs.getString("state_province"),
                    rs.getString("postal_code"),
                    rs.getString("country_code"),
                    new GeographicCoordinates(
                            rs.getDouble("latitude"),
                            rs.getDouble("longitude")
                    ),
                    CoordinateSource.valueOf(
                            rs.getString("coordinate_source")
                    ),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant()
            );

    private static final String LOCATION_COLUMNS = """
            id,
            organization_id,
            geographic_reference_id,
            name,
            location_type,
            street_address,
            street_address_line_2,
            city,
            state_province,
            postal_code,
            country_code,
            latitude,
            longitude,
            coordinate_source,
            created_at,
            updated_at
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcOperationalLocationRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate =
                Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(
            UUID organizationId,
            OperationalLocation location
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(location);

        if (!organizationId.equals(location.organizationId())) {

            throw new IllegalArgumentException(
                    "Location organization does not match "
                            + "the requested organization"
            );
        }

        int inserted = jdbcTemplate.update("""
                INSERT INTO public.operational_locations (
                    id,
                    organization_id,
                    geographic_reference_id,
                    name,
                    location_type,
                    street_address,
                    street_address_line_2,
                    city,
                    state_province,
                    postal_code,
                    country_code,
                    latitude,
                    longitude,
                    coordinate_source,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?
                )
                """,
                location.id(),
                organizationId,
                location.geographicReferenceId(),
                location.name(),
                location.locationType().name(),
                location.streetAddress(),
                location.streetAddressLine2(),
                location.city(),
                location.stateProvince(),
                location.postalCode(),
                location.countryCode(),
                location.coordinates().latitude(),
                location.coordinates().longitude(),
                location.coordinateSource().name(),
                Timestamp.from(location.createdAt()),
                Timestamp.from(location.updatedAt())
        );

        if (inserted != 1) {

            throw new IllegalStateException(
                    "Operational location insertion "
                            + "did not affect exactly one row"
            );
        }
    }

    @Override
    public Optional<OperationalLocation> findById(
            UUID organizationId,
            UUID locationId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(locationId);

        return jdbcTemplate.query(
                """
                SELECT
                """ + LOCATION_COLUMNS + """
                FROM public.operational_locations
                WHERE organization_id = ?
                  AND id = ?
                """,
                LOCATION_ROW_MAPPER,
                organizationId,
                locationId
        ).stream().findFirst();
    }

    @Override
    public List<OperationalLocation> findPage(
            UUID organizationId,
            int limit,
            long offset
    ) {

        Objects.requireNonNull(organizationId);

        if (limit < 1 || limit > MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(
                    "Page size must be between 1 and "
                            + MAX_PAGE_SIZE
            );
        }

        if (offset < 0) {

            throw new IllegalArgumentException(
                    "Page offset must not be negative"
            );
        }

        return List.copyOf(
                jdbcTemplate.query(
                        """
                        SELECT
                        """ + LOCATION_COLUMNS + """
                        FROM public.operational_locations
                        WHERE organization_id = ?
                        ORDER BY name, id
                        LIMIT ?
                        OFFSET ?
                        """,
                        LOCATION_ROW_MAPPER,
                        organizationId,
                        limit,
                        offset
                )
        );
    }
}