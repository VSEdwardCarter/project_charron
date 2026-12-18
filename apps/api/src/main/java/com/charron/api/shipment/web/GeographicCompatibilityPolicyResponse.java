package com.charron.api.shipment.web;

import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;

import java.util.Objects;
import java.util.OptionalDouble;

public record GeographicCompatibilityPolicyResponse(

        long policyRevision,

        boolean persisted,

        boolean configured,

        Double maximumAdditionalDistanceMeters,

        Double maximumRelativeDistanceIncreaseFraction,

        Double minimumConsolidationDistanceReductionMeters,

        Double maximumEmptyTransferDistanceMeters

) {

    public static GeographicCompatibilityPolicyResponse from(
            GeographicCompatibilityPolicySnapshot snapshot
    ) {

        Objects.requireNonNull(
                snapshot,
                "Geographic compatibility policy snapshot is required"
        );

        GeographicCompatibilityPolicy policy =
                snapshot.policy();

        return new GeographicCompatibilityPolicyResponse(

                snapshot.policyRevision(),

                snapshot.isPersisted(),

                policy.hasConfiguredCriteria(),

                nullable(policy.maximumAdditionalDistanceMeters()),

                nullable(policy.maximumRelativeDistanceIncreaseFraction()),

                nullable(policy.minimumConsolidationDistanceReductionMeters()),

                nullable(policy.maximumEmptyTransferDistanceMeters())
        );
    }

    private static Double nullable(OptionalDouble value) {

        return value.isPresent()
                ? value.getAsDouble()
                : null;
    }
}