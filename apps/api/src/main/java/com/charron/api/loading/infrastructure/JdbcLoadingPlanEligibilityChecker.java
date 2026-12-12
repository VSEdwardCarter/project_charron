package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.LoadingPlanEligibilityChecker;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcLoadingPlanEligibilityChecker
        implements LoadingPlanEligibilityChecker {

    private final JdbcTemplate jdbcTemplate;

    public JdbcLoadingPlanEligibilityChecker(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate =
                Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public boolean movementExists(
            UUID organizationId,
            UUID movementId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM movements
                            WHERE organization_id = ?
                              AND id = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        movementId
                )
        );
    }

    @Override
    public boolean equipmentAssignedToMovement(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(movementId);
        Objects.requireNonNull(equipmentId);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM movement_equipment_assignments
                            WHERE organization_id = ?
                              AND movement_id = ?
                              AND equipment_id = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        movementId,
                        equipmentId
                )
        );
    }
}