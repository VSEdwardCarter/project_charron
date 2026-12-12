package com.charron.api.movement.infrastructure;

import com.charron.api.movement.application.MovementDispatchAuthorizationRepository;
import com.charron.api.movement.domain.MovementDispatchAuthorization;

import org.springframework.beans.factory.annotation.Qualifier;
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

    private static final RowMapper<MovementDispatchAuthorization>
            ROW_MAPPER = (rs, rowNum) ->
            new MovementDispatchAuthorization(
                    rs.getObject("id", UUID.class),
                    rs.getObject("movement_id", UUID.class),
                    rs.getObject("manifest_id", UUID.class),
                    rs.getObject("authorized_by", UUID.class),
                    rs.getLong("operational_revision"),
                    rs.getTimestamp("authorized_at").toInstant(),
                    rs.getString("remarks")
            );

    public JdbcMovementDispatchAuthorizationRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public void save(
            UUID organizationId,
            MovementDispatchAuthorization authorization
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(authorization);

        int rows = jdbcTemplate.update("""
                INSERT INTO movement_dispatch_authorizations (
                    id,
                    movement_id,
                    manifest_id,
                    authorized_by,
                    operational_revision,
                    authorized_at,
                    remarks
                )
                SELECT
                    ?,
                    m.id,
                    mm.id,
                    ?,
                    ?,
                    ?,
                    ?
                FROM movements m
                JOIN movement_manifests mm
                  ON mm.movement_id = m.id
                WHERE m.organization_id = ?
                  AND m.id = ?
                  AND mm.id = ?
                """,
                authorization.id(),
                authorization.authorizedBy(),
                authorization.operationalRevision(),
                Timestamp.from(authorization.authorizedAt()),
                authorization.remarks(),
                organizationId,
                authorization.movementId(),
                authorization.manifestId()
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Movement or manifest not found in organization"
            );
        }
    }

    @Override
    public Optional<MovementDispatchAuthorization> findById(
            UUID organizationId,
            UUID authorizationId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(authorizationId);

        return jdbcTemplate.query("""
                SELECT
                    a.id,
                    a.movement_id,
                    a.manifest_id,
                    a.authorized_by,
                    a.operational_revision,
                    a.authorized_at,
                    a.remarks
                FROM movement_dispatch_authorizations a
                JOIN movements m
                  ON m.id = a.movement_id
                JOIN movement_manifests mm
                  ON mm.id = a.manifest_id
                 AND mm.movement_id = m.id
                WHERE m.organization_id = ?
                  AND a.id = ?
                """,
                ROW_MAPPER,
                organizationId,
                authorizationId
        ).stream().findFirst();
    }

    @Override
    public List<MovementDispatchAuthorization> findByMovementId(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);

        return jdbcTemplate.query("""
                SELECT
                    a.id,
                    a.movement_id,
                    a.manifest_id,
                    a.authorized_by,
                    a.operational_revision,
                    a.authorized_at,
                    a.remarks
                FROM movement_dispatch_authorizations a
                JOIN movements m
                  ON m.id = a.movement_id
                JOIN movement_manifests mm
                  ON mm.id = a.manifest_id
                 AND mm.movement_id = m.id
                WHERE m.organization_id = ?
                  AND m.id = ?
                ORDER BY a.authorized_at DESC, a.id DESC
                """,
                ROW_MAPPER,
                organizationId,
                movementId
        );
    }

    @Override
    public Optional<MovementDispatchAuthorization>
    findForOperationalRevision(
            UUID organizationId,
            UUID movementId,
            UUID manifestId,
            long operationalRevision
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);
        Objects.requireNonNull(manifestId);

        if (operationalRevision < 0) {
            throw new IllegalArgumentException(
                    "Operational revision cannot be negative"
            );
        }

        return jdbcTemplate.query("""
                SELECT
                    a.id,
                    a.movement_id,
                    a.manifest_id,
                    a.authorized_by,
                    a.operational_revision,
                    a.authorized_at,
                    a.remarks
                FROM movement_dispatch_authorizations a
                JOIN movements m
                  ON m.id = a.movement_id
                JOIN movement_manifests mm
                  ON mm.id = a.manifest_id
                 AND mm.movement_id = m.id
                WHERE m.organization_id = ?
                  AND m.id = ?
                  AND mm.id = ?
                  AND a.operational_revision = ?
                ORDER BY a.authorized_at DESC, a.id DESC
                LIMIT 1
                """,
                ROW_MAPPER,
                organizationId,
                movementId,
                manifestId,
                operationalRevision
        ).stream().findFirst();
    }
}