package com.charron.api.shipment.application;

import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;

import java.util.Optional;
import java.util.UUID;

public interface GeographicCompatibilityPolicyRepository {

    Optional<GeographicCompatibilityPolicySnapshot> findByOrganizationId(
            UUID organizationId
    );

    Optional<GeographicCompatibilityPolicySnapshot> save(
            UUID organizationId,
            GeographicCompatibilityPolicy policy,
            long expectedPolicyRevision
    );
}