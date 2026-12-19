package com.charron.api.shipment.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SystemGeographicCompatibilityDefaultsTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final double METERS_PER_MILE =
            1609.344;

    @Test
    void establishesVersionedSystemPolicyBasis() {

        assertEquals(

                "charron:geographic-compatibility-defaults:v1",

                SystemGeographicCompatibilityDefaults
                        .BASIS_REFERENCE
        );
    }

    @Test
    void providesDefaultAdditionalDistance() {

        var policy =
                SystemGeographicCompatibilityDefaults
                        .policy(ORGANIZATION_ID);

        assertEquals(

                25.0 * METERS_PER_MILE,

                policy.maximumAdditionalDistanceMeters()
                        .orElseThrow(),

                0.000001
        );
    }

    @Test
    void providesDefaultRelativeDistanceIncrease() {

        var policy =
                SystemGeographicCompatibilityDefaults
                        .policy(ORGANIZATION_ID);

        assertEquals(

                0.15,

                policy.maximumRelativeDistanceIncreaseFraction()
                        .orElseThrow(),

                0.000001
        );
    }

    @Test
    void providesDefaultConsolidationDistanceReduction() {

        var policy =
                SystemGeographicCompatibilityDefaults
                        .policy(ORGANIZATION_ID);

        assertEquals(

                0.0,

                policy.minimumConsolidationDistanceReductionMeters()
                        .orElseThrow()
        );
    }

    @Test
    void providesDefaultEmptyTransferDistance() {

        var policy =
                SystemGeographicCompatibilityDefaults
                        .policy(ORGANIZATION_ID);

        assertEquals(

                50.0 * METERS_PER_MILE,

                policy.maximumEmptyTransferDistanceMeters()
                        .orElseThrow(),

                0.000001
        );
    }

    @Test
    void providesApplicableCriteriaForBothTransportationPatterns() {

        var policy =
                SystemGeographicCompatibilityDefaults
                        .policy(ORGANIZATION_ID);

        assertTrue(policy.hasConfiguredCriteria());

        assertTrue(

                policy.hasApplicableCriteria(

                        ShipmentGeographicSequence
                                .Pattern.CONSOLIDATED
                )
        );

        assertTrue(

                policy.hasApplicableCriteria(

                        ShipmentGeographicSequence
                                .Pattern.SEQUENTIAL
                )
        );
    }

    @Test
    void retainsOrganizationIdentity() {

        UUID firstOrganization =
                UUID.randomUUID();

        UUID secondOrganization =
                UUID.randomUUID();

        var firstPolicy =
                SystemGeographicCompatibilityDefaults
                        .policy(firstOrganization);

        var secondPolicy =
                SystemGeographicCompatibilityDefaults
                        .policy(secondOrganization);

        assertEquals(

                firstOrganization,

                firstPolicy.organizationId()
        );

        assertEquals(

                secondOrganization,

                secondPolicy.organizationId()
        );

        assertNotEquals(

                firstPolicy,

                secondPolicy
        );

        assertEquals(

                firstPolicy.maximumAdditionalDistanceMeters(),

                secondPolicy.maximumAdditionalDistanceMeters()
        );
    }

    @Test
    void rejectsMissingOrganizationIdentity() {

        assertThrows(

                NullPointerException.class,

                () -> SystemGeographicCompatibilityDefaults
                        .policy(null)
        );
    }

    @Test
    void doesNotModifyUnconfiguredOrganizationPolicies() {

        var unconfigured =
                GeographicCompatibilityPolicy
                        .unconfigured(ORGANIZATION_ID);

        var systemPolicy =
                SystemGeographicCompatibilityDefaults
                        .policy(ORGANIZATION_ID);

        assertFalse(
                unconfigured.hasConfiguredCriteria()
        );

        assertTrue(
                systemPolicy.hasConfiguredCriteria()
        );
    }
}