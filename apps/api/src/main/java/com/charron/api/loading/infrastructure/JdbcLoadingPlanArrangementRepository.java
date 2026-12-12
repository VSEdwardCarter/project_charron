package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.LoadingPlanArrangementRepository;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLoadingPlanArrangementRepository
        implements LoadingPlanArrangementRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<LoadingPlanArrangement> ROW_MAPPER =
            (rs, rowNum) -> new LoadingPlanArrangement(
                    rs.getObject("loading_plan_id", UUID.class),
                    rs.getInt("format_version"),
                    rs.getString("request_snapshot"),
                    rs.getString("preview_snapshot"),
                    rs.getString("status"),
                    rs.getTimestamp("generated_at").toInstant(),
                    rs.getTimestamp("saved_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant()
            );

    public JdbcLoadingPlanArrangementRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }
    @Override
    public void save(
            UUID organizationId,
            LoadingPlanArrangement arrangement
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                arrangement,
                "Loading plan arrangement is required"
        );

        int rows = jdbcTemplate.update("""
                INSERT INTO loading_plan_arrangements (
                    loading_plan_id,
                    format_version,
                    request_snapshot,
                    preview_snapshot,
                    status,
                    generated_at,
                    saved_at,
                    updated_at
                )
                SELECT
                    p.id,
                    ?,
                    CAST(? AS jsonb),
                    CAST(? AS jsonb),
                    ?,
                    ?,
                    ?,
                    ?
                FROM loading_plans p
                WHERE p.organization_id = ?
                  AND p.id = ?
                ON CONFLICT (loading_plan_id)
                DO UPDATE SET
                    format_version = EXCLUDED.format_version,
                    request_snapshot = EXCLUDED.request_snapshot,
                    preview_snapshot = EXCLUDED.preview_snapshot,
                    status = EXCLUDED.status,
                    generated_at = EXCLUDED.generated_at,
                    updated_at = EXCLUDED.updated_at
                """,
                arrangement.formatVersion(),
                arrangement.requestSnapshot(),
                arrangement.previewSnapshot(),
                arrangement.status(),
                Timestamp.from(arrangement.generatedAt()),
                Timestamp.from(arrangement.savedAt()),
                Timestamp.from(arrangement.updatedAt()),
                organizationId,
                arrangement.loadingPlanId()
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Loading plan not found in organization"
            );
        }
    }

    @Override
    public Optional<LoadingPlanArrangement> findByLoadingPlanId(
            UUID organizationId,
            UUID loadingPlanId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(loadingPlanId);

        return jdbcTemplate.query("""
                SELECT
                    a.loading_plan_id,
                    a.format_version,
                    a.request_snapshot,
                    a.preview_snapshot,
                    a.status,
                    a.generated_at,
                    a.saved_at,
                    a.updated_at
                FROM loading_plan_arrangements a
                JOIN loading_plans p
                  ON p.id = a.loading_plan_id
                WHERE p.organization_id = ?
                  AND p.id = ?
                """,
                ROW_MAPPER,
                organizationId,
                loadingPlanId
        ).stream().findFirst();
    }

    @Override
    public void deleteByLoadingPlanId(
            UUID organizationId,
            UUID loadingPlanId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(loadingPlanId);

        jdbcTemplate.update("""
                DELETE FROM loading_plan_arrangements a
                USING loading_plans p
                WHERE a.loading_plan_id = p.id
                  AND p.organization_id = ?
                  AND p.id = ?
                """,
                organizationId,
                loadingPlanId
        );
    }
}