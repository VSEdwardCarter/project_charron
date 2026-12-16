package com.charron.api.loading.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoLine;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CargoOrientationEnforcementTest {

    private final UUID spaceId = UUID.randomUUID();

    private final CargoSpaceSpecifications rotationRequiredSpace =
            new CargoSpaceSpecifications(
                    CargoSpaceType.ENCLOSED,
                    1200,
                    1800,
                    2500L
            );

    private final CargoSpaceSpecifications unrestrictedSpace =
            new CargoSpaceSpecifications(
                    CargoSpaceType.ENCLOSED,
                    3000,
                    2400,
                    2500L
            );

    private LoadCargoLine line(
            CargoOrientationPolicy policy
    ) {

        Cargo cargo = new Cargo(
                UUID.randomUUID(),
                "Equipment Crate",
                null,
                null
        );

        cargo.setMeasurements(
                new CargoMeasurements(
                        null,
                        new Dimensions(
                                1600,
                                1000,
                                1000
                        )
                )
        );

        cargo.setHandlingConstraints(
                new CargoHandlingConstraints(
                        null,
                        null,
                        null,
                        policy
                )
        );

        return new LoadCargoLine(
                UUID.randomUUID(),
                new CargoLine(cargo, 1)
        );
    }

    private LoadCargoPlacement rotatedPlacement(
            LoadCargoLine line
    ) {

        return new LoadCargoPlacement(
                line.id(),
                new CargoPlacement(
                        line.cargoId(),
                        spaceId,
                        0,
                        0,
                        0,
                        0,
                        CargoSpatialFeasibility
                                .Orientation.ROTATED_90
                )
        );
    }

    @ParameterizedTest
    @EnumSource(CargoOrientationPolicy.class)
    void originalOrientationAllowedForAllPolicies(
            CargoOrientationPolicy policy
    ) {

        var cargoLine = line(policy);

        var placements =
                MixedCargoPlacementGenerator.generate(
                        List.of(cargoLine),
                        spaceId,
                        unrestrictedSpace
                );

        assertEquals(1, placements.size());

        assertEquals(
                CargoSpatialFeasibility.Orientation.ORIGINAL,
                placements.getFirst()
                        .placement()
                        .orientation()
        );

        var result = LoadPlanValidator.validate(
                List.of(cargoLine),
                placements,
                Map.of(spaceId, unrestrictedSpace)
        );

        assertEquals(
                LoadPlanValidator.Status.VALID,
                result.status(),
                result.reason()
        );
    }

    @Test
    void rotatesCargoWhenExplicitlyPermitted() {

        var cargoLine = line(
                CargoOrientationPolicy.ROTATABLE_UPRIGHT
        );

        var placements =
                MixedCargoPlacementGenerator.generate(
                        List.of(cargoLine),
                        spaceId,
                        rotationRequiredSpace
                );

        assertEquals(1, placements.size());

        assertEquals(
                CargoSpatialFeasibility.Orientation.ROTATED_90,
                placements.getFirst()
                        .placement()
                        .orientation()
        );

        var result = LoadPlanValidator.validate(
                List.of(cargoLine),
                placements,
                Map.of(spaceId, rotationRequiredSpace)
        );

        assertEquals(
                LoadPlanValidator.Status.VALID,
                result.status(),
                result.reason()
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CargoOrientationPolicy.class,
            names = {"UNKNOWN", "FIXED_UPRIGHT"}
    )
    void generatorRejectsRequiredButProhibitedRotation(
            CargoOrientationPolicy policy
    ) {

        var cargoLine = line(policy);

        assertThrows(
                IllegalStateException.class,
                () -> MixedCargoPlacementGenerator.generate(
                        List.of(cargoLine),
                        spaceId,
                        rotationRequiredSpace
                )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CargoOrientationPolicy.class,
            names = {"UNKNOWN", "FIXED_UPRIGHT"}
    )
    void validatorRejectsUnauthorizedManualRotation(
            CargoOrientationPolicy policy
    ) {

        var cargoLine = line(policy);

        var result = LoadPlanValidator.validate(
                List.of(cargoLine),
                List.of(rotatedPlacement(cargoLine)),
                Map.of(spaceId, rotationRequiredSpace)
        );

        assertEquals(
                LoadPlanValidator.Status.INVALID,
                result.status()
        );

        assertTrue(
                result.reason().contains(
                        "orientation is not permitted"
                )
        );
    }

    @Test
    void validatorAcceptsAuthorizedManualRotation() {

        var cargoLine = line(
                CargoOrientationPolicy.ROTATABLE_UPRIGHT
        );

        var result = LoadPlanValidator.validate(
                List.of(cargoLine),
                List.of(rotatedPlacement(cargoLine)),
                Map.of(spaceId, rotationRequiredSpace)
        );

        assertEquals(
                LoadPlanValidator.Status.VALID,
                result.status(),
                result.reason()
        );
    }
}