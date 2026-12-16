package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.LoadingEquipmentCargoWeightLookup;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcLoadingEquipmentCargoWeightLookup
        implements LoadingEquipmentCargoWeightLookup {

    private final JdbcTemplate jdbcTemplate;

    public JdbcLoadingEquipmentCargoWeightLookup(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate =
                Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public CargoWeightSummary summarize(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                equipmentId,
                "Equipment ID is required"
        );

        return Objects.requireNonNull(
                jdbcTemplate.queryForObject("""
                        SELECT
                            COUNT(*) AS assigned_cargo_lines,

                            COUNT(*) FILTER (
                                WHERE c.weight_grams IS NULL
                                   OR c.weight_grams <= 0
                            ) AS unknown_weight_lines,

                            COALESCE(
                                SUM(
                                    CASE
                                        WHEN c.weight_grams > 0
                                        THEN c.weight_grams::numeric
                                             * lpc.quantity
                                        ELSE 0
                                    END
                                ),
                                0
                            ) AS known_weight_grams

                        FROM loading_plans lp

                        JOIN loading_plan_cargo lpc
                          ON lpc.organization_id = lp.organization_id
                         AND lpc.loading_plan_id = lp.id

                        LEFT JOIN cargo c
                          ON c.organization_id = lpc.organization_id
                         AND c.id = lpc.cargo_id

                        WHERE lp.organization_id = ?
                          AND lp.movement_id = ?
                          AND lp.equipment_id = ?
                        """,

                        (rs, rowNum) -> new CargoWeightSummary(
                                rs.getLong(
                                        "assigned_cargo_lines"
                                ),
                                rs.getLong(
                                        "unknown_weight_lines"
                                ),
                                rs.getBigDecimal(
                                        "known_weight_grams"
                                ).toBigIntegerExact()
                        ),

                        organizationId,
                        movementId,
                        equipmentId
                )
        );
    }
}