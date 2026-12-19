package com.charron.api.travel.domain;

import java.util.Objects;
import java.util.UUID;

public record TravelEstimationPolicySnapshot(

        TravelEstimationPolicy policy,

        long policyRevision

) {

    public enum ResolutionLevel {

        ORGANIZATION_DEFAULT,

        SYSTEM_DEFAULT
    }

    public TravelEstimationPolicySnapshot {

        Objects.requireNonNull(

                policy,

                "Travel estimation policy is required"
        );

        if (policyRevision < 0L) {

            throw new IllegalArgumentException(

                    "Policy revision cannot be negative"
            );
        }

        if (policyRevision == 0L && policy.isConfigured()) {

            throw new IllegalArgumentException(

                    "An unsaved policy cannot contain "
                            + "configured travel parameters"
            );
        }
    }

    public static TravelEstimationPolicySnapshot unconfigured(

            UUID organizationId

    ) {

        return new TravelEstimationPolicySnapshot(

                TravelEstimationPolicy.unconfigured(
                        organizationId
                ),

                0L
        );
    }

    public boolean isPersisted() {

        return policyRevision > 0L;
    }

    public ResolutionLevel resolutionLevel() {

        return policy.isConfigured()

                ? ResolutionLevel.ORGANIZATION_DEFAULT

                : ResolutionLevel.SYSTEM_DEFAULT;
    }

    public GeographicTravelTimeRangeModel effectiveModel() {

        return policy.parameters()

                .map(parameters -> parameters.toModel(

                        "travel-estimation-policy:"

                                + policy.organizationId()

                                + ":revision:"

                                + policyRevision
                ))

                .orElseGet(
                        SystemGeographicTravelTimeDefaults::model
                );
    }
}