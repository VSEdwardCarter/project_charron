package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.infrastructure.ExecutionModeJdbcTemplate;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class SyntheticDatasetRepository {

    private static final int BATCH_SIZE = 500;

    private static final String DATASET_NAMESPACE =
            "charron:synthetic:colorado-distribution:v1";

    private final JdbcTemplate jdbcTemplate;

    public SyntheticDatasetRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate =
                Objects.requireNonNull(jdbcTemplate);
    }

    public int populate(
            UUID organizationId,
            SyntheticDataset dataset
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(dataset);

        requireSandboxTransaction(organizationId);

        acquirePopulationLock(organizationId);

        requireEmptyWorkspace(organizationId);

        int inserted = 0;

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            inserted += insertTable(
                    organizationId,
                    table,
                    dataset.rows(table)
            );
        }

        if (inserted != dataset.totalRecords()) {

            throw new IllegalStateException(
                    "Synthetic population count mismatch"
            );
        }

        return inserted;
    }

    // ========================================================
    // Security and transaction boundaries
    // ========================================================

    private void requireSandboxTransaction(
            UUID organizationId
    ) {

        var context =
                TenantContextHolder.requireContext();

        if (!context.isSandbox()
                || !organizationId.equals(
                context.organizationId()
        )) {

            throw new AccessDeniedException(
                    "Synthetic population requires "
                            + "the authorized sandbox organization"
            );
        }

        var authorization =
                TenantContextHolder
                        .requireSandboxAuthorization();

        if (!authorization.matches(context)) {

            throw new AccessDeniedException(
                    "Sandbox authorization mismatch"
            );
        }

        if (!TransactionSynchronizationManager
                .isActualTransactionActive()) {

            throw new IllegalStateException(
                    "Synthetic population requires "
                            + "an active transaction"
            );
        }

        if (!(jdbcTemplate
                instanceof ExecutionModeJdbcTemplate)) {

            throw new IllegalStateException(
                    "Synthetic population requires "
                            + "execution-mode database access"
            );
        }
    }

    // ========================================================
    // Concurrency and duplicate protection
    // ========================================================

    private void acquirePopulationLock(
            UUID organizationId
    ) {

        UUID lockIdentifier = UUID.nameUUIDFromBytes(
                (
                        DATASET_NAMESPACE
                                + ":population-lock:"
                                + organizationId
                ).getBytes(StandardCharsets.UTF_8)
        );

        long lockKey =
                lockIdentifier.getMostSignificantBits()
                        ^ lockIdentifier.getLeastSignificantBits();

        Boolean acquired = jdbcTemplate.queryForObject(
                """
                SELECT pg_try_advisory_xact_lock(?)
                """,
                Boolean.class,
                lockKey
        );

        if (!Boolean.TRUE.equals(acquired)) {

            throw new PopulationConflictException(
                    "Synthetic population is already in progress"
            );
        }
    }

    private void requireEmptyWorkspace(
            UUID organizationId
    ) {

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            String sql =
                    "SELECT EXISTS ("
                            + "SELECT 1 FROM public."
                            + table.tableName()
                            + " WHERE organization_id = ?"
                            + ")";

            Boolean exists = jdbcTemplate.queryForObject(
                    sql,
                    Boolean.class,
                    organizationId
            );

            if (Boolean.TRUE.equals(exists)) {

                throw new PopulationConflictException(
                        "Synthetic population requires "
                                + "an empty operational workspace"
                );
            }
        }
    }

    // ========================================================
    // Identifier remapping
    // ========================================================

    static UUID remapIdentifier(
            UUID organizationId,
            UUID templateIdentifier
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(templateIdentifier);

        String identity =
                DATASET_NAMESPACE
                        + ":"
                        + organizationId
                        + ":"
                        + templateIdentifier;

        return UUID.nameUUIDFromBytes(
                identity.getBytes(StandardCharsets.UTF_8)
        );
    }

    // ========================================================
    // Batch insertion
    // ========================================================

    private int insertTable(
            UUID organizationId,
            SyntheticDataset.Table table,
            List<List<String>> rows
    ) {

        List<String> columns =
                new ArrayList<>(table.columns());

        columns.add("organization_id");

        String placeholders = String.join(
                ", ",
                Collections.nCopies(
                        columns.size(),
                        "?"
                )
        );

        String sql =
                "INSERT INTO public."
                        + table.tableName()
                        + " ("
                        + String.join(", ", columns)
                        + ") VALUES ("
                        + placeholders
                        + ")";

        int[] types = columns.stream()
                .mapToInt(
                        SyntheticDatasetRepository::sqlType
                )
                .toArray();

        List<Object[]> batch =
                new ArrayList<>(BATCH_SIZE);

        int inserted = 0;

        for (List<String> row : rows) {

            Object[] parameters =
                    new Object[columns.size()];

            for (int index = 0;
                 index < table.columns().size();
                 index++) {

                parameters[index] = convertValue(
                        organizationId,
                        columns.get(index),
                        row.get(index)
                );
            }

            parameters[parameters.length - 1] =
                    organizationId;

            batch.add(parameters);

            if (batch.size() == BATCH_SIZE) {

                inserted += executeBatch(
                        sql,
                        batch,
                        types
                );

                batch.clear();
            }
        }

        if (!batch.isEmpty()) {

            inserted += executeBatch(
                    sql,
                    batch,
                    types
            );
        }

        return inserted;
    }

    private int executeBatch(
            String sql,
            List<Object[]> batch,
            int[] types
    ) {

        int[] results = jdbcTemplate.batchUpdate(
                sql,
                batch,
                types
        );

        if (results.length != batch.size()) {

            throw new IllegalStateException(
                    "Unexpected JDBC batch result count"
            );
        }

        int inserted = 0;

        for (int result : results) {

            if (result == 1
                    || result == java.sql.Statement
                    .SUCCESS_NO_INFO) {

                inserted++;

            } else {

                throw new IllegalStateException(
                        "Synthetic batch insertion failed"
                );
            }
        }

        return inserted;
    }

    // ========================================================
    // Column type mapping
    // ========================================================

    private static int sqlType(String column) {

        return switch (column) {

            case "id",
                 "organization_id",
                 "geographic_reference_id",
                 "equipment_id",
                 "origin_location_id",
                 "destination_location_id",
                 "shipment_id",
                 "cargo_id" -> Types.OTHER;

            case "latitude",
                 "longitude" -> Types.DOUBLE;

            case "length_mm",
                 "width_mm",
                 "height_mm",
                 "usable_length_mm",
                 "usable_width_mm",
                 "usable_height_mm",
                 "weight_grams",
                 "empty_weight_grams",
                 "gross_weight_rating_grams",
                 "rated_payload_capacity_grams",
                 "max_supported_weight_grams"
                    -> Types.BIGINT;

            case "quantity" -> Types.INTEGER;

            case "weight_specifications_present",
                 "packaging_enclosed",
                 "packaging_palletized",
                 "stackable",
                 "floor_placement_required"
                    -> Types.BOOLEAN;

            case "available_for_pickup_at",
                 "delivery_window_start",
                 "delivery_window_end"
                    -> Types.TIMESTAMP_WITH_TIMEZONE;

            case "name",
                 "reference",
                 "description",
                 "location_type",
                 "street_address",
                 "city",
                 "state_province",
                 "country_code",
                 "coordinate_source",
                 "category",
                 "vin",
                 "space_type",
                 "packaging_type",
                 "orientation_policy",
                 "status" -> Types.VARCHAR;

            default -> throw new IllegalArgumentException(
                    "Unsupported synthetic dataset column: "
                            + column
            );
        };
    }

    private static Object convertValue(
            UUID organizationId,
            String column,
            String value
    ) {

        if (value.isEmpty()) {

            return null;
        }

        return switch (column) {

            case "geographic_reference_id" ->
                    UUID.fromString(value);

            case "id",
                 "equipment_id",
                 "origin_location_id",
                 "destination_location_id",
                 "shipment_id",
                 "cargo_id" ->
                    remapIdentifier(
                            organizationId,
                            UUID.fromString(value)
                    );

            case "latitude",
                 "longitude" ->
                    Double.valueOf(value);

            case "length_mm",
                 "width_mm",
                 "height_mm",
                 "usable_length_mm",
                 "usable_width_mm",
                 "usable_height_mm",
                 "weight_grams",
                 "empty_weight_grams",
                 "gross_weight_rating_grams",
                 "rated_payload_capacity_grams",
                 "max_supported_weight_grams" ->
                    Long.valueOf(value);

            case "quantity" ->
                    Integer.valueOf(value);

            case "weight_specifications_present",
                 "packaging_enclosed",
                 "packaging_palletized",
                 "stackable",
                 "floor_placement_required" ->
                    parseBoolean(value);

            case "available_for_pickup_at",
                 "delivery_window_start",
                 "delivery_window_end" ->
                    OffsetDateTime.parse(value);

            default -> {

                if (sqlType(column) != Types.VARCHAR) {

                    throw new IllegalArgumentException(
                            "Unsupported synthetic value: "
                                    + column
                    );
                }

                yield value;
            }
        };
    }

    private static boolean parseBoolean(
            String value
    ) {

        return switch (value) {

            case "true" -> true;

            case "false" -> false;

            default -> throw new IllegalArgumentException(
                    "Invalid synthetic boolean: "
                            + value
            );
        };
    }

    public static final class PopulationConflictException
            extends RuntimeException {

        public PopulationConflictException(
                String message
        ) {

            super(message);
        }
    }
}
