package com.charron.api.fleet.infrastructure;

import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.*;

@Repository
public class JdbcEquipmentRepository implements EquipmentRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcEquipmentRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    private static final RowMapper<Equipment> EQUIPMENT_MAPPER =
            (rs, rowNum) -> new Equipment(
                    rs.getObject("id", UUID.class),
                    rs.getString("name"),
                    EquipmentCategory.valueOf(
                            rs.getString("category")
                    ),
                    rs.getString("vin")
            );

    @Override
    public void insertIdentity(
            UUID organizationId,
            Equipment equipment
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipment);

        int rows = jdbcTemplate.update("""
                INSERT INTO equipment (
                    organization_id,
                    id,
                    name,
                    category,
                    vin
                )
                VALUES (?, ?, ?, ?, ?)
                """,
                organizationId,
                equipment.getId(),
                equipment.getName(),
                equipment.getCategory().name(),
                equipment.getVin()
        );

        requireSingleRow(rows);
    }

    @Override
    public Optional<Equipment> findIdentityById(
            UUID organizationId,
            UUID id
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(id);

        return jdbcTemplate.query("""
                SELECT id, name, category, vin
                FROM equipment
                WHERE organization_id = ?
                  AND id = ?
                """,
                EQUIPMENT_MAPPER,
                organizationId,
                id
        ).stream().findFirst();
    }

    @Override
    public List<Equipment> findAllIdentities(
            UUID organizationId
    ) {

        Objects.requireNonNull(organizationId);

        return jdbcTemplate.query("""
                SELECT id, name, category, vin
                FROM equipment
                WHERE organization_id = ?
                ORDER BY name ASC, id ASC
                """,
                EQUIPMENT_MAPPER,
                organizationId
        );
    }

    @Override
    public void insertSpecifications(
            UUID organizationId,
            UUID equipmentId,
            EquipmentSpecifications specifications
    ) {

        persistSpecifications(
                organizationId,
                equipmentId,
                specifications,
                false
        );
    }

    @Override
    public void saveSpecifications(
            UUID organizationId,
            UUID equipmentId,
            EquipmentSpecifications specifications
    ) {

        persistSpecifications(
                organizationId,
                equipmentId,
                specifications,
                true
        );
    }

    private void persistSpecifications(
            UUID organizationId,
            UUID equipmentId,
            EquipmentSpecifications specifications,
            boolean upsert
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);
        Objects.requireNonNull(specifications);

        Dimensions dimensions =
                specifications.exteriorDimensions();

        WeightSpecifications weights =
                specifications.weightSpecifications();

        String sql = """
                INSERT INTO equipment_specifications (
                    equipment_id,
                    length_mm,
                    width_mm,
                    height_mm,
                    weight_specifications_present,
                    empty_weight_grams,
                    gross_weight_rating_grams,
                    rated_payload_capacity_grams
                )
                SELECT
                    e.id,
                    ?, ?, ?, ?, ?, ?, ?
                FROM equipment e
                WHERE e.organization_id = ?
                  AND e.id = ?
                """;

        if (upsert) {

            sql += """
                    ON CONFLICT (equipment_id)
                    DO UPDATE SET
                        length_mm = EXCLUDED.length_mm,
                        width_mm = EXCLUDED.width_mm,
                        height_mm = EXCLUDED.height_mm,
                        weight_specifications_present =
                            EXCLUDED.weight_specifications_present,
                        empty_weight_grams =
                            EXCLUDED.empty_weight_grams,
                        gross_weight_rating_grams =
                            EXCLUDED.gross_weight_rating_grams,
                        rated_payload_capacity_grams =
                            EXCLUDED.rated_payload_capacity_grams
                    """;
        }

        int rows = jdbcTemplate.update(
                sql,
                dimensions == null
                        ? null : dimensions.lengthMm(),
                dimensions == null
                        ? null : dimensions.widthMm(),
                dimensions == null
                        ? null : dimensions.heightMm(),
                weights != null,
                weights == null
                        ? null : gramsOrNull(weights.emptyWeight()),
                weights == null
                        ? null : gramsOrNull(weights.grossWeightRating()),
                weights == null
                        ? null : gramsOrNull(weights.ratedPayloadCapacity()),
                organizationId,
                equipmentId
        );

        requireSingleRow(rows);
    }

    @Override
    public Optional<EquipmentSpecifications> findSpecificationsByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);

        return jdbcTemplate.query("""
                SELECT
                    s.length_mm,
                    s.width_mm,
                    s.height_mm,
                    s.weight_specifications_present,
                    s.empty_weight_grams,
                    s.gross_weight_rating_grams,
                    s.rated_payload_capacity_grams
                FROM equipment_specifications s
                JOIN equipment e ON e.id = s.equipment_id
                WHERE e.organization_id = ?
                  AND e.id = ?
                """,
                (rs, rowNum) -> {

                    Long lengthMm =
                            rs.getObject("length_mm", Long.class);

                    Long widthMm =
                            rs.getObject("width_mm", Long.class);

                    Long heightMm =
                            rs.getObject("height_mm", Long.class);

                    Dimensions dimensions =
                            lengthMm == null
                                    ? null
                                    : new Dimensions(
                                    lengthMm,
                                    widthMm,
                                    heightMm
                            );

                    WeightSpecifications weights =
                            rs.getBoolean(
                                    "weight_specifications_present"
                            )
                                    ? new WeightSpecifications(
                                    weightOrNull(rs.getObject(
                                            "empty_weight_grams",
                                            Long.class
                                    )),
                                    weightOrNull(rs.getObject(
                                            "gross_weight_rating_grams",
                                            Long.class
                                    )),
                                    weightOrNull(rs.getObject(
                                            "rated_payload_capacity_grams",
                                            Long.class
                                    ))
                            )
                                    : null;

                    return new EquipmentSpecifications(
                            dimensions,
                            weights
                    );
                },
                organizationId,
                equipmentId
        ).stream().findFirst();
    }

    @Override
    public void insertCapability(
            UUID organizationId,
            UUID equipmentId,
            EquipmentCapability capability
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);
        Objects.requireNonNull(capability);

        int rows = jdbcTemplate.update("""
                INSERT INTO equipment_capabilities (
                    equipment_id,
                    capability
                )
                SELECT e.id, ?
                FROM equipment e
                WHERE e.organization_id = ?
                  AND e.id = ?
                """,
                capability.name(),
                organizationId,
                equipmentId
        );

        requireSingleRow(rows);
    }

    @Override
    public Set<EquipmentCapability> findCapabilitiesByEquipmentId(
            UUID organizationId,
            UUID equipmentId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);

        List<EquipmentCapability> results =
                jdbcTemplate.query("""
                        SELECT c.capability
                        FROM equipment_capabilities c
                        JOIN equipment e
                          ON e.id = c.equipment_id
                        WHERE e.organization_id = ?
                          AND e.id = ?
                        """,
                        (rs, rowNum) ->
                                EquipmentCapability.valueOf(
                                        rs.getString("capability")
                                ),
                        organizationId,
                        equipmentId
                );

        Set<EquipmentCapability> capabilities =
                EnumSet.noneOf(EquipmentCapability.class);

        capabilities.addAll(results);

        return capabilities;
    }

    @Override
    public boolean removeCapability(
            UUID organizationId,
            UUID equipmentId,
            EquipmentCapability capability
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(equipmentId);
        Objects.requireNonNull(capability);

        int rows = jdbcTemplate.update("""
                DELETE FROM equipment_capabilities c
                USING equipment e
                WHERE c.equipment_id = e.id
                  AND e.organization_id = ?
                  AND e.id = ?
                  AND c.capability = ?
                """,
                organizationId,
                equipmentId,
                capability.name()
        );

        return rows == 1;
    }

    private static void requireSingleRow(int rows) {

        if (rows != 1) {
            throw new IllegalStateException(
                    "Expected exactly one equipment record"
            );
        }
    }

    private static Long gramsOrNull(Weight weight) {
        return weight == null ? null : weight.grams();
    }

    private static Weight weightOrNull(Long grams) {
        return grams == null ? null : new Weight(grams);
    }
}