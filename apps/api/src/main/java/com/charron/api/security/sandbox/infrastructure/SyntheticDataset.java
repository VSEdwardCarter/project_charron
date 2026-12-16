package com.charron.api.security.sandbox.infrastructure;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public final class SyntheticDataset {

    private static final String RESOURCE_ROOT =
            "/synthetic/colorado-distribution/";

    public enum Table {

        OPERATIONAL_LOCATIONS(
                "operational_locations",
                103,
                "id,geographic_reference_id,name,location_type,"
                        + "street_address,city,state_province,"
                        + "country_code,latitude,longitude,"
                        + "coordinate_source"
        ),

        EQUIPMENT(
                "equipment",
                20,
                "id,name,category,vin"
        ),

        EQUIPMENT_SPECIFICATIONS(
                "equipment_specifications",
                20,
                "equipment_id,length_mm,width_mm,height_mm,"
                        + "weight_specifications_present,"
                        + "empty_weight_grams,"
                        + "gross_weight_rating_grams,"
                        + "rated_payload_capacity_grams"
        ),

        EQUIPMENT_CARGO_SPACES(
                "equipment_cargo_spaces",
                15,
                "id,equipment_id,name,space_type,"
                        + "usable_length_mm,usable_width_mm,"
                        + "usable_height_mm"
        ),

        CARGO(
                "cargo",
                50,
                "id,name,reference,description,weight_grams,"
                        + "length_mm,width_mm,height_mm,"
                        + "packaging_type,packaging_enclosed,"
                        + "packaging_palletized,stackable,"
                        + "max_supported_weight_grams,"
                        + "floor_placement_required,"
                        + "orientation_policy"
        ),

        SHIPMENTS(
                "shipments",
                5000,
                "id,reference,origin_location_id,"
                        + "destination_location_id,"
                        + "available_for_pickup_at,"
                        + "delivery_window_start,"
                        + "delivery_window_end,status"
        ),

        SHIPMENT_CARGO(
                "shipment_cargo",
                8735,
                "id,shipment_id,cargo_id,quantity"
        );

        private final String tableName;
        private final int expectedCount;
        private final List<String> columns;

        Table(
                String tableName,
                int expectedCount,
                String header
        ) {

            this.tableName = tableName;
            this.expectedCount = expectedCount;
            this.columns = List.of(header.split(","));
        }

        public String tableName() {
            return tableName;
        }

        public int expectedCount() {
            return expectedCount;
        }

        public List<String> columns() {
            return columns;
        }

        public String header() {
            return String.join(",", columns);
        }
    }

    private final Map<Table, List<List<String>>> records;

    private SyntheticDataset(
            Map<Table, List<List<String>>> records
    ) {

        this.records = Collections.unmodifiableMap(
                new EnumMap<>(records)
        );
    }

    public static SyntheticDataset load() {

        Map<Table, List<List<String>>> records =
                new EnumMap<>(Table.class);

        for (Table table : Table.values()) {

            records.put(
                    table,
                    readTable(table)
            );
        }

        return new SyntheticDataset(records);
    }

    public List<List<String>> rows(Table table) {

        return records.get(table);
    }

    public int totalRecords() {

        return records.values()
                .stream()
                .mapToInt(List::size)
                .sum();
    }

    private static List<List<String>> readTable(
            Table table
    ) {

        String resource =
                RESOURCE_ROOT
                        + table.tableName()
                        + ".csv";

        InputStream stream =
                SyntheticDataset.class
                        .getResourceAsStream(resource);

        if (stream == null) {

            throw new IllegalStateException(
                    "Synthetic dataset resource missing: "
                            + resource
            );
        }

        List<List<String>> rows =
                new ArrayList<>(table.expectedCount());

        try (
                BufferedReader reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        stream,
                                        StandardCharsets.UTF_8
                                )
                        )
        ) {

            String header = reader.readLine();

            if (!table.header().equals(header)) {

                throw new IllegalStateException(
                        "Unexpected synthetic dataset header: "
                                + table.tableName()
                );
            }

            String line;
            int lineNumber = 1;

            while ((line = reader.readLine()) != null) {

                lineNumber++;

                if (rows.size() >= table.expectedCount()) {

                    throw new IllegalStateException(
                            "Synthetic dataset exceeds "
                                    + "expected record count: "
                                    + table.tableName()
                    );
                }

                List<String> values =
                        parseLine(line);

                if (values.size()
                        != table.columns().size()) {

                    throw new IllegalStateException(
                            "Invalid synthetic dataset row: "
                                    + table.tableName()
                                    + ":"
                                    + lineNumber
                    );
                }

                rows.add(List.copyOf(values));
            }

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "Unable to read synthetic dataset: "
                            + resource,
                    exception
            );
        }

        if (rows.size() != table.expectedCount()) {

            throw new IllegalStateException(
                    "Unexpected synthetic dataset count: "
                            + table.tableName()
                            + "; expected="
                            + table.expectedCount()
                            + "; actual="
                            + rows.size()
            );
        }

        return List.copyOf(rows);
    }

    /*
     * Supports the single-line CSV records produced by
     * generate-synthetic-logistics.py, including quoted
     * fields and escaped quotation marks.
     */
    private static List<String> parseLine(String line) {

        List<String> values = new ArrayList<>();

        StringBuilder value = new StringBuilder();

        boolean quoted = false;
        boolean closedQuote = false;

        for (int index = 0;
             index < line.length();
             index++) {

            char character = line.charAt(index);

            if (quoted) {

                if (character == '"') {

                    if (index + 1 < line.length()
                            && line.charAt(index + 1) == '"') {

                        value.append('"');
                        index++;

                    } else {

                        quoted = false;
                        closedQuote = true;
                    }

                } else {

                    value.append(character);
                }

            } else if (character == ',') {

                values.add(value.toString());

                value.setLength(0);
                closedQuote = false;

            } else if (character == '"') {

                if (value.length() != 0 || closedQuote) {

                    throw new IllegalStateException(
                            "Invalid CSV quotation"
                    );
                }

                quoted = true;

            } else {

                if (closedQuote) {

                    throw new IllegalStateException(
                            "Unexpected CSV content "
                                    + "after closing quotation"
                    );
                }

                value.append(character);
            }
        }

        if (quoted) {

            throw new IllegalStateException(
                    "Unterminated CSV quotation"
            );
        }

        values.add(value.toString());

        return values;
    }
}