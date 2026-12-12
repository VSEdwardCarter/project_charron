package com.charron.api.fleet.infrastructure;

import com.charron.api.fleet.application.EquipmentModificationRepository;
import com.charron.api.fleet.domain.EquipmentModification;
import com.charron.api.fleet.domain.EquipmentModificationEvent;
import com.charron.api.fleet.domain.EquipmentModificationEventType;
import com.charron.api.fleet.domain.EquipmentModificationType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcEquipmentModificationRepository
        implements EquipmentModificationRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcEquipmentModificationRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    private static final RowMapper<EquipmentModification> MODIFICATION_MAPPER =
            (rs, rowNum) -> {

                Timestamp removedAt =
                        rs.getTimestamp("removed_at");

                return new EquipmentModification(
                        rs.getObject("id", UUID.class),
                        rs.getObject("equipment_id", UUID.class),
                        rs.getObject("configuration_id", UUID.class),
                        EquipmentModificationType.valueOf(
                                rs.getString("type")
                        ),
                        rs.getString("description"),
                        rs.getTimestamp("effective_at").toInstant(),
                        rs.getTimestamp("recorded_at").toInstant(),
                        removedAt == null
                                ? null : removedAt.toInstant()
                );
            };

    private static final RowMapper<EquipmentModificationEvent> EVENT_MAPPER =
            (rs, rowNum) -> new EquipmentModificationEvent(
                    rs.getObject("id", UUID.class),
                    rs.getObject("modification_id", UUID.class),
                    EquipmentModificationEventType.valueOf(
                            rs.getString("type")
                    ),
                    rs.getTimestamp("effective_at").toInstant(),
                    rs.getTimestamp("recorded_at").toInstant()
            );

    @Override
    public void insert(
            UUID organizationId,
            EquipmentModification modification
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(modification);

        int rows = jdbcTemplate.update("""
                INSERT INTO equipment_modifications (
                    id,
                    equipment_id,
                    configuration_id,
                    type,
                    description,
                    effective_at,
                    recorded_at,
                    removed_at
                )
                SELECT ?, e.id, ?, ?, ?, ?, ?, ?
                FROM equipment e
                WHERE e.organization_id = ?
                  AND e.id = ?
                """,
                modification.id(),
                modification.configurationId(),
                modification.type().name(),
                modification.description(),
                Timestamp.from(modification.effectiveAt()),
                Timestamp.from(modification.recordedAt()),
                modification.removedAt() == null
                        ? null
                        : Timestamp.from(modification.removedAt()),
                organizationId,
                modification.equipmentId()
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one equipment modification row"
            );
        }
    }

    @Override
    public Optional<EquipmentModification> findById(
            UUID organizationId,
            UUID modificationId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(modificationId);

        return jdbcTemplate.query("""
                SELECT
                    m.id,
                    m.equipment_id,
                    m.configuration_id,
                    m.type,
                    m.description,
                    m.effective_at,
                    m.recorded_at,
                    m.removed_at
                FROM equipment_modifications m
                JOIN equipment e ON e.id = m.equipment_id
                WHERE e.organization_id = ?
                  AND m.id = ?
                """,
                MODIFICATION_MAPPER,
                organizationId,
                modificationId
        ).stream().findFirst();
    }

    @Override
    public void insertEvent(
            UUID organizationId,
            EquipmentModificationEvent event
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(event);

        int rows = jdbcTemplate.update("""
                INSERT INTO equipment_modification_events (
                    id,
                    modification_id,
                    type,
                    effective_at,
                    recorded_at
                )
                SELECT ?, m.id, ?, ?, ?
                FROM equipment_modifications m
                JOIN equipment e ON e.id = m.equipment_id
                WHERE e.organization_id = ?
                  AND m.id = ?
                """,
                event.id(),
                event.type().name(),
                Timestamp.from(event.effectiveAt()),
                Timestamp.from(event.recordedAt()),
                organizationId,
                event.modificationId()
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one equipment modification event row"
            );
        }
    }

    @Override
    public List<EquipmentModificationEvent> findEventsByModificationId(
            UUID organizationId,
            UUID modificationId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(modificationId);

        return jdbcTemplate.query("""
                SELECT
                    ev.id,
                    ev.modification_id,
                    ev.type,
                    ev.effective_at,
                    ev.recorded_at
                FROM equipment_modification_events ev
                JOIN equipment_modifications m
                  ON m.id = ev.modification_id
                JOIN equipment e
                  ON e.id = m.equipment_id
                WHERE e.organization_id = ?
                  AND m.id = ?
                ORDER BY ev.recorded_at ASC, ev.id ASC
                """,
                EVENT_MAPPER,
                organizationId,
                modificationId
        );
    }

    @Override
    public List<EquipmentModification> findByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);

        return jdbcTemplate.query("""
                SELECT
                    m.id,
                    m.equipment_id,
                    m.configuration_id,
                    m.type,
                    m.description,
                    m.effective_at,
                    m.recorded_at,
                    m.removed_at
                FROM equipment_modifications m
                JOIN equipment e ON e.id = m.equipment_id
                WHERE e.organization_id = ?
                  AND e.id = ?
                ORDER BY
                    m.effective_at DESC,
                    m.recorded_at DESC,
                    m.id DESC
                """,
                MODIFICATION_MAPPER,
                organizationId,
                equipmentId
        );
    }

    @Override
    public boolean markRemoved(
            UUID organizationId,
            UUID modificationId,
            Instant removedAt
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(modificationId);
        Objects.requireNonNull(removedAt);

        int rows = jdbcTemplate.update("""
                UPDATE equipment_modifications m
                SET removed_at = ?
                FROM equipment e
                WHERE m.equipment_id = e.id
                  AND e.organization_id = ?
                  AND m.id = ?
                  AND m.removed_at IS NULL
                  AND m.effective_at <= ?
                """,
                Timestamp.from(removedAt),
                organizationId,
                modificationId,
                Timestamp.from(removedAt)
        );

        return rows == 1;
    }
}