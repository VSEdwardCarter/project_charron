package com.charron.api.shipment.infrastructure;

import com.charron.api.shipment.application.GeographicCompatibilityPolicyRepository;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;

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
import java.util.OptionalDouble;
import java.util.UUID;

@Repository
public class JdbcGeographicCompatibilityPolicyRepository
        implements GeographicCompatibilityPolicyRepository {

    private static final String POLICY_COLUMNS = """
            organization_id,
            maximum_additional_distance_meters,
            maximum_relative_distance_increase_fraction,
            minimum_consolidation_distance_reduction_meters,
            maximum_empty_transfer_distance_meters,
            policy_revision
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcGeographicCompatibilityPolicyRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    @Override
    public Optional<GeographicCompatibilityPolicySnapshot> findByOrganizationId(
            UUID organizationId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        List<GeographicCompatibilityPolicySnapshot> results =
                jdbcTemplate.query(
                        "SELECT " + POLICY_COLUMNS + """
                                FROM public.geographic_compatibility_policies
                                WHERE organization_id = ?
                                """,
                        this::mapPolicy,
                        organizationId
                );

        return singleResult(results);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<GeographicCompatibilityPolicySnapshot> save(
            UUID organizationId,
            GeographicCompatibilityPolicy policy,
            long expectedPolicyRevision
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                policy,
                "Geographic compatibility policy is required"
        );

        if (!organizationId.equals(policy.organizationId())) {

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

    private Optional<GeographicCompatibilityPolicySnapshot> insert(
            GeographicCompatibilityPolicy policy
    ) {

        List<GeographicCompatibilityPolicySnapshot> results =
                jdbcTemplate.query(
                        """
                        INSERT INTO public.geographic_compatibility_policies (
                            organization_id,
                            maximum_additional_distance_meters,
                            maximum_relative_distance_increase_fraction,
                            minimum_consolidation_distance_reduction_meters,
                            maximum_empty_transfer_distance_meters
                        )
                        VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT (organization_id) DO NOTHING
                        RETURNING
                        """ + POLICY_COLUMNS,
                        this::mapPolicy,

                        policy.organizationId(),

                        nullableDouble(
                                policy.maximumAdditionalDistanceMeters()
                        ),

                        nullableDouble(
                                policy.maximumRelativeDistanceIncreaseFraction()
                        ),

                        nullableDouble(
                                policy.minimumConsolidationDistanceReductionMeters()
                        ),

                        nullableDouble(
                                policy.maximumEmptyTransferDistanceMeters()
                        )
                );

        return singleResult(results);
    }

    private Optional<GeographicCompatibilityPolicySnapshot> update(
            GeographicCompatibilityPolicy policy,
            long expectedPolicyRevision
    ) {

        List<GeographicCompatibilityPolicySnapshot> results =
                jdbcTemplate.query(
                        """
                        UPDATE public.geographic_compatibility_policies

                        SET maximum_additional_distance_meters = ?,
                            maximum_relative_distance_increase_fraction = ?,
                            minimum_consolidation_distance_reduction_meters = ?,
                            maximum_empty_transfer_distance_meters = ?

                        WHERE organization_id = ?
                          AND policy_revision = ?

                        RETURNING
                        """ + POLICY_COLUMNS,
                        this::mapPolicy,

                        nullableDouble(
                                policy.maximumAdditionalDistanceMeters()
                        ),

                        nullableDouble(
                                policy.maximumRelativeDistanceIncreaseFraction()
                        ),

                        nullableDouble(
                                policy.minimumConsolidationDistanceReductionMeters()
                        ),

                        nullableDouble(
                                policy.maximumEmptyTransferDistanceMeters()
                        ),

                        policy.organizationId(),

                        expectedPolicyRevision
                );

        return singleResult(results);
    }

    private GeographicCompatibilityPolicySnapshot mapPolicy(
            ResultSet resultSet,
            int rowNumber
    ) throws SQLException {

        UUID organizationId =
                resultSet.getObject(
                        "organization_id",
                        UUID.class
                );

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(

                        organizationId,

                        optionalDouble(
                                resultSet,
                                "maximum_additional_distance_meters"
                        ),

                        optionalDouble(
                                resultSet,
                                "maximum_relative_distance_increase_fraction"
                        ),

                        optionalDouble(
                                resultSet,
                                "minimum_consolidation_distance_reduction_meters"
                        ),

                        optionalDouble(
                                resultSet,
                                "maximum_empty_transfer_distance_meters"
                        )
                );

        return new GeographicCompatibilityPolicySnapshot(
                policy,
                resultSet.getLong("policy_revision")
        );
    }

    private static OptionalDouble optionalDouble(
            ResultSet resultSet,
            String column
    ) throws SQLException {

        double value = resultSet.getDouble(column);

        return resultSet.wasNull()
                ? OptionalDouble.empty()
                : OptionalDouble.of(value);
    }

    private static Double nullableDouble(
            OptionalDouble value
    ) {

        return value.isPresent()
                ? value.getAsDouble()
                : null;
    }

    private static Optional<GeographicCompatibilityPolicySnapshot> singleResult(
            List<GeographicCompatibilityPolicySnapshot> results
    ) {

        if (results.size() > 1) {

            throw new IllegalStateException(
                    "Expected at most one geographic compatibility policy"
            );
        }

        return results.stream().findFirst();
    }
}