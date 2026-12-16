package com.charron.api.loading.domain;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoLine;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CargoStackingValidatorTest {

    private final UUID spaceId = UUID.randomUUID();

    private final CargoSpaceSpecifications space =
            new CargoSpaceSpecifications(
                    CargoSpaceType.ENCLOSED,
                    6000,
                    2400,
                    3000L
            );

    private LoadCargoLine line(
            String name,
            long length,
            long width,
            long height,
            Long weightGrams,
            Boolean stackable,
            Long supportedWeightGrams,
            Boolean floorRequired
    ) {

        Cargo cargo = new Cargo(
                UUID.randomUUID(),
                name,
                null,
                null
        );

        cargo.setMeasurements(
                new CargoMeasurements(
                        weightGrams == null
                                ? null
                                : new Weight(weightGrams),
                        new Dimensions(length, width, height)
                )
        );

        cargo.setHandlingConstraints(
                new CargoHandlingConstraints(
                        stackable,
                        supportedWeightGrams == null
                                ? null
                                : new Weight(supportedWeightGrams),
                        floorRequired,
                        CargoOrientationPolicy.ROTATABLE_UPRIGHT
                )
        );

        return new LoadCargoLine(
                UUID.randomUUID(),
                new CargoLine(cargo, 1)
        );
    }

    private LoadCargoLine base(Long capacity) {

        return line(
                "Base Crate",
                1200, 1200, 500,
                400000L,
                true,
                capacity,
                true
        );
    }

    private LoadCargoLine upper() {

        return line(
                "Upper Crate",
                600, 600, 500,
                100000L,
                false,
                0L,
                false
        );
    }

    private LoadCargoPlacement place(
            LoadCargoLine line,
            long x,
            long y,
            long z
    ) {

        return new LoadCargoPlacement(
                line.id(),
                new CargoPlacement(
                        line.cargoId(),
                        spaceId,
                        0,
                        x,
                        y,
                        z,
                        CargoSpatialFeasibility.Orientation.ORIGINAL
                )
        );
    }

    private LoadPlanValidator.Result validate(
            List<LoadCargoLine> lines,
            List<LoadCargoPlacement> placements
    ) {

        return LoadPlanValidator.validate(
                lines,
                placements,
                Map.of(spaceId, space)
        );
    }

    private void assertResult(
            LoadPlanValidator.Status expected,
            LoadPlanValidator.Result result,
            String expectedReason
    ) {

        assertEquals(
                expected,
                result.status(),
                result.reason()
        );

        if (expectedReason != null) {

            assertTrue(
                    result.reason().contains(expectedReason),
                    result.reason()
            );
        }
    }

    @Test
    void acceptsProperlySupportedCargo() {

        var base = base(100000L);
        var upper = upper();

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.VALID,
                result,
                null
        );
    }

    @Test
    void acceptsThreeLevelStackWithinCapacity() {

        var base = base(300000L);

        var middle = line(
                "Middle Crate",
                1000, 1000, 500,
                200000L,
                true,
                100000L,
                false
        );

        var top = upper();

        var result = validate(
                List.of(base, middle, top),
                List.of(
                        place(base, 0, 0, 0),
                        place(middle, 0, 0, 500),
                        place(top, 0, 0, 1000)
                )
        );

        assertResult(
                LoadPlanValidator.Status.VALID,
                result,
                null
        );
    }

    @Test
    void rejectsCumulativeWeightExceedingBaseCapacity() {

        var base = base(250000L);

        var middle = line(
                "Middle Crate",
                1000, 1000, 500,
                200000L,
                true,
                150000L,
                false
        );

        var top = upper();

        var result = validate(
                List.of(base, middle, top),
                List.of(
                        place(base, 0, 0, 0),
                        place(middle, 0, 0, 500),
                        place(top, 0, 0, 1000)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "load-bearing capacity"
        );
    }

    @Test
    void acceptsMultipleUnitsOnOneSupportingSurface() {

        var base = base(200000L);
        var first = upper();
        var second = upper();

        var result = validate(
                List.of(base, first, second),
                List.of(
                        place(base, 0, 0, 0),
                        place(first, 0, 0, 500),
                        place(second, 600, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.VALID,
                result,
                null
        );
    }

    @Test
    void rejectsCombinedWeightOnSupportingSurface() {

        var base = base(150000L);
        var first = upper();
        var second = upper();

        var result = validate(
                List.of(base, first, second),
                List.of(
                        place(base, 0, 0, 0),
                        place(first, 0, 0, 500),
                        place(second, 600, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "load-bearing capacity"
        );
    }

    @Test
    void rejectsElevatedCargoRequiringFloorPlacement() {

        var base = base(500000L);

        var upper = line(
                "Floor Required Equipment",
                600, 600, 500,
                100000L,
                false,
                0L,
                true
        );

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "requires floor placement"
        );
    }

    @Test
    void rejectsCargoSupportedByNonStackableCargo() {

        var base = line(
                "Non-stackable Equipment",
                1200, 1200, 500,
                400000L,
                false,
                0L,
                true
        );

        var upper = upper();

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "not stackable"
        );
    }

    @Test
    void rejectsFloatingCargo() {

        var upper = upper();

        var result = validate(
                List.of(upper),
                List.of(
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "lacks complete structural support"
        );
    }

    @Test
    void rejectsVerticalGapBetweenCargoUnits() {

        var base = base(500000L);
        var upper = upper();

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 501)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "lacks complete structural support"
        );
    }

    @Test
    void rejectsCargoOverhangingSupportingSurface() {

        var base = base(500000L);
        var upper = upper();

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 900, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "lacks complete structural support"
        );
    }

    @Test
    void rejectsCargoBridgingMultipleSupportingUnits() {

        var first = base(500000L);
        var second = base(500000L);

        var upper = line(
                "Bridging Crate",
                1800, 600, 500,
                100000L,
                false,
                0L,
                false
        );

        var result = validate(
                List.of(first, second, upper),
                List.of(
                        place(first, 0, 0, 0),
                        place(second, 1200, 0, 0),
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "lacks complete structural support"
        );
    }

    @Test
    void reportsIndeterminateWhenSupportingCapacityUnknown() {

        var base = base(null);
        var upper = upper();

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INDETERMINATE,
                result,
                "capacity is unknown"
        );
    }

    @Test
    void reportsIndeterminateWhenElevatedWeightUnknown() {

        var base = base(500000L);

        var upper = line(
                "Unknown Weight Cargo",
                600, 600, 500,
                null,
                false,
                0L,
                false
        );

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INDETERMINATE,
                result,
                "known positive weight"
        );
    }

    @Test
    void reportsIndeterminateWhenElevationPermissionUnknown() {

        var base = base(500000L);

        var upper = line(
                "Unknown Handling Cargo",
                600, 600, 500,
                100000L,
                false,
                0L,
                null
        );

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INDETERMINATE,
                result,
                "Elevated placement permission is unknown"
        );
    }

    @Test
    void acceptsFloorPlacementWithUnknownHandlingCharacteristics() {

        var cargo = line(
                "Unclassified Cargo",
                1200, 1200, 500,
                null,
                null,
                null,
                null
        );

        var result = validate(
                List.of(cargo),
                List.of(
                        place(cargo, 0, 0, 0)
                )
        );

        assertResult(
                LoadPlanValidator.Status.VALID,
                result,
                null
        );
    }

    @Test
    void reportsIndeterminateWhenUsableHeightUnknown() {

        var base = base(500000L);
        var upper = upper();

        var openDeck = new CargoSpaceSpecifications(
                CargoSpaceType.OPEN_DECK,
                6000,
                2400,
                null
        );

        var result = LoadPlanValidator.validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 500)
                ),
                Map.of(spaceId, openDeck)
        );

        assertResult(
                LoadPlanValidator.Status.INDETERMINATE,
                result,
                "known usable height"
        );
    }

    @Test
    void rejectsStackExceedingUsableHeight() {

        var base = base(500000L);

        var upper = line(
                "Tall Crate",
                600, 600, 2600,
                100000L,
                false,
                0L,
                false
        );

        var result = validate(
                List.of(base, upper),
                List.of(
                        place(base, 0, 0, 0),
                        place(upper, 0, 0, 500)
                )
        );

        assertResult(
                LoadPlanValidator.Status.INVALID,
                result,
                "height boundary"
        );
    }
}