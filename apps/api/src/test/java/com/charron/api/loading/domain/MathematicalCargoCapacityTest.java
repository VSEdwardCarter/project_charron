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

class MathematicalCargoCapacityTest {

    private final UUID spaceId = UUID.randomUUID();

    private LoadCargoLine line(
            long length,
            long width,
            long height,
            long quantity,
            Boolean floorRequired
    ) {

        Cargo cargo = new Cargo(
                UUID.randomUUID(),
                "Capacity Test Cargo",
                null,
                null
        );

        cargo.setMeasurements(
                new CargoMeasurements(
                        new Weight(100000L),
                        new Dimensions(
                                length,
                                width,
                                height
                        )
                )
        );

        cargo.setHandlingConstraints(
                new CargoHandlingConstraints(
                        true,
                        new Weight(500000L),
                        floorRequired,
                        CargoOrientationPolicy.FIXED_UPRIGHT
                )
        );

        return new LoadCargoLine(
                UUID.randomUUID(),
                new CargoLine(cargo, quantity)
        );
    }

    private CargoSpaceSpecifications enclosed(
            long length,
            long width,
            long height
    ) {

        return new CargoSpaceSpecifications(
                CargoSpaceType.ENCLOSED,
                length,
                width,
                height
        );
    }

    private List<LoadCargoPlacement> generateAndValidate(
            List<LoadCargoLine> lines,
            CargoSpaceSpecifications space
    ) {

        var placements = MixedCargoPlacementGenerator.generate(
                lines,
                spaceId,
                space
        );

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

        assertEquals(
                lines.stream()
                        .mapToLong(LoadCargoLine::quantity)
                        .sum(),
                placements.size()
        );

        return placements;
    }

    @Test
    void rejectsTotalVolumeExceedingAvailableCapacity() {

        var cargo = line(
                1000, 1000, 500,
                3,
                false
        );

        var exception = assertThrows(
                IllegalStateException.class,
                () -> MixedCargoPlacementGenerator.generate(
                        List.of(cargo),
                        spaceId,
                        enclosed(1000, 1000, 1000)
                )
        );

        assertTrue(
                exception.getMessage().contains(
                        "Total cargo volume exceeds"
                ),
                exception.getMessage()
        );
    }

    @Test
    void acceptsExactMandatoryFloorArea() {

        var cargo = line(
                1000, 1000, 500,
                4,
                true
        );

        var placements = generateAndValidate(
                List.of(cargo),
                enclosed(2000, 2000, 2000)
        );

        assertTrue(
                placements.stream().allMatch(
                        p -> p.placement().zMm() == 0
                )
        );
    }

    @Test
    void acceptsExactTotalVolume() {

        var cargo = line(
                1000, 1000, 500,
                2,
                false
        );

        var placements = generateAndValidate(
                List.of(cargo),
                enclosed(1000, 1000, 1000)
        );

        assertEquals(
                List.of(0L, 500L),
                placements.stream()
                        .map(p -> p.placement().zMm())
                        .toList()
        );
    }

    @Test
    void unknownElevationPermissionRequiresFloorCapacity() {

        var cargo = line(
                1000, 1000, 500,
                2,
                null
        );

        var exception = assertThrows(
                IllegalStateException.class,
                () -> MixedCargoPlacementGenerator.generate(
                        List.of(cargo),
                        spaceId,
                        enclosed(1000, 1000, 3000)
                )
        );

        assertTrue(
                exception.getMessage().contains(
                        "Required cargo floor area exceeds"
                ),
                exception.getMessage()
        );
    }

    @Test
    void permitsFloorPlacementWithUnknownUsableHeight() {

        var cargo = line(
                1000, 1000, 500,
                2,
                false
        );

        var openDeck = new CargoSpaceSpecifications(
                CargoSpaceType.OPEN_DECK,
                2000,
                1000,
                null
        );

        var placements = generateAndValidate(
                List.of(cargo),
                openDeck
        );

        assertTrue(
                placements.stream().allMatch(
                        p -> p.placement().zMm() == 0
                )
        );
    }

    @Test
    void rejectsExcessMandatoryFloorAreaWithUnknownHeight() {

        var cargo = line(
                1000, 1000, 500,
                3,
                true
        );

        var openDeck = new CargoSpaceSpecifications(
                CargoSpaceType.OPEN_DECK,
                2000,
                1000,
                null
        );

        var exception = assertThrows(
                IllegalStateException.class,
                () -> MixedCargoPlacementGenerator.generate(
                        List.of(cargo),
                        spaceId,
                        openDeck
                )
        );

        assertTrue(
                exception.getMessage().contains(
                        "Required cargo floor area exceeds"
                ),
                exception.getMessage()
        );
    }

    @Test
    void handlesAreaAndVolumeBeyondLongCapacity() {

        long dimension = 4_000_000_000L;

        var cargo = line(
                dimension,
                dimension,
                dimension,
                1,
                true
        );

        var placements = generateAndValidate(
                List.of(cargo),
                enclosed(
                        dimension,
                        dimension,
                        dimension
                )
        );

        assertEquals(1, placements.size());
    }

    @Test
    void rejectsExcessiveAreaWithoutArithmeticOverflow() {

        long dimension = 4_000_000_000L;

        var cargo = line(
                dimension,
                dimension,
                dimension,
                2,
                true
        );

        var exception = assertThrows(
                IllegalStateException.class,
                () -> MixedCargoPlacementGenerator.generate(
                        List.of(cargo),
                        spaceId,
                        enclosed(
                                dimension,
                                dimension,
                                dimension
                        )
                )
        );

        assertTrue(
                exception.getMessage().contains(
                        "Required cargo floor area exceeds"
                ),
                exception.getMessage()
        );
    }

    @Test
    void rejectsExcessiveVolumeWithoutArithmeticOverflow() {

        long dimension = 4_000_000_000L;

        var cargo = line(
                dimension,
                dimension,
                dimension,
                2,
                false
        );

        var exception = assertThrows(
                IllegalStateException.class,
                () -> MixedCargoPlacementGenerator.generate(
                        List.of(cargo),
                        spaceId,
                        enclosed(
                                dimension,
                                dimension,
                                dimension
                        )
                )
        );

        assertTrue(
                exception.getMessage().contains(
                        "Total cargo volume exceeds"
                ),
                exception.getMessage()
        );
    }
}