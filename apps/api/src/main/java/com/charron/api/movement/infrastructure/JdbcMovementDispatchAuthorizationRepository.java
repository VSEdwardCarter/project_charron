package com.charron.api.movement.infrastructure;

import com.charron.api.movement.application.MovementDispatchAuthorizationRepository;
import com.charron.api.movement.domain.MovementDispatchAuthorization;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcMovementDispatchAuthorizationRepository
        implements MovementDispatchAuthorizationRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<MovementDispatchAuthorization> ROW_MAPPER =
            (rs, rowNum) -> new MovementDispatchAuthorization(
                    rs.getObject("id", UUID.class),
                    rs.getObject("movement_id", UUID.class),
                    rs.getObject("manifest_id", UUID.class),
                    rs.getObject("authorized_by", UUID.class),
                    rs.getLong("operational_revision"),
                    rs.getTimestamp("authorized_at").toInstant(),
                    rs.getString("remarks")
            );

    public JdbcMovementDispatchAuthorizationRepository(
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public void save(
            MovementDispatchAuthorization authorization
    ) {

        Objects.requireNonNull(
                authorization,
                "Dispatch authorization is required"
        );

        jdbcTemplate.update(
                """
                INSERT INTO movement_dispatch_authorizations (
                    id,
                    movement_id,
                    manifest_id,
                    authorized_by,
                    operational_revision,
                    authorized_at,
                    remarks
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                authorization.id(),
                authorization.movementId(),
                authorization.manifestId(),
                authorization.authorizedBy(),
                authorization.operationalRevision(),
                Timestamp.from(authorization.authorizedAt()),
                authorization.remarks()
        );
    }

    @Override
    public Optional<MovementDispatchAuthorization> findById(
            UUID authorizationId
    ) {

        Objects.requireNonNull(
                authorizationId,
                "Authorization ID is required"
        );

        return jdbcTemplate.query(
                """
                SELECT
                    id,
                    movement_id,
                    manifest_id,
                    authorized_by,
                    operational_revision,
                    authorized_at,
                    remarks
                FROM movement_dispatch_authorizations
                WHERE id = ?
                """,
                ROW_MAPPER,
                authorizationId
        ).stream().findFirst();
    }

    @Override
    public List<MovementDispatchAuthorization> findByMovementId(
            UUID movementId
    ) {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        return jdbcTemplate.query(
                """
                SELECT
                    id,
                    movement_id,
                    manifest_id,
                    authorized_by,
                    operational_revision,
                    authorized_at,
                    remarks
                FROM movement_dispatch_authorizations
                WHERE movement_id = ?
                ORDER BY authorized_at DESC, id DESC
                """,
                ROW_MAPPER,
                movementId
        );
    }

    @Override
    public Optional<MovementDispatchAuthorization> findForOperationalRevision(
            UUID movementId,
            UUID manifestId,
            long operationalRevision
    ) {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                manifestId,
                "Manifest ID is required"
        );

        if (operationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Operational revision cannot be negative"
            );
        }

        return jdbcTemplate.query(
                """
                SELECT
                    id,
                    movement_id,
                    manifest_id,
                    authorized_by,
                    operational_revision,
                    authorized_at,
                    remarks
                FROM movement_dispatch_authorizations
                WHERE movement_id = ?
                  AND manifest_id = ?
                  AND operational_revision = ?
                ORDER BY authorized_at DESC, id DESC
                LIMIT 1
                """,
                ROW_MAPPER,
                movementId,
                manifestId,
                operationalRevision
        ).stream().findFirst();
    }
}