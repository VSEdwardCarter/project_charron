package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.common.measurement.Weight;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SyntheticDatasetTest {

    private final SyntheticDataset dataset =
            SyntheticDataset.load();

    @Test
    void loadsCompleteBundledDataset() {

        assertEquals(
                13943,
                dataset.totalRecords()
        );

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            assertEquals(
                    table.expectedCount(),
                    dataset.rows(table).size(),
                    table.tableName()
            );
        }
    }

    @Test
    void everyRecordMatchesItsColumnDefinition() {

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            for (List<String> row : dataset.rows(table)) {

                assertEquals(
                        table.columns().size(),
                        row.size(),
                        table.tableName()
                );
            }
        }
    }

    @Test
    void templateIdentifiersAreValidAndUnique() {

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            Set<UUID> identifiers = new HashSet<>();

            for (List<String> row : dataset.rows(table)) {

                UUID identifier =
                        UUID.fromString(row.getFirst());

                assertTrue(
                        identifiers.add(identifier),
                        "Duplicate template identifier: "
                                + table.tableName()
                );
            }
        }
    }

    @Test
    void repeatedLoadsProduceIdenticalRecords() {

        SyntheticDataset second =
                SyntheticDataset.load();

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            assertEquals(
                    dataset.rows(table),
                    second.rows(table)
            );
        }
    }

    private List<List<String>> cargoRows() {

        return dataset.rows(
                SyntheticDataset.Table.CARGO
        );
    }

    private String cargoValue(
            List<String> row,
            String column
    ) {

        int index = SyntheticDataset.Table.CARGO
                .columns()
                .indexOf(column);

        assertTrue(index >= 0, column);

        return row.get(index);
    }

    private long countCargo(
            String column,
            String value
    ) {

        return cargoRows().stream()
                .filter(row -> value.equals(
                        cargoValue(row, column)
                ))
                .count();
    }

    private Boolean nullableBoolean(String value) {

        return switch (value) {
            case "" -> null;
            case "true" -> true;
            case "false" -> false;

            default -> throw new IllegalArgumentException(
                    "Invalid synthetic boolean: " + value
            );
        };
    }

    @Test
    void cargoCatalogIncludesAllHandlingColumns() {

        assertEquals(
                List.of(
                        "id",
                        "name",
                        "reference",
                        "description",
                        "weight_grams",
                        "length_mm",
                        "width_mm",
                        "height_mm",
                        "packaging_type",
                        "packaging_enclosed",
                        "packaging_palletized",
                        "stackable",
                        "max_supported_weight_grams",
                        "floor_placement_required",
                        "orientation_policy"
                ),
                SyntheticDataset.Table.CARGO.columns()
        );

        assertEquals(50, cargoRows().size());
    }

    @Test
    void cargoCatalogContainsExpectedPackagingDiversity() {

        assertEquals(19, countCargo("packaging_type", "CARTON"));
        assertEquals(10, countCargo("packaging_type", "CRATED"));
        assertEquals(20, countCargo("packaging_type", "PALLETIZED"));
        assertEquals(1, countCargo("packaging_type", "UNKNOWN"));
    }

    @Test
    void cargoCatalogContainsExpectedPackagingFlags() {

        assertEquals(29, countCargo("packaging_enclosed", "true"));
        assertEquals(20, countCargo("packaging_enclosed", "false"));
        assertEquals(1, countCargo("packaging_enclosed", ""));

        assertEquals(20, countCargo("packaging_palletized", "true"));
        assertEquals(29, countCargo("packaging_palletized", "false"));
        assertEquals(1, countCargo("packaging_palletized", ""));
    }

    @Test
    void cargoCatalogContainsExpectedStackabilityDiversity() {

        assertEquals(24, countCargo("stackable", "true"));
        assertEquals(21, countCargo("stackable", "false"));
        assertEquals(5, countCargo("stackable", ""));
    }

    @Test
    void cargoCatalogContainsExpectedSupportCapacities() {

        String column = "max_supported_weight_grams";

        assertEquals(21, countCargo(column, "0"));
        assertEquals(6, countCargo(column, "40000"));
        assertEquals(6, countCargo(column, "60000"));
        assertEquals(6, countCargo(column, "350000"));
        assertEquals(6, countCargo(column, "500000"));
        assertEquals(5, countCargo(column, ""));
    }

    @Test
    void cargoCatalogContainsExpectedFloorPlacementDiversity() {

        assertEquals(
                11,
                countCargo("floor_placement_required", "true")
        );

        assertEquals(
                34,
                countCargo("floor_placement_required", "false")
        );

        assertEquals(
                5,
                countCargo("floor_placement_required", "")
        );
    }

    @Test
    void cargoCatalogContainsExpectedOrientationDiversity() {

        assertEquals(
                21,
                countCargo("orientation_policy", "FIXED_UPRIGHT")
        );

        assertEquals(
                24,
                countCargo("orientation_policy", "ROTATABLE_UPRIGHT")
        );

        assertEquals(
                5,
                countCargo("orientation_policy", "UNKNOWN")
        );
    }

    @Test
    void everyCargoRecordSatisfiesDomainHandlingConstraints() {

        for (var row : cargoRows()) {

            String reference = cargoValue(row, "reference");

            assertDoesNotThrow(() -> {

                CargoPackagingType.valueOf(
                        cargoValue(row, "packaging_type")
                );

                nullableBoolean(
                        cargoValue(row, "packaging_enclosed")
                );

                nullableBoolean(
                        cargoValue(row, "packaging_palletized")
                );

                String supportedWeight = cargoValue(
                        row,
                        "max_supported_weight_grams"
                );

                Weight capacity = supportedWeight.isEmpty()
                        ? null
                        : new Weight(
                                Long.parseLong(supportedWeight)
                        );

                new CargoHandlingConstraints(
                        nullableBoolean(
                                cargoValue(row, "stackable")
                        ),
                        capacity,
                        nullableBoolean(
                                cargoValue(
                                        row,
                                        "floor_placement_required"
                                )
                        ),
                        CargoOrientationPolicy.valueOf(
                                cargoValue(row, "orientation_policy")
                        )
                );

            }, reference);
        }
    }

    @Test
    void fullyUnclassifiedCargoPreservesUnknownValues() {

        var row = cargoRows().stream()
                .filter(item -> "OFF-010".equals(
                        cargoValue(item, "reference")
                ))
                .findFirst()
                .orElseThrow();

        assertEquals("UNKNOWN", cargoValue(row, "packaging_type"));
        assertEquals("", cargoValue(row, "packaging_enclosed"));
        assertEquals("", cargoValue(row, "packaging_palletized"));
        assertEquals("", cargoValue(row, "stackable"));
        assertEquals("", cargoValue(row, "max_supported_weight_grams"));
        assertEquals("", cargoValue(row, "floor_placement_required"));
        assertEquals("UNKNOWN", cargoValue(row, "orientation_policy"));
    }

    @Test
    void datasetRowsCannotBeModified() {

        var rows = dataset.rows(
                SyntheticDataset.Table.EQUIPMENT
        );

        assertThrows(
                UnsupportedOperationException.class,
                rows::clear
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> rows.getFirst().set(0, "invalid")
        );
    }
}