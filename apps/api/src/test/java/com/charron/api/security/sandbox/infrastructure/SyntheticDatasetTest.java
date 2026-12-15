package com.charron.api.security.sandbox.infrastructure;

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