package com.charron.api.travel.web;

import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;
import com.charron.api.travel.domain.GeographicTravelTimeRangeModel;

import java.util.Objects;

public record TravelEstimationPolicyResponse(

        long policyRevision,

        boolean persisted,

        boolean configured,

        TravelEstimationPolicy.Parameters parameters,

        TravelEstimationPolicy.Parameters effectiveParameters,

        TravelEstimationPolicySnapshot.ResolutionLevel
        resolutionLevel,

        String basisReference

) {

    public static TravelEstimationPolicyResponse from(

            TravelEstimationPolicySnapshot snapshot

    ) {

        Objects.requireNonNull(snapshot);

        GeographicTravelTimeRangeModel model =
                snapshot.effectiveModel();

        var effectiveParameters =
                new TravelEstimationPolicy.Parameters(

                        model.minimumEffectiveSpeedMetersPerSecond(),

                        model.maximumEffectiveSpeedMetersPerSecond(),

                        model.minimumRoadDistanceMultiplier(),

                        model.maximumRoadDistanceMultiplier()
                );

        return new TravelEstimationPolicyResponse(

                snapshot.policyRevision(),

                snapshot.isPersisted(),

                snapshot.policy().isConfigured(),

                snapshot.policy().parameters().orElse(null),

                effectiveParameters,

                snapshot.resolutionLevel(),

                model.basisReference()
        );
    }
}