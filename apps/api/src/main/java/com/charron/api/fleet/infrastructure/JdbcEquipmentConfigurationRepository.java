package com.charron.api.fleet.infrastructure;

import com.charron.api.fleet.application.EquipmentConfigurationRepository;
import com.charron.api.fleet.domain.ConfigurationWeightAdjustment;
import com.charron.api.fleet.domain.EquipmentCapability;
import com.charron.api.fleet.domain.EquipmentConfiguration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.*;

@Repository
public class JdbcEquipmentConfigurationRepository
        implements EquipmentConfigurationRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcEquipmentConfigurationRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    private static final RowMapper<EquipmentConfiguration> ROW_MAPPER =
            (rs, rowNum) -> {

                EquipmentConfiguration configuration =
                        new EquipmentConfiguration(
                                rs.getObject("id", UUID.class),
                                rs.getObject("equipment_id", UUID.class),
                                rs.getString("name"),
                                rs.getBoolean("active")
                        );

                Long adjustmentGrams = rs.getObject(
                        "weight_adjustment_grams",
                        Long.class
                );

                if (adjustmentGrams != null) {
                    configuration.updateWeightAdjustment(
                            new ConfigurationWeightAdjustment(
                                    adjustmentGrams
                            )
                    );
                }

                return configuration;
            };

    @Override
    public void insert(
            UUID organizationId,
            EquipmentConfiguration configuration
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(configuration);

        ConfigurationWeightAdjustment adjustment =
                configuration.getWeightAdjustment();

        int rows = jdbcTemplate.update("""
                INSERT INTO equipment_configurations (
                    id,
                    equipment_id,
                    name,
                    active,
                    weight_adjustment_grams
                )
                SELECT ?, e.id, ?, ?, ?
                FROM equipment e
                WHERE e.organization_id = ?
                  AND e.id = ?
                """,
                configuration.getId(),
                configuration.getName(),
                configuration.isActive(),
                adjustment == null
                        ? null : adjustment.grams(),
                organizationId,
                configuration.getEquipmentId()
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one equipment configuration row"
            );
        }
    }

    @Override
    public Optional<EquipmentConfiguration> findById(
            UUID organizationId,
            UUID configurationId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(configurationId);

        return jdbcTemplate.query("""
                SELECT
                    c.id,
                    c.equipment_id,
                    c.name,
                    c.active,
                    c.weight_adjustment_grams
                FROM equipment_configurations c
                JOIN equipment e ON e.id = c.equipment_id
                WHERE e.organization_id = ?
                  AND c.id = ?
                """,
                ROW_MAPPER,
                organizationId,
                configurationId
        ).stream().findFirst();
    }

    @Override
    public void insertCapability(
            UUID organizationId,
            UUID configurationId,
            EquipmentCapability capability
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(configurationId);
        Objects.requireNonNull(capability);

        int rows = jdbcTemplate.update("""
                INSERT INTO equipment_configuration_capabilities (
                    configuration_id,
                    capability
                )
                SELECT c.id, ?
                FROM equipment_configurations c
                JOIN equipment e ON e.id = c.equipment_id
                WHERE e.organization_id = ?
                  AND c.id = ?
                """,
                capability.name(),
                organizationId,
                configurationId
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one configuration capability row"
            );
        }
    }

    @Override
    public Set<EquipmentCapability> findCapabilitiesByConfigurationId(
            UUID organizationId,
            UUID configurationId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(configurationId);

        List<EquipmentCapability> results =
                jdbcTemplate.query("""
                        SELECT cc.capability
                        FROM equipment_configuration_capabilities cc
                        JOIN equipment_configurations c
                          ON c.id = cc.configuration_id
                        JOIN equipment e
                          ON e.id = c.equipment_id
                        WHERE e.organization_id = ?
                          AND c.id = ?
                        """,
                        (rs, rowNum) ->
                                EquipmentCapability.valueOf(
                                        rs.getString("capability")
                                ),
                        organizationId,
                        configurationId
                );

        Set<EquipmentCapability> capabilities =
                EnumSet.noneOf(EquipmentCapability.class);

        capabilities.addAll(results);

        return capabilities;
    }

    @Override
    public boolean removeCapability(
            UUID organizationId,
            UUID configurationId,
            EquipmentCapability capability
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(configurationId);
        Objects.requireNonNull(capability);

        int rows = jdbcTemplate.update("""
                DELETE FROM equipment_configuration_capabilities cc
                USING equipment_configurations c, equipment e
                WHERE cc.configuration_id = c.id
                  AND c.equipment_id = e.id
                  AND e.organization_id = ?
                  AND c.id = ?
                  AND cc.capability = ?
                """,
                organizationId,
                configurationId,
                capability.name()
        );

        return rows == 1;
    }

    @Override
    public boolean updateDetails(
            UUID organizationId,
            EquipmentConfiguration configuration
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(configuration);

        int rows = jdbcTemplate.update("""
                UPDATE equipment_configurations c
                SET name = ?,
                    active = ?
                FROM equipment e
                WHERE c.equipment_id = e.id
                  AND e.organization_id = ?
                  AND c.id = ?
                  AND c.equipment_id = ?
                """,
                configuration.getName(),
                configuration.isActive(),
                organizationId,
                configuration.getId(),
                configuration.getEquipmentId()
        );

        return rows == 1;
    }

    @Override
    public boolean updateWeightAdjustment(
            UUID organizationId,
            EquipmentConfiguration configuration
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(configuration);

        ConfigurationWeightAdjustment adjustment =
                configuration.getWeightAdjustment();

        int rows = jdbcTemplate.update("""
                UPDATE equipment_configurations c
                SET weight_adjustment_grams = ?
                FROM equipment e
                WHERE c.equipment_id = e.id
                  AND e.organization_id = ?
                  AND c.id = ?
                  AND c.equipment_id = ?
                """,
                adjustment == null
                        ? null : adjustment.grams(),
                organizationId,
                configuration.getId(),
                configuration.getEquipmentId()
        );

        return rows == 1;
    }

    @Override
    public List<EquipmentConfiguration> findByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);

        return jdbcTemplate.query("""
                SELECT
                    c.id,
                    c.equipment_id,
                    c.name,
                    c.active,
                    c.weight_adjustment_grams
                FROM equipment_configurations c
                JOIN equipment e ON e.id = c.equipment_id
                WHERE e.organization_id = ?
                  AND e.id = ?
                ORDER BY c.name ASC, c.id ASC
                """,
                ROW_MAPPER,
                organizationId,
                equipmentId
        );
    }
}