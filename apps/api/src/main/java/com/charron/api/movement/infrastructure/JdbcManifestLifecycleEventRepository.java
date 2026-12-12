package com.charron.api.movement.infrastructure;

import com.charron.api.movement.application.ManifestLifecycleEventRepository;
import com.charron.api.movement.domain.ManifestLifecycleEvent;
import com.charron.api.movement.domain.ManifestStatus;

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
public class JdbcManifestLifecycleEventRepository
        implements ManifestLifecycleEventRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcManifestLifecycleEventRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    private static final RowMapper<ManifestLifecycleEvent>
            EVENT_ROW_MAPPER = (rs, rowNum) ->
            new ManifestLifecycleEvent(
                    rs.getObject("id", UUID.class),
                    rs.getObject("manifest_id", UUID.class),
                    ManifestStatus.valueOf(
                            rs.getString("previous_status")
                    ),
                    ManifestStatus.valueOf(
                            rs.getString("new_status")
                    ),
                    rs.getObject("actor_id", UUID.class),
                    rs.getTimestamp("recorded_at").toInstant(),
                    rs.getString("remarks")
            );

    @Override
    public void save(
            UUID organizationId,
            ManifestLifecycleEvent event
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(event);

        int rows = jdbcTemplate.update("""
                INSERT INTO manifest_lifecycle_events (
                    id,
                    manifest_id,
                    previous_status,
                    new_status,
                    actor_id,
                    recorded_at,
                    remarks
                )
                SELECT
                    ?,
                    mm.id,
                    ?,
                    ?,
                    ?,
                    ?,
                    ?
                FROM movement_manifests mm
                JOIN movements m ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND mm.id = ?
                """,
                event.id(),
                event.previousStatus().name(),
                event.newStatus().name(),
                event.actorId(),
                Timestamp.from(event.recordedAt()),
                event.remarks(),
                organizationId,
                event.manifestId()
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Manifest not found in organization"
            );
        }
    }

    @Override
    public Optional<ManifestLifecycleEvent> findById(
            UUID organizationId,
            UUID eventId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(eventId);

        return jdbcTemplate.query("""
                SELECT
                    e.id,
                    e.manifest_id,
                    e.previous_status,
                    e.new_status,
                    e.actor_id,
                    e.recorded_at,
                    e.remarks
                FROM manifest_lifecycle_events e
                JOIN movement_manifests mm
                  ON mm.id = e.manifest_id
                JOIN movements m
                  ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND e.id = ?
                """,
                EVENT_ROW_MAPPER,
                organizationId,
                eventId
        ).stream().findFirst();
    }

    @Override
    public List<ManifestLifecycleEvent> findByManifestId(
            UUID organizationId,
            UUID manifestId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(manifestId);

        return jdbcTemplate.query("""
                SELECT
                    e.id,
                    e.manifest_id,
                    e.previous_status,
                    e.new_status,
                    e.actor_id,
                    e.recorded_at,
                    e.remarks
                FROM manifest_lifecycle_events e
                JOIN movement_manifests mm
                  ON mm.id = e.manifest_id
                JOIN movements m
                  ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND mm.id = ?
                ORDER BY
                    e.recorded_at ASC,
                    CASE e.previous_status
                        WHEN 'DRAFT' THEN 1
                        WHEN 'REVIEWED' THEN 2
                        WHEN 'ISSUED' THEN 3
                    END ASC,
                    e.id ASC
                """,
                EVENT_ROW_MAPPER,
                organizationId,
                manifestId
        );
    }
}