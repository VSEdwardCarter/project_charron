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

class AdaptiveVerticalPlacementTest {

    private final UUID spaceId = UUID.randomUUID();

    private LoadCargoLine line(
            String name,
            long quantity,
            Boolean stackable,
            Long capacity,
            Boolean floorRequired,
            Long weight
    ) {

        var cargo = new Cargo(
                UUID.randomUUID(),
                name,
                null,
                null
        );

        cargo.setMeasurements(
                new CargoMeasurements(
                        weight == null
                                ? null
                                : new Weight(weight),
                        new Dimensions(1000, 1000, 500)
                )
        );

        cargo.setHandlingConstraints(
                new CargoHandlingConstraints(
                        stackable,
                        capacity == null
                                ? null
                                : new Weight(capacity),
                        floorRequired,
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

    private List<LoadCargoPlacement> generate(
            List<LoadCargoLine> lines,
            CargoSpaceSpecifications space
    ) {

        var placements =
                MixedCargoPlacementGenerator.generate(
                        lines,
                        spaceId,
                        space
                );

        var result = LoadPlanValidator.validate(
                lines,
                placements,
                Map.of(spaceId, space)
        );

        assertEquals(
                LoadPlanValidator.Status.VALID,
                result.status(),
                result.reason()
        );

        return placements;
    }

    @Test
    void avoidsStackingWhenEntireLoadFitsOnFloor() {

        var cargo = line(
                "Stackable Crate",
                2,
                true,
                500000L,
                false,
                100000L
        );

        var placements = generate(
                List.of(cargo),
                space(5000, 2000, 3000)
        );

        assertEquals(2, placements.size());

        assertTrue(
                placements.stream()
                        .allMatch(
                                p -> p.placement().zMm() == 0
                        )
        );
    }

    @Test
    void stacksOnlyWhenFloorCapacityIsExhausted() {

        var cargo = line(
                "Stackable Crate",
                5,
                true,
                500000L,
                false,
                100000L
        );

        var placements = generate(
                List.of(cargo),
                space(2000, 2000, 3000)
        );

        assertEquals(5, placements.size());

        long floorCount = placements.stream()
                .filter(p -> p.placement().zMm() == 0)
                .count();

        long elevatedCount = placements.stream()
                .filter(p -> p.placement().zMm() > 0)
                .count();

        assertEquals(4, floorCount);
        assertEquals(1, elevatedCount);
    }

    @Test
    void prioritizesCargoRequiringFloorPlacement() {

        var base = line(
                "Floor Required Crate",
                1,
                true,
                500000L,
                true,
                400000L
        );

        var upper = line(
                "Elevatable Crate",
                1,
                false,
                0L,
                false,
                100000L
        );

        // Deliberately supply the upper cargo first.

        var placements = generate(
                List.of(upper, base),
                space(1000, 1000, 3000)
        );

        assertEquals(base.id(),
                placements.getFirst().loadCargoLineId());

        assertEquals(
                0,
                placements.getFirst().placement().zMm()
        );

        assertEquals(
                500,
                placements.getLast().placement().zMm()
        );
    }

    @Test
    void generatesThreeLevelStackWithinCapacity() {

        var cargo = line(
                "Reinforced Crate",
                3,
                true,
                200000L,
                false,
                100000L
        );

        var placements = generate(
                List.of(cargo),
                space(1000, 1000, 1500)
        );

        assertEquals(
                List.of(0L, 500L, 1000L),
                placements.stream()
                        .map(p -> p.placement().zMm())
                        .toList()
        );
    }

    @Test
    void rejectsStackExceedingCumulativeCapacity() {

        var cargo = line(
                "Limited Capacity Crate",
                3,
                true,
                150000L,
                false,
                100000L
        );

        assertThrows(
                IllegalStateException.class,
                () -> generate(
                        List.of(cargo),
                        space(1000, 1000, 3000)
                )
        );
    }

    @Test
    void rejectsStackingNonLoadBearingCargo() {

        var cargo = line(
                "Non-stackable Cargo",
                2,
                false,
                0L,
                false,
                100000L
        );

        assertThrows(
                IllegalStateException.class,
                () -> generate(
                        List.of(cargo),
                        space(1000, 1000, 3000)
                )
        );
    }

    @Test
    void rejectsElevationWithUnknownPermission() {

        var cargo = line(
                "Unclassified Cargo",
                2,
                true,
                500000L,
                null,
                100000L
        );

        assertThrows(
                IllegalStateException.class,
                () -> generate(
                        List.of(cargo),
                        space(1000, 1000, 3000)
                )
        );
    }

    @Test
    void rejectsElevationWithUnknownWeight() {

        var cargo = line(
                "Unknown Weight Cargo",
                2,
                true,
                500000L,
                false,
                null
        );

        assertThrows(
                IllegalStateException.class,
                () -> generate(
                        List.of(cargo),
                        space(1000, 1000, 3000)
                )
        );
    }

    @Test
    void rejectsStackingWhenUsableHeightUnknown() {

        var cargo = line(
                "Stackable Crate",
                2,
                true,
                500000L,
                false,
                100000L
        );

        var openDeck = new CargoSpaceSpecifications(
                CargoSpaceType.OPEN_DECK,
                1000,
                1000,
                null
        );

        assertThrows(
                IllegalStateException.class,
                () -> generate(
                        List.of(cargo),
                        openDeck
                )
        );
    }

    @Test
    void rejectsStackExceedingAvailableHeight() {

        var cargo = line(
                "Stackable Crate",
                3,
                true,
                500000L,
                false,
                100000L
        );

        assertThrows(
                IllegalStateException.class,
                () -> generate(
                        List.of(cargo),
                        space(1000, 1000, 1000)
                )
        );
    }
}