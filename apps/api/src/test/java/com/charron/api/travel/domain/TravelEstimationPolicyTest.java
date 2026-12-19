package com.charron.api.travel.domain;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TravelEstimationPolicyTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final TravelEstimationPolicy.Parameters
            PARAMETERS =

            new TravelEstimationPolicy.Parameters(

                    10.0,

                    20.0,

                    1.1,

                    1.6
            );

    @Test
    void acceptsCompleteOrganizationConfiguration() {

        var policy = configuredPolicy();

        assertEquals(
                ORGANIZATION,
                policy.organizationId()
        );

        assertTrue(policy.isConfigured());

        assertEquals(

                PARAMETERS,

                policy.parameters().orElseThrow()
        );
    }

    @Test
    void supportsUnconfiguredOrganizationPolicy() {

        var policy =
                TravelEstimationPolicy.unconfigured(
                        ORGANIZATION
                );

        assertFalse(policy.isConfigured());

        assertTrue(policy.parameters().isEmpty());
    }

    @Test
    void rejectsMissingConfigurationContainer() {

        assertThrows(

                NullPointerException.class,

                () -> new TravelEstimationPolicy(
                        ORGANIZATION,
                        null
                )
        );
    }

    @Test
    void rejectsInvalidEffectiveSpeeds() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TravelEstimationPolicy.Parameters(

                        0.0,
                        20.0,
                        1.1,
                        1.6
                )
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new TravelEstimationPolicy.Parameters(

                        30.0,
                        20.0,
                        1.1,
                        1.6
                )
        );
    }

    @Test
    void rejectsNonFiniteParameters() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TravelEstimationPolicy.Parameters(

                        Double.NaN,
                        20.0,
                        1.1,
                        1.6
                )
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new TravelEstimationPolicy.Parameters(

                        10.0,
                        20.0,
                        1.1,
                        Double.POSITIVE_INFINITY
                )
        );
    }

    @Test
    void rejectsInvertedRoadDistanceMultipliers() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TravelEstimationPolicy.Parameters(

                        10.0,
                        20.0,
                        1.6,
                        1.1
                )
        );
    }

    @Test
    void unsavedPolicyResolvesToSystemDefaults() {

        var snapshot =
                TravelEstimationPolicySnapshot.unconfigured(
                        ORGANIZATION
                );

        assertFalse(snapshot.isPersisted());

        assertEquals(0L, snapshot.policyRevision());

        assertEquals(

                TravelEstimationPolicySnapshot
                        .ResolutionLevel.SYSTEM_DEFAULT,

                snapshot.resolutionLevel()
        );

        assertEquals(

                SystemGeographicTravelTimeDefaults.model(),

                snapshot.effectiveModel()
        );
    }

    @Test
    void organizationConfigurationOverridesSystemDefaults() {

        var snapshot =
                new TravelEstimationPolicySnapshot(

                        configuredPolicy(),

                        1L
                );

        assertTrue(snapshot.isPersisted());

        assertEquals(

                TravelEstimationPolicySnapshot
                        .ResolutionLevel.ORGANIZATION_DEFAULT,

                snapshot.resolutionLevel()
        );

        var model = snapshot.effectiveModel();

        assertEquals(

                10.0,

                model.minimumEffectiveSpeedMetersPerSecond()
        );

        assertEquals(

                20.0,

                model.maximumEffectiveSpeedMetersPerSecond()
        );

        assertEquals(

                1.1,

                model.minimumRoadDistanceMultiplier()
        );

        assertEquals(

                1.6,

                model.maximumRoadDistanceMultiplier()
        );
    }

    @Test
    void preservesOrganizationAndRevisionProvenance() {

        var snapshot =
                new TravelEstimationPolicySnapshot(

                        configuredPolicy(),

                        3L
                );

        var estimate =
                snapshot.effectiveModel().estimate(
                        100000.0
                );

        assertEquals(

                "travel-estimation-policy:"
                        + ORGANIZATION
                        + ":revision:3",

                estimate.basisReference()
        );

        assertEquals(

                TravelDurationEstimate.Source
                        .GEOGRAPHIC_APPROXIMATION,

                estimate.source()
        );
    }

    @Test
    void clearingConfigurationRestoresSystemDefaults() {

        var snapshot =
                new TravelEstimationPolicySnapshot(

                        TravelEstimationPolicy.unconfigured(
                                ORGANIZATION
                        ),

                        4L
                );

        assertTrue(snapshot.isPersisted());

        assertEquals(4L, snapshot.policyRevision());

        assertFalse(snapshot.policy().isConfigured());

        assertEquals(

                TravelEstimationPolicySnapshot
                        .ResolutionLevel.SYSTEM_DEFAULT,

                snapshot.resolutionLevel()
        );

        assertEquals(

                SystemGeographicTravelTimeDefaults.model(),

                snapshot.effectiveModel()
        );
    }

    @Test
    void rejectsNegativePolicyRevision() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TravelEstimationPolicySnapshot(

                        TravelEstimationPolicy.unconfigured(
                                ORGANIZATION
                        ),

                        -1L
                )
        );
    }

    @Test
    void rejectsConfiguredPolicyWithUnsavedRevision() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new TravelEstimationPolicySnapshot(

                        configuredPolicy(),

                        0L
                )
        );
    }

    private static TravelEstimationPolicy configuredPolicy() {

        return new TravelEstimationPolicy(

                ORGANIZATION,

                Optional.of(PARAMETERS)
        );
    }
}