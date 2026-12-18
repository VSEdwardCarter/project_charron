package com.charron.api.handling.infrastructure;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.application.HandlingProfileRepository;

import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;

import java.time.Duration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class JdbcHandlingProfileRepository
        implements HandlingProfileRepository {

    private static final String PROFILE_COLUMNS = """
            id,
            organization_id,
            location_id,
            location_processing_minimum_seconds,
            location_processing_maximum_seconds,
            unloading_minimum_seconds,
            unloading_maximum_seconds,
            load_reconfiguration_minimum_seconds,
            load_reconfiguration_maximum_seconds,
            loading_minimum_seconds,
            loading_maximum_seconds,
            profile_revision
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcHandlingProfileRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    // ========================================================
    // Individual profile retrieval
    // ========================================================

    @Override
    public Optional<HandlingProfileSnapshot> findByScope(

            UUID organizationId,

            Optional<UUID> locationId

    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(locationId);

        List<HandlingProfileSnapshot> results =
                jdbcTemplate.query(

                        "SELECT " + PROFILE_COLUMNS + """
                                FROM public.handling_duration_profiles

                                WHERE organization_id = ?
                                  AND location_id IS NOT DISTINCT FROM
                                      CAST(? AS UUID)
                                """,

                        this::mapProfile,

                        organizationId,

                        locationId.orElse(null)
                );

        return singleResult(results);
    }

    // ========================================================
    // Batch location profile retrieval
    // ========================================================

    @Override
    public Map<UUID, HandlingProfileSnapshot> findLocationProfiles(

            UUID organizationId,

            Set<UUID> locationIds

    ) {

        Objects.requireNonNull(organizationId);

        Set<UUID> requestedLocations =
                Set.copyOf(
                        Objects.requireNonNull(locationIds)
                );

        if (requestedLocations.isEmpty()) {

            return Map.of();
        }

        List<UUID> orderedLocations =
                requestedLocations.stream()
                        .sorted()
                        .toList();

        String placeholders = String.join(

                ", ",

                Collections.nCopies(
                        orderedLocations.size(),
                        "?"
                )
        );

        List<Object> arguments = new ArrayList<>();

        arguments.add(organizationId);

        arguments.addAll(orderedLocations);

        List<HandlingProfileSnapshot> profiles =
                jdbcTemplate.query(

                        "SELECT " + PROFILE_COLUMNS + """
                                FROM public.handling_duration_profiles

                                WHERE organization_id = ?
                                  AND location_id IN (
                                """ + placeholders + ")",

                        this::mapProfile,

                        arguments.toArray()
                );

        Map<UUID, HandlingProfileSnapshot> result =
                new HashMap<>();

        for (HandlingProfileSnapshot profile : profiles) {

            UUID locationId =
                    profile.configuration()
                            .locationId()
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Expected location profile"
                                    )
                            );

            if (result.put(locationId, profile) != null) {

                throw new IllegalStateException(
                        "Duplicate handling profile for location "
                                + locationId
                );
            }
        }

        return Map.copyOf(result);
    }

    // ========================================================
    // Optimistic profile persistence
    // ========================================================

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<HandlingProfileSnapshot> save(

            UUID organizationId,

            HandlingProfileConfiguration configuration,

            long expectedProfileRevision

    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(configuration);

        if (!organizationId.equals(
                configuration.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Handling profile organization does not match "
                            + "the persistence organization"
            );
        }

        if (expectedProfileRevision < 0L) {

            throw new IllegalArgumentException(
                    "Expected profile revision cannot be negative"
            );
        }

        if (expectedProfileRevision == 0L) {

            return insert(configuration);
        }

        return update(
                configuration,
                expectedProfileRevision
        );
    }

    private Optional<HandlingProfileSnapshot> insert(
            HandlingProfileConfiguration configuration
    ) {

        List<Object> arguments = new ArrayList<>();

        arguments.add(
                configuration.organizationId()
        );

        arguments.add(
                configuration.locationId().orElse(null)
        );

        appendDurationArguments(
                arguments,
                configuration
        );

        List<HandlingProfileSnapshot> results =
                jdbcTemplate.query(

                        """
                        INSERT INTO public.handling_duration_profiles (

                            organization_id,
                            location_id,

                            location_processing_minimum_seconds,
                            location_processing_maximum_seconds,

                            unloading_minimum_seconds,
                            unloading_maximum_seconds,

                            load_reconfiguration_minimum_seconds,
                            load_reconfiguration_maximum_seconds,

                            loading_minimum_seconds,
                            loading_maximum_seconds
                        )

                        VALUES (
                            ?, CAST(? AS UUID),
                            ?, ?, ?, ?, ?, ?, ?, ?
                        )

                        ON CONFLICT (
                            organization_id,
                            location_id
                        ) DO NOTHING

                        RETURNING
                        """ + PROFILE_COLUMNS,

                        this::mapProfile,

                        arguments.toArray()
                );

        return singleResult(results);
    }

    private Optional<HandlingProfileSnapshot> update(

            HandlingProfileConfiguration configuration,

            long expectedProfileRevision

    ) {

        List<Object> arguments = new ArrayList<>();

        appendDurationArguments(
                arguments,
                configuration
        );

        arguments.add(
                configuration.organizationId()
        );

        arguments.add(
                configuration.locationId().orElse(null)
        );

        arguments.add(expectedProfileRevision);

        List<HandlingProfileSnapshot> results =
                jdbcTemplate.query(

                        """
                        UPDATE public.handling_duration_profiles

                        SET location_processing_minimum_seconds = ?,
                            location_processing_maximum_seconds = ?,

                            unloading_minimum_seconds = ?,
                            unloading_maximum_seconds = ?,

                            load_reconfiguration_minimum_seconds = ?,
                            load_reconfiguration_maximum_seconds = ?,

                            loading_minimum_seconds = ?,
                            loading_maximum_seconds = ?

                        WHERE organization_id = ?

                          AND location_id IS NOT DISTINCT FROM
                              CAST(? AS UUID)

                          AND profile_revision = ?

                        RETURNING
                        """ + PROFILE_COLUMNS,

                        this::mapProfile,

                        arguments.toArray()
                );

        return singleResult(results);
    }

    // ========================================================
    // Duration persistence
    // ========================================================

    private static void appendDurationArguments(

            List<Object> arguments,

            HandlingProfileConfiguration configuration

    ) {

        appendDuration(
                arguments,
                configuration.durationFor(
                        Activity.LOCATION_PROCESSING
                )
        );

        appendDuration(
                arguments,
                configuration.durationFor(
                        Activity.UNLOADING
                )
        );

        appendDuration(
                arguments,
                configuration.durationFor(
                        Activity.LOAD_RECONFIGURATION
                )
        );

        appendDuration(
                arguments,
                configuration.durationFor(
                        Activity.LOADING
                )
        );
    }

    private static void appendDuration(

            List<Object> arguments,

            Optional<DurationRange> duration

    ) {

        arguments.add(

                duration.map(
                        range -> range.minimum().getSeconds()
                ).orElse(null)
        );

        arguments.add(

                duration.map(
                        range -> range.maximum().getSeconds()
                ).orElse(null)
        );
    }

    // ========================================================
    // Database mapping
    // ========================================================

    private HandlingProfileSnapshot mapProfile(

            ResultSet resultSet,

            int rowNumber

    ) throws SQLException {

        Map<Activity, DurationRange> durations =
                new EnumMap<>(Activity.class);

        readDuration(
                resultSet,
                "location_processing",
                Activity.LOCATION_PROCESSING,
                durations
        );

        readDuration(
                resultSet,
                "unloading",
                Activity.UNLOADING,
                durations
        );

        readDuration(
                resultSet,
                "load_reconfiguration",
                Activity.LOAD_RECONFIGURATION,
                durations
        );

        readDuration(
                resultSet,
                "loading",
                Activity.LOADING,
                durations
        );

        var configuration =
                new HandlingProfileConfiguration(

                        resultSet.getObject(
                                "organization_id",
                                UUID.class
                        ),

                        Optional.ofNullable(
                                resultSet.getObject(
                                        "location_id",
                                        UUID.class
                                )
                        ),

                        durations
                );

        return new HandlingProfileSnapshot(

                Optional.of(
                        resultSet.getObject(
                                "id",
                                UUID.class
                        )
                ),

                configuration,

                resultSet.getLong(
                        "profile_revision"
                )
        );
    }

    private static void readDuration(

            ResultSet resultSet,

            String columnPrefix,

            Activity activity,

            Map<Activity, DurationRange> durations

    ) throws SQLException {

        Long minimum = resultSet.getObject(

                columnPrefix + "_minimum_seconds",

                Long.class
        );

        Long maximum = resultSet.getObject(

                columnPrefix + "_maximum_seconds",

                Long.class
        );

        if (minimum == null && maximum == null) {

            return;
        }

        if (minimum == null || maximum == null) {

            throw new IllegalStateException(
                    "Incomplete persisted duration range for "
                            + activity
            );
        }

        durations.put(

                activity,

                new DurationRange(

                        Duration.ofSeconds(minimum),

                        Duration.ofSeconds(maximum)
                )
        );
    }

    private static Optional<HandlingProfileSnapshot> singleResult(
            List<HandlingProfileSnapshot> results
    ) {

        if (results.size() > 1) {

            throw new IllegalStateException(
                    "Expected at most one handling duration profile"
            );
        }

        return results.stream().findFirst();
    }
}