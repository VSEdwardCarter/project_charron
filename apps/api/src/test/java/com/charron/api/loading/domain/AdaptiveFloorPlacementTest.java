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

class AdaptiveFloorPlacementTest {

    private final UUID spaceId = UUID.randomUUID();

    private LoadCargoLine line(
            String name,
            long length,
            long width,
            long quantity
    ) {

        Cargo cargo = new Cargo(
                UUID.randomUUID(),
                name,
                null,
                null
        );

        cargo.setMeasurements(
                new CargoMeasurements(
                        new Weight(100000),
                        new Dimensions(length, width, 500)
                )
        );

        cargo.setHandlingConstraints(
                new CargoHandlingConstraints(
                        true,
                        new Weight(500000),
                        false,
                        CargoOrientationPolicy.FIXED_UPRIGHT
                )
        );

        return new LoadCargoLine(
                UUID.randomUUID(),
                new CargoLine(cargo, quantity)
        );
    }

    private CargoSpaceSpecifications space(
            long length,
            long width
    ) {

        return new CargoSpaceSpecifications(
                CargoSpaceType.ENCLOSED,
                length,
                width,
                3000L
        );
    }

    private void assertValidFloorArrangement(
            List<LoadCargoLine> lines,
            List<LoadCargoPlacement> placements,
            CargoSpaceSpecifications space
    ) {

        var validation = LoadPlanValidator.validate(
                lines,
                placements,
                Map.of(spaceId, space)
        );

        assertEquals(
                LoadPlanValidator.Status.VALID,
                validation.status(),
                validation.reason()
        );

        assertTrue(
                placements.stream()
                        .allMatch(
                                placement ->
                                        placement.placement().zMm() == 0
                        )
        );

        long expectedUnits = lines.stream()
                .mapToLong(LoadCargoLine::quantity)
                .sum();

        assertEquals(expectedUnits, placements.size());
    }

    @Test
    void retainsOriginalSequenceWhenItFits() {

        var first = line("Small Crate", 500, 500, 1);
        var second = line("Large Crate", 1000, 1000, 1);

        var lines = List.of(first, second);
        var space = space(3000, 2000);

        var placements = MixedCargoPlacementGenerator.generate(
                lines,
                spaceId,
                space
        );

        assertEquals(
                first.id(),
                placements.getFirst().loadCargoLineId()
        );

        assertValidFloorArrangement(
                lines,
                placements,
                space
        );
    }

    @Test
    void alternativeSequenceRecoversFailedFloorArrangement() {

        var small = line(
                "Narrow Crate",
                2000, 1000, 1
        );

        var large = line(
                "Wide Crate",
                3000, 2000, 1
        );

        var medium = line(
                "Medium Crate",
                2000, 2000, 1
        );

        var lines = List.of(small, large, medium);

        var space = space(5000, 3000);

        var placements = MixedCargoPlacementGenerator.generate(
                lines,
                spaceId,
                space
        );

        assertEquals(
                large.id(),
                placements.getFirst().loadCargoLineId()
        );

        assertValidFloorArrangement(
                lines,
                placements,
                space
        );
    }

    @Test
    void avoidsUnnecessaryStackingWhenFloorSpaceAvailable() {

        var cargo = line(
                "Stackable Crate",
                1000, 1000, 3
        );

        var lines = List.of(cargo);
        var space = space(5000, 2000);

        var placements = MixedCargoPlacementGenerator.generate(
                lines,
                spaceId,
                space
        );

        assertValidFloorArrangement(
                lines,
                placements,
                space
        );
    }

    @Test
    void reportsFailureWhenFloorStrategiesAreExhausted() {

        var cargo = line(
                "Floor Required Crate",
                1100, 1100, 2
        );

        cargo.cargoLine()
                .cargo()
                .setHandlingConstraints(
                        new CargoHandlingConstraints(
                                true,
                                new Weight(500000),
                                true,
                                CargoOrientationPolicy.FIXED_UPRIGHT
                        )
                );

        var space = space(2000, 2000);

        var exception = assertThrows(
                IllegalStateException.class,
                () -> MixedCargoPlacementGenerator.generate(
                        List.of(cargo),
                        spaceId,
                        space
                )
        );

        assertTrue(
                exception.getMessage().contains(
                        "available floor placement strategies"
                )
        );
    }

    @Test
    void alternativeSequencesPreserveOrientationRestrictions() {

        var cargo = line(
                "Fixed Orientation Cargo",
                2500, 1000, 1
        );

        var space = space(1500, 3000);

        assertThrows(
                IllegalStateException.class,
                () -> MixedCargoPlacementGenerator.generate(
                        List.of(cargo),
                        spaceId,
                        space
                )
        );
    }
}