package com.charron.api.movement.infrastructure;

import com.charron.api.movement.application.MovementRepository;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcMovementRepository implements MovementRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcMovementRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<Movement> MOVEMENT_ROW_MAPPER =
            (rs, rowNum) -> new Movement(
                    rs.getObject("id", UUID.class),
                    rs.getString("reference"),
                    rs.getString("origin"),
                    rs.getString("destination"),
                    rs.getTimestamp("planned_departure").toInstant(),
                    rs.getTimestamp("planned_arrival").toInstant(),
                    MovementStatus.valueOf(rs.getString("status")),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant()
            );

    @Override
    public void save(
            UUID organizationId,
            Movement movement
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movement);

        int rows = jdbcTemplate.update("""
                INSERT INTO movements (
                    organization_id,
                    id,
                    reference,
                    origin,
                    destination,
                    planned_departure,
                    planned_arrival,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                movement.id(),
                movement.reference(),
                movement.origin(),
                movement.destination(),
                Timestamp.from(movement.plannedDeparture()),
                Timestamp.from(movement.plannedArrival()),
                movement.status().name(),
                Timestamp.from(movement.createdAt()),
                Timestamp.from(movement.updatedAt())
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one movement row"
            );
        }
    }

    @Override
    public Optional<Movement> findById(
            UUID organizationId,
            UUID id
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(id);

        return jdbcTemplate.query("""
                SELECT
                    id,
                    reference,
                    origin,
                    destination,
                    planned_departure,
                    planned_arrival,
                    status,
                    created_at,
                    updated_at
                FROM movements
                WHERE organization_id = ?
                  AND id = ?
                """,
                MOVEMENT_ROW_MAPPER,
                organizationId,
                id
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Movement> findByIdForUpdate(
            UUID organizationId,
            UUID id
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(id);

        return jdbcTemplate.query("""
                SELECT
                    id,
                    reference,
                    origin,
                    destination,
                    planned_departure,
                    planned_arrival,
                    status,
                    created_at,
                    updated_at
                FROM movements
                WHERE organization_id = ?
                  AND id = ?
                FOR UPDATE
                """,
                MOVEMENT_ROW_MAPPER,
                organizationId,
                id
        ).stream().findFirst();
    }

    @Override
    public List<Movement> findAll(
            UUID organizationId
    ) {

        Objects.requireNonNull(organizationId);

        return jdbcTemplate.query("""
                SELECT
                    id,
                    reference,
                    origin,
                    destination,
                    planned_departure,
                    planned_arrival,
                    status,
                    created_at,
                    updated_at
                FROM movements
                WHERE organization_id = ?
                ORDER BY planned_departure, id
                """,
                MOVEMENT_ROW_MAPPER,
                organizationId
        );
    }

    @Override
    public boolean existsByReference(
            UUID organizationId,
            String reference
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(reference);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM movements
                            WHERE organization_id = ?
                              AND reference = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        reference
                )
        );
    }

    @Override
    public boolean updateStatus(
            UUID organizationId,
            UUID movementId,
            MovementStatus expectedStatus,
            MovementStatus targetStatus,
            Instant updatedAt
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);
        Objects.requireNonNull(expectedStatus);
        Objects.requireNonNull(targetStatus);
        Objects.requireNonNull(updatedAt);

        if (!expectedStatus.canTransitionTo(targetStatus)) {
            throw new IllegalArgumentException(
                    "Invalid movement transition: "
                            + expectedStatus
                            + " -> "
                            + targetStatus
            );
        }

        int updatedRows = jdbcTemplate.update("""
                UPDATE movements
                SET status = ?,
                    updated_at = ?
                WHERE organization_id = ?
                  AND id = ?
                  AND status = ?
                  AND updated_at <= ?
                """,
                targetStatus.name(),
                Timestamp.from(updatedAt),
                organizationId,
                movementId,
                expectedStatus.name(),
                Timestamp.from(updatedAt)
        );

        return updatedRows == 1;
    }

    @Override
    public Optional<Long> findOperationalRevision(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);

        return jdbcTemplate.query("""
                SELECT operational_revision
                FROM movements
                WHERE organization_id = ?
                  AND id = ?
                """,
                (rs, rowNum) ->
                        rs.getLong("operational_revision"),
                organizationId,
                movementId
        ).stream().findFirst();
    }
}