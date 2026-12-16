package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.LoadingCargoCatalogLookup;
import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLoadingCargoCatalogLookup
        implements LoadingCargoCatalogLookup {

    private final JdbcTemplate jdbcTemplate;

    public JdbcLoadingCargoCatalogLookup(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public Optional<CargoDetails> findById(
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
                    length_mm,
                    width_mm,
                    height_mm,
                    weight_grams,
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
                (rs, rowNum) -> new CargoDetails(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getObject("length_mm", Long.class),
                        rs.getObject("width_mm", Long.class),
                        rs.getObject("height_mm", Long.class),
                        rs.getObject("weight_grams", Long.class),
                        CargoPackagingType.valueOf(
                                rs.getString("packaging_type")
                        ),
                        rs.getObject("packaging_enclosed", Boolean.class),
                        rs.getObject("packaging_palletized", Boolean.class),
                        rs.getObject("stackable", Boolean.class),
                        rs.getObject("max_supported_weight_grams", Long.class),
                        rs.getObject("floor_placement_required", Boolean.class),
                        CargoOrientationPolicy.valueOf(
                                rs.getString("orientation_policy")
                        )
                ),
                organizationId,
                cargoId
        ).stream().findFirst();
    }
}