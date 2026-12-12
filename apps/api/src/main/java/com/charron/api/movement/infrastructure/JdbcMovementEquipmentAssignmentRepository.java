package com.charron.api.movement.infrastructure;

import com.charron.api.movement.application.MovementEquipmentAssignmentRepository;
import com.charron.api.movement.domain.MovementEquipmentAssignment;
import com.charron.api.movement.domain.MovementEquipmentRole;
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
public class JdbcMovementEquipmentAssignmentRepository
        implements MovementEquipmentAssignmentRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<MovementEquipmentAssignment>
            ROW_MAPPER = (rs, rowNum) ->
            new MovementEquipmentAssignment(
                    rs.getObject("id", UUID.class),
                    rs.getObject("movement_id", UUID.class),
                    rs.getObject("equipment_id", UUID.class),
                    MovementEquipmentRole.valueOf(
                            rs.getString("role")
                    ),
                    rs.getTimestamp("assigned_at").toInstant()
            );

    public JdbcMovementEquipmentAssignmentRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public void insert(
            UUID organizationId,
            MovementEquipmentAssignment assignment
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(assignment);

        int rows = jdbcTemplate.update("""
                INSERT INTO movement_equipment_assignments (
                    organization_id,
                    id,
                    movement_id,
                    equipment_id,
                    role,
                    assigned_at
                )
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                assignment.id(),
                assignment.movementId(),
                assignment.equipmentId(),
                assignment.role().name(),
                Timestamp.from(assignment.assignedAt())
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one equipment assignment row"
            );
        }
    }

    @Override
    public Optional<MovementEquipmentAssignment> findById(
            UUID organizationId,
            UUID id
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(id);

        return jdbcTemplate.query("""
                SELECT
                    id,
                    movement_id,
                    equipment_id,
                    role,
                    assigned_at
                FROM movement_equipment_assignments
                WHERE organization_id = ?
                  AND id = ?
                """,
                ROW_MAPPER,
                organizationId,
                id
        ).stream().findFirst();
    }

    @Override
    public List<MovementEquipmentAssignment> findByMovementId(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);

        return jdbcTemplate.query("""
                SELECT
                    id,
                    movement_id,
                    equipment_id,
                    role,
                    assigned_at
                FROM movement_equipment_assignments
                WHERE organization_id = ?
                  AND movement_id = ?
                ORDER BY assigned_at, id
                """,
                ROW_MAPPER,
                organizationId,
                movementId
        );
    }

    @Override
    public boolean existsByMovementAndEquipmentAndRole(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId,
            MovementEquipmentRole role
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);
        Objects.requireNonNull(equipmentId);
        Objects.requireNonNull(role);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM movement_equipment_assignments
                            WHERE organization_id = ?
                              AND movement_id = ?
                              AND equipment_id = ?
                              AND role = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        movementId,
                        equipmentId,
                        role.name()
                )
        );
    }
}