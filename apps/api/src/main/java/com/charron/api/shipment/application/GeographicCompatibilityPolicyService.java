package com.charron.api.shipment.application;

import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class GeographicCompatibilityPolicyService {

    private final GeographicCompatibilityPolicyRepository repository;

    public GeographicCompatibilityPolicyService(
            GeographicCompatibilityPolicyRepository repository
    ) {

        this.repository = Objects.requireNonNull(
                repository,
                "Geographic compatibility policy repository is required"
        );
    }

    @Transactional(readOnly = true)
    public GeographicCompatibilityPolicySnapshot get(
            UUID organizationId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        return repository.findByOrganizationId(
                organizationId
        ).orElseGet(() ->
                GeographicCompatibilityPolicySnapshot.unconfigured(
                        organizationId
                )
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GeographicCompatibilityPolicySnapshot save(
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
                            + "the requested organization"
            );
        }

        if (expectedPolicyRevision < 0L) {

            throw new IllegalArgumentException(
                    "Expected policy revision cannot be negative"
            );
        }

        return repository.save(
                organizationId,
                policy,
                expectedPolicyRevision
        ).orElseThrow(() ->
                new OptimisticLockingFailureException(
                        "Geographic compatibility policy has changed. "
                                + "Retrieve the current policy before saving."
                )
        );
    }
}