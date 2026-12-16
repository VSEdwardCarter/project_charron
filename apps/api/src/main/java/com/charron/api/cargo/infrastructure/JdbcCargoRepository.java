
package com.charron.api.cargo.infrastructure;

import com.charron.api.cargo.application.CargoRepository;
import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoPackaging;
import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCargoRepository implements CargoRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcCargoRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<Cargo> CARGO_ROW_MAPPER =
            (rs, rowNum) -> {

                Cargo cargo = new Cargo(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("reference"),
                        rs.getString("description")
                );

                Long weightGrams =
                        rs.getObject("weight_grams", Long.class);

                Long lengthMm =
                        rs.getObject("length_mm", Long.class);

                Long widthMm =
                        rs.getObject("width_mm", Long.class);

                Long heightMm =
                        rs.getObject("height_mm", Long.class);

                Weight weight = weightGrams == null
                        ? null
                        : new Weight(weightGrams);

                Dimensions dimensions = null;

                if (lengthMm != null
                        && widthMm != null
                        && heightMm != null) {

                    dimensions = new Dimensions(
                            lengthMm,
                            widthMm,
                            heightMm
                    );
                }

                if (weight != null || dimensions != null) {
                    cargo.setMeasurements(
                            new CargoMeasurements(
                                    weight,
                                    dimensions
                            )
                    );
                }

                cargo.setPackaging(
                        new CargoPackaging(
                                CargoPackagingType.valueOf(
                                        rs.getString("packaging_type")
                                ),
                                rs.getObject(
                                        "packaging_enclosed",
                                        Boolean.class
                                ),
                                rs.getObject(
                                        "packaging_palletized",
                                        Boolean.class
                                )
                        )
                );

                Long supportedWeightGrams = rs.getObject(
                        "max_supported_weight_grams",
                        Long.class
                );

                cargo.setHandlingConstraints(
                        new CargoHandlingConstraints(
                                rs.getObject(
                                        "stackable",
                                        Boolean.class
                                ),
                                supportedWeightGrams == null
                                        ? null
                                        : new Weight(supportedWeightGrams),
                                rs.getObject(
                                        "floor_placement_required",
                                        Boolean.class
                                ),
                                CargoOrientationPolicy.valueOf(
                                        rs.getString("orientation_policy")
                                )
                        )
                );

                return cargo;
            };

    @Override
    public void insert(UUID organizationId, Cargo cargo) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                cargo,
                "Cargo is required"
        );

        CargoMeasurements measurements =
                cargo.getMeasurements();

        Long weightGrams = null;
        Long lengthMm = null;
        Long widthMm = null;
        Long heightMm = null;

        if (measurements != null) {

            if (measurements.weight() != null) {

                weightGrams = measurements.weight().grams();

                if (weightGrams <= 0) {
                    throw new IllegalArgumentException(
                            "Cargo weight must be greater than zero"
                    );
                }
            }

            if (measurements.dimensions() != null) {

                Dimensions dimensions =
                        measurements.dimensions();

                lengthMm = dimensions.lengthMm();
                widthMm = dimensions.widthMm();
                heightMm = dimensions.heightMm();
            }
        }

        CargoPackaging packaging = cargo.getPackaging();

        CargoHandlingConstraints handling =
                cargo.getHandlingConstraints();

        Long maxSupportedWeightGrams =
                handling.maxSupportedWeight() == null
                        ? null
                        : handling.maxSupportedWeight().grams();

        jdbcTemplate.update("""
            INSERT INTO cargo (
                organization_id,
                id,
                name,
                reference,
                description,
                weight_grams,
                length_mm,
                width_mm,
                height_mm,
                packaging_type,
                packaging_enclosed,
                packaging_palletized,
                stackable,
                max_supported_weight_grams,
                floor_placement_required,
                orientation_policy
            )
            VALUES (
                ?, ?, ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?
            )
            """,
                organizationId,
                cargo.getId(),
                cargo.getName(),
                cargo.getReference(),
                cargo.getDescription(),
                weightGrams,
                lengthMm,
                widthMm,
                heightMm,
                packaging.type().name(),
                packaging.enclosed(),
                packaging.palletized(),
                handling.stackable(),
                maxSupportedWeightGrams,
                handling.floorPlacementRequired(),
                handling.orientationPolicy().name()
        );
    }

    @Override
    public Optional<Cargo> findById(
            UUID organizationId,
            UUID cargoId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                cargoId,
                "Cargo ID is required"
        );

        return jdbcTemplate.query("""
            SELECT
                id,
                name,
                reference,
                description,
                weight_grams,
                length_mm,
                width_mm,
                height_mm,
                packaging_type,
                packaging_enclosed,
                packaging_palletized,
                stackable,
                max_supported_weight_grams,
                floor_placement_required,
                orientation_policy
            FROM cargo
            WHERE organization_id = ?
              AND id = ?
            """,
                CARGO_ROW_MAPPER,
                organizationId,
                cargoId
        ).stream().findFirst();
    }

    @Override
    public List<Cargo> findAll(UUID organizationId) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        return jdbcTemplate.query("""
            SELECT
                id,
                name,
                reference,
                description,
                weight_grams,
                length_mm,
                width_mm,
                height_mm,
                packaging_type,
                packaging_enclosed,
                packaging_palletized,
                stackable,
                max_supported_weight_grams,
                floor_placement_required,
                orientation_policy
            FROM cargo
            WHERE organization_id = ?
            ORDER BY name, id
            """,
                CARGO_ROW_MAPPER,
                organizationId
        );
    }
}
