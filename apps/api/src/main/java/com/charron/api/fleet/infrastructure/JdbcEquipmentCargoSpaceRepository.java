package com.charron.api.fleet.infrastructure;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcEquipmentCargoSpaceRepository
        implements EquipmentCargoSpaceRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcEquipmentCargoSpaceRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    private static final RowMapper<EquipmentCargoSpace> ROW_MAPPER =
            (rs, rowNum) -> new EquipmentCargoSpace(
                    rs.getObject("id", UUID.class),
                    rs.getObject("equipment_id", UUID.class),
                    rs.getString("name"),
                    new CargoSpaceSpecifications(
                            CargoSpaceType.valueOf(
                                    rs.getString("space_type")
                            ),
                            rs.getLong("usable_length_mm"),
                            rs.getLong("usable_width_mm"),
                            rs.getObject(
                                    "usable_height_mm",
                                    Long.class
                            )
                    )
            );

    @Override
    public void insert(
            UUID organizationId,
            UUID id,
            UUID equipmentId,
            String name,
            CargoSpaceSpecifications specifications
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(id);
        Objects.requireNonNull(equipmentId);
        Objects.requireNonNull(specifications);

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(
                    "Cargo space name is required"
            );
        }

        int rows = jdbcTemplate.update("""
                INSERT INTO equipment_cargo_spaces (
                    id,
                    equipment_id,
                    name,
                    space_type,
                    usable_length_mm,
                    usable_width_mm,
                    usable_height_mm
                )
                SELECT ?, e.id, ?, ?, ?, ?, ?
                FROM equipment e
                WHERE e.organization_id = ?
                  AND e.id = ?
                """,
                id,
                name.trim(),
                specifications.type().name(),
                specifications.usableLengthMm(),
                specifications.usableWidthMm(),
                specifications.usableHeightMm(),
                organizationId,
                equipmentId
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Equipment not found in organization"
            );
        }
    }

    @Override
    public List<EquipmentCargoSpace> findByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);

        return jdbcTemplate.query("""
                SELECT
                    s.id,
                    s.equipment_id,
                    s.name,
                    s.space_type,
                    s.usable_length_mm,
                    s.usable_width_mm,
                    s.usable_height_mm
                FROM equipment_cargo_spaces s
                JOIN equipment e ON e.id = s.equipment_id
                WHERE e.organization_id = ?
                  AND e.id = ?
                ORDER BY s.name, s.id
                """,
                ROW_MAPPER,
                organizationId,
                equipmentId
        );
    }

    @Override
    public Optional<EquipmentCargoSpace> findById(
            UUID organizationId,
            UUID cargoSpaceId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(cargoSpaceId);

        return jdbcTemplate.query("""
                SELECT
                    s.id,
                    s.equipment_id,
                    s.name,
                    s.space_type,
                    s.usable_length_mm,
                    s.usable_width_mm,
                    s.usable_height_mm
                FROM equipment_cargo_spaces s
                JOIN equipment e ON e.id = s.equipment_id
                WHERE e.organization_id = ?
                  AND s.id = ?
                """,
                ROW_MAPPER,
                organizationId,
                cargoSpaceId
        ).stream().findFirst();
    }
}