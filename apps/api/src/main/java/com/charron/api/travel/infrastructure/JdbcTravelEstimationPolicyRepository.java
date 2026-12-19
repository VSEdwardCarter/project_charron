package com.charron.api.travel.infrastructure;

import com.charron.api.travel.application
        .TravelEstimationPolicyRepository;

import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcTravelEstimationPolicyRepository
        implements TravelEstimationPolicyRepository {

    private static final String POLICY_COLUMNS = """
            organization_id,
            minimum_effective_speed_mps,
            maximum_effective_speed_mps,
            minimum_road_distance_multiplier,
            maximum_road_distance_multiplier,
            policy_revision
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcTravelEstimationPolicyRepository(

            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate

    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    // ========================================================
    // Retrieve organization policy
    // ========================================================

    @Override
    public Optional<TravelEstimationPolicySnapshot>
    findByOrganizationId(

            UUID organizationId

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        var results = jdbcTemplate.query(

                "SELECT " + POLICY_COLUMNS + """
                        FROM public.travel_estimation_policies
                        WHERE organization_id = ?
                        """,

                this::mapPolicy,

                organizationId
        );

        return singleResult(results);
    }

    // ========================================================
    // Revision-controlled persistence
    // ========================================================

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<TravelEstimationPolicySnapshot> save(

            UUID organizationId,

            TravelEstimationPolicy policy,

            long expectedPolicyRevision

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                policy,
                "Travel estimation policy is required"
        );

        if (!organizationId.equals(
                policy.organizationId()
        )) {

            throw new IllegalArgumentException(

                    "Policy organization does not match "
                            + "the persistence organization"
            );
        }

        if (expectedPolicyRevision < 0L) {

            throw new IllegalArgumentException(

                    "Expected policy revision cannot be negative"
            );
        }

        if (expectedPolicyRevision == 0L) {

            return insert(policy);
        }

        return update(

                policy,

                expectedPolicyRevision
        );
    }

    // ========================================================
    // Initial policy persistence
    // ========================================================

    private Optional<TravelEstimationPolicySnapshot> insert(

            TravelEstimationPolicy policy

    ) {

        var parameters =
                policy.parameters().orElse(null);

        var results = jdbcTemplate.query(

                """
                INSERT INTO public.travel_estimation_policies (

                    organization_id,

                    minimum_effective_speed_mps,

                    maximum_effective_speed_mps,

                    minimum_road_distance_multiplier,

                    maximum_road_distance_multiplier
                )

                VALUES (?, ?, ?, ?, ?)

                ON CONFLICT (organization_id) DO NOTHING

                RETURNING
                """ + POLICY_COLUMNS,

                this::mapPolicy,

                policy.organizationId(),

                parameters == null
                        ? null
                        : parameters.minimumEffectiveSpeedMetersPerSecond(),

                parameters == null
                        ? null
                        : parameters.maximumEffectiveSpeedMetersPerSecond(),

                parameters == null
                        ? null
                        : parameters.minimumRoadDistanceMultiplier(),

                parameters == null
                        ? null
                        : parameters.maximumRoadDistanceMultiplier()
        );

        return singleResult(results);
    }

    // ========================================================
    // Existing policy update
    // ========================================================

    private Optional<TravelEstimationPolicySnapshot> update(

            TravelEstimationPolicy policy,

            long expectedPolicyRevision

    ) {

        var parameters =
                policy.parameters().orElse(null);

        var results = jdbcTemplate.query(

                """
                UPDATE public.travel_estimation_policies

                SET minimum_effective_speed_mps = ?,

                    maximum_effective_speed_mps = ?,

                    minimum_road_distance_multiplier = ?,

                    maximum_road_distance_multiplier = ?

                WHERE organization_id = ?

                  AND policy_revision = ?

                RETURNING
                """ + POLICY_COLUMNS,

                this::mapPolicy,

                parameters == null
                        ? null
                        : parameters.minimumEffectiveSpeedMetersPerSecond(),

                parameters == null
                        ? null
                        : parameters.maximumEffectiveSpeedMetersPerSecond(),

                parameters == null
                        ? null
                        : parameters.minimumRoadDistanceMultiplier(),

                parameters == null
                        ? null
                        : parameters.maximumRoadDistanceMultiplier(),

                policy.organizationId(),

                expectedPolicyRevision
        );

        return singleResult(results);
    }

    // ========================================================
    // Database mapping
    // ========================================================

    private TravelEstimationPolicySnapshot mapPolicy(

            ResultSet resultSet,

            int rowNumber

    ) throws SQLException {

        UUID organizationId = resultSet.getObject(

                "organization_id",

                UUID.class
        );

        Double minimumSpeed = resultSet.getObject(

                "minimum_effective_speed_mps",

                Double.class
        );

        Double maximumSpeed = resultSet.getObject(

                "maximum_effective_speed_mps",

                Double.class
        );

        Double minimumMultiplier = resultSet.getObject(

                "minimum_road_distance_multiplier",

                Double.class
        );

        Double maximumMultiplier = resultSet.getObject(

                "maximum_road_distance_multiplier",

                Double.class
        );

        Optional<TravelEstimationPolicy.Parameters>
                parameters;

        if (

                minimumSpeed == null

                        && maximumSpeed == null

                        && minimumMultiplier == null

                        && maximumMultiplier == null

        ) {

            parameters = Optional.empty();

        } else if (

                minimumSpeed != null

                        && maximumSpeed != null

                        && minimumMultiplier != null

                        && maximumMultiplier != null

        ) {

            parameters = Optional.of(

                    new TravelEstimationPolicy.Parameters(

                            minimumSpeed,

                            maximumSpeed,

                            minimumMultiplier,

                            maximumMultiplier
                    )
            );

        } else {

            throw new IllegalStateException(

                    "Persisted travel estimation policy "
                            + "contains incomplete parameters"
            );
        }

        var policy = new TravelEstimationPolicy(

                organizationId,

                parameters
        );

        return new TravelEstimationPolicySnapshot(

                policy,

                resultSet.getLong("policy_revision")
        );
    }

    private static Optional<TravelEstimationPolicySnapshot>
    singleResult(

            List<TravelEstimationPolicySnapshot> results

    ) {

        if (results.size() > 1) {

            throw new IllegalStateException(

                    "Expected at most one travel estimation policy"
            );
        }

        return results.stream().findFirst();
    }
}