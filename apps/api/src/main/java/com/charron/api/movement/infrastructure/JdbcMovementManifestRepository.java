package com.charron.api.movement.infrastructure;

import com.charron.api.movement.application.MovementManifestRepository;
import com.charron.api.movement.domain.MovementManifest;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcMovementManifestRepository
        implements MovementManifestRepository {

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;

    public JdbcMovementManifestRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );

        this.jsonMapper = Objects.requireNonNull(
                jsonMapper,
                "JsonMapper is required"
        );
    }

    private final RowMapper<MovementManifest> rowMapper =
            (rs, rowNum) -> deserialize(
                    rs.getString("snapshot")
            );

    @Override
    public void save(
            UUID organizationId,
            MovementManifest manifest
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(manifest);

        int rows = jdbcTemplate.update("""
                INSERT INTO movement_manifests (
                    id,
                    movement_id,
                    version,
                    snapshot,
                    generated_at
                )
                SELECT
                    ?,
                    m.id,
                    ?,
                    CAST(? AS jsonb),
                    ?
                FROM movements m
                WHERE m.organization_id = ?
                  AND m.id = ?
                """,
                manifest.id(),
                manifest.version(),
                serialize(manifest),
                Timestamp.from(manifest.generatedAt()),
                organizationId,
                manifest.movementId()
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Movement not found in organization"
            );
        }
    }

    @Override
    public Optional<MovementManifest> findById(
            UUID organizationId,
            UUID manifestId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(manifestId);

        return jdbcTemplate.query("""
                SELECT mm.snapshot
                FROM movement_manifests mm
                JOIN movements m ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND mm.id = ?
                """,
                rowMapper,
                organizationId,
                manifestId
        ).stream().findFirst();
    }

    @Override
    public Optional<MovementManifest> findByMovementIdAndVersion(
            UUID organizationId,
            UUID movementId,
            int version
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);

        if (version < 1) {
            throw new IllegalArgumentException(
                    "Manifest version must be positive"
            );
        }

        return jdbcTemplate.query("""
                SELECT mm.snapshot
                FROM movement_manifests mm
                JOIN movements m ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND m.id = ?
                  AND mm.version = ?
                """,
                rowMapper,
                organizationId,
                movementId,
                version
        ).stream().findFirst();
    }

    @Override
    public Optional<MovementManifest> findLatestByMovementId(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);

        return jdbcTemplate.query("""
                SELECT mm.snapshot
                FROM movement_manifests mm
                JOIN movements m ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND m.id = ?
                ORDER BY mm.version DESC
                LIMIT 1
                """,
                rowMapper,
                organizationId,
                movementId
        ).stream().findFirst();
    }

    @Override
    public List<MovementManifest> findByMovementId(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);

        return jdbcTemplate.query("""
                SELECT mm.snapshot
                FROM movement_manifests mm
                JOIN movements m ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND m.id = ?
                ORDER BY mm.version DESC
                """,
                rowMapper,
                organizationId,
                movementId
        );
    }

    @Override
    public int findLatestVersion(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);

        Integer version = jdbcTemplate.queryForObject("""
                SELECT COALESCE(MAX(mm.version), 0)
                FROM movement_manifests mm
                JOIN movements m ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND m.id = ?
                """,
                Integer.class,
                organizationId,
                movementId
        );

        return version == null ? 0 : version;
    }

    private String serialize(MovementManifest manifest) {

        try {

            return jsonMapper.writeValueAsString(manifest);

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "Unable to serialize movement manifest: "
                            + manifest.id(),
                    exception
            );
        }
    }

    private MovementManifest deserialize(String snapshot) {

        try {

            return jsonMapper.readValue(
                    snapshot,
                    MovementManifest.class
            );

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "Unable to deserialize movement manifest",
                    exception
            );
        }
    }
}