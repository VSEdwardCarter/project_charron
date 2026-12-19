package com.charron.api.travel.application;

import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;

import java.util.Optional;
import java.util.UUID;

public interface TravelEstimationPolicyRepository {

    Optional<TravelEstimationPolicySnapshot>
    findByOrganizationId(

            UUID organizationId
    );

    Optional<TravelEstimationPolicySnapshot> save(

            UUID organizationId,

            TravelEstimationPolicy policy,

            long expectedPolicyRevision
    );
}