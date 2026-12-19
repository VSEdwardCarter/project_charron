package com.charron.api.travel.application;

import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class TravelEstimationPolicyService {

    private final TravelEstimationPolicyRepository repository;

    public TravelEstimationPolicyService(

            TravelEstimationPolicyRepository repository

    ) {

        this.repository = Objects.requireNonNull(

                repository,

                "Travel estimation policy repository is required"
        );
    }

    // ========================================================
    // Policy retrieval
    // ========================================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.READ_COMMITTED
    )
    public TravelEstimationPolicySnapshot get(

            UUID organizationId

    ) {

        Objects.requireNonNull(

                organizationId,

                "Organization ID is required"
        );

        return repository.findByOrganizationId(

                organizationId

        ).orElseGet(() ->

                TravelEstimationPolicySnapshot.unconfigured(

                        organizationId
                )
        );
    }

    // ========================================================
    // Policy configuration
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TravelEstimationPolicySnapshot save(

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

                    "Travel estimation policy organization "
                            + "does not match requested organization"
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

                        "Travel estimation policy has changed. "
                                + "Retrieve the current policy "
                                + "before saving."
                )
        );
    }
}