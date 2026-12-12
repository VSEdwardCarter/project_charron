package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.CargoSpaceOwnershipChecker;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcCargoSpaceOwnershipChecker
        implements CargoSpaceOwnershipChecker {

    private final JdbcTemplate jdbcTemplate;

    public JdbcCargoSpaceOwnershipChecker(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate =
                Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public boolean belongsToEquipment(
            UUID organizationId,
            UUID cargoSpaceId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(cargoSpaceId);
        Objects.requireNonNull(equipmentId);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM equipment_cargo_spaces cs
                            JOIN equipment e
                              ON e.id = cs.equipment_id
                            WHERE e.organization_id = ?
                              AND cs.id = ?
                              AND e.id = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        cargoSpaceId,
                        equipmentId
                )
        );
    }
}