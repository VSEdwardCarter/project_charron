package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.LoadingPlanRepository;
import com.charron.api.loading.domain.LoadingPlan;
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
public class JdbcLoadingPlanRepository implements LoadingPlanRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<LoadingPlan> ROW_MAPPER =
            (rs, rowNum) -> new LoadingPlan(
                    rs.getObject("id", UUID.class),
                    rs.getObject("movement_id", UUID.class),
                    rs.getObject("equipment_id", UUID.class),
                    rs.getObject("cargo_space_id", UUID.class),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant()
            );

    public JdbcLoadingPlanRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public void insert(
            UUID organizationId,
            LoadingPlan plan
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(plan, "Loading plan is required");

        int rows = jdbcTemplate.update("""
                INSERT INTO loading_plans (
                    organization_id,
                    id,
                    movement_id,
                    equipment_id,
                    cargo_space_id,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                plan.id(),
                plan.movementId(),
                plan.equipmentId(),
                plan.cargoSpaceId(),
                Timestamp.from(plan.createdAt()),
                Timestamp.from(plan.updatedAt())
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one loading plan row"
            );
        }
    }

    @Override
    public Optional<LoadingPlan> findById(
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
                    cargo_space_id,
                    created_at,
                    updated_at
                FROM loading_plans
                WHERE organization_id = ?
                  AND id = ?
                """,
                ROW_MAPPER,
                organizationId,
                id
        ).stream().findFirst();
    }

    @Override
    public List<LoadingPlan> findByMovementId(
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
                    cargo_space_id,
                    created_at,
                    updated_at
                FROM loading_plans
                WHERE organization_id = ?
                  AND movement_id = ?
                ORDER BY created_at, id
                """,
                ROW_MAPPER,
                organizationId,
                movementId
        );
    }

    @Override
    public boolean existsByMovementAndCargoSpace(
            UUID organizationId,
            UUID movementId,
            UUID cargoSpaceId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);
        Objects.requireNonNull(cargoSpaceId);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM loading_plans
                            WHERE organization_id = ?
                              AND movement_id = ?
                              AND cargo_space_id = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        movementId,
                        cargoSpaceId
                )
        );
    }
}