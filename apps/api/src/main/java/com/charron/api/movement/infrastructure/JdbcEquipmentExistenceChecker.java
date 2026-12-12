package com.charron.api.movement.infrastructure;

import com.charron.api.movement.application.EquipmentExistenceChecker;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcEquipmentExistenceChecker
        implements EquipmentExistenceChecker {

    private final JdbcTemplate jdbcTemplate;

    public JdbcEquipmentExistenceChecker(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate =
                Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public boolean existsById(
            UUID organizationId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM equipment
                            WHERE organization_id = ?
                              AND id = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        equipmentId
                )
        );
    }
}