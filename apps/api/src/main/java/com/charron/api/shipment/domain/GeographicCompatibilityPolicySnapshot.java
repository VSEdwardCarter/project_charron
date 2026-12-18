package com.charron.api.shipment.domain;

import java.util.Objects;
import java.util.UUID;

public record GeographicCompatibilityPolicySnapshot(

        GeographicCompatibilityPolicy policy,

        long policyRevision

) {

    public GeographicCompatibilityPolicySnapshot {

        Objects.requireNonNull(
                policy,
                "Geographic compatibility policy is required"
        );

        if (policyRevision < 0L) {

            throw new IllegalArgumentException(
                    "Policy revision cannot be negative"
            );
        }

        if (policyRevision == 0L
                && policy.hasConfiguredCriteria()) {

            throw new IllegalArgumentException(
                    "An unsaved policy cannot contain configured criteria"
            );
        }
    }

    public static GeographicCompatibilityPolicySnapshot unconfigured(
            UUID organizationId
    ) {

        return new GeographicCompatibilityPolicySnapshot(
                GeographicCompatibilityPolicy.unconfigured(
                        organizationId
                ),
                0L
        );
    }

    public boolean isPersisted() {

        return policyRevision > 0L;
    }
}