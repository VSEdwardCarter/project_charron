package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.LoadingPlanCargoRepository;
import com.charron.api.loading.domain.LoadingPlanCargo;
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
public class JdbcLoadingPlanCargoRepository
        implements LoadingPlanCargoRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<LoadingPlanCargo> ROW_MAPPER =
            (rs, rowNum) -> new LoadingPlanCargo(
                    rs.getObject("id", UUID.class),
                    rs.getObject("loading_plan_id", UUID.class),
                    rs.getObject("cargo_id", UUID.class),
                    rs.getInt("quantity"),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant()
            );

    public JdbcLoadingPlanCargoRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }
    @Override
    public void insert(
            UUID organizationId,
            LoadingPlanCargo cargoLine
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(cargoLine);

        int rows = jdbcTemplate.update("""
                INSERT INTO loading_plan_cargo (
                    organization_id,
                    id,
                    loading_plan_id,
                    cargo_id,
                    quantity,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                cargoLine.id(),
                cargoLine.loadingPlanId(),
                cargoLine.cargoId(),
                cargoLine.quantity(),
                Timestamp.from(cargoLine.createdAt()),
                Timestamp.from(cargoLine.updatedAt())
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one loading plan cargo row"
            );
        }
    }

    @Override
    public Optional<LoadingPlanCargo> findById(
            UUID organizationId,
            UUID id
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(id);

        return jdbcTemplate.query("""
                SELECT
                    id,
                    loading_plan_id,
                    cargo_id,
                    quantity,
                    created_at,
                    updated_at
                FROM loading_plan_cargo
                WHERE organization_id = ?
                  AND id = ?
                """,
                ROW_MAPPER,
                organizationId,
                id
        ).stream().findFirst();
    }

    @Override
    public List<LoadingPlanCargo> findByLoadingPlanId(
            UUID organizationId,
            UUID loadingPlanId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(loadingPlanId);

        return jdbcTemplate.query("""
                SELECT
                    id,
                    loading_plan_id,
                    cargo_id,
                    quantity,
                    created_at,
                    updated_at
                FROM loading_plan_cargo
                WHERE organization_id = ?
                  AND loading_plan_id = ?
                ORDER BY created_at, id
                """,
                ROW_MAPPER,
                organizationId,
                loadingPlanId
        );
    }

    @Override
    public boolean existsByLoadingPlanAndCargo(
            UUID organizationId,
            UUID loadingPlanId,
            UUID cargoId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(loadingPlanId);
        Objects.requireNonNull(cargoId);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM loading_plan_cargo
                            WHERE organization_id = ?
                              AND loading_plan_id = ?
                              AND cargo_id = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        loadingPlanId,
                        cargoId
                )
        );
    }

    @Override
    public void updateQuantity(
            UUID organizationId,
            LoadingPlanCargo cargoLine
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(cargoLine);

        int updated = jdbcTemplate.update("""
                UPDATE loading_plan_cargo
                SET quantity = ?,
                    updated_at = ?
                WHERE organization_id = ?
                  AND id = ?
                  AND loading_plan_id = ?
                  AND cargo_id = ?
                """,
                cargoLine.quantity(),
                Timestamp.from(cargoLine.updatedAt()),
                organizationId,
                cargoLine.id(),
                cargoLine.loadingPlanId(),
                cargoLine.cargoId()
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "Cargo line does not exist: " + cargoLine.id()
            );
        }
    }

    @Override
    public void deleteById(
            UUID organizationId,
            UUID id
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(id);

        jdbcTemplate.update("""
                DELETE FROM loading_plan_cargo
                WHERE organization_id = ?
                  AND id = ?
                """,
                organizationId,
                id
        );
    }
}