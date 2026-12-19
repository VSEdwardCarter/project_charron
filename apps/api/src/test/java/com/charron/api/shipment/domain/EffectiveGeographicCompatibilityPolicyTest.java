package com.charron.api.shipment.domain;

import org.junit.jupiter.api.Test;

import java.util.OptionalDouble;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static com.charron.api.shipment.domain
        .GeographicCompatibilityPolicySnapshot.ResolutionLevel.*;

class EffectiveGeographicCompatibilityPolicyTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    // ========================================================
    // System default inheritance
    // ========================================================

    @Test
    void unconfiguredPolicyInheritsSystemDefaults() {

        var snapshot =
                GeographicCompatibilityPolicySnapshot
                        .unconfigured(ORGANIZATION_ID);

        assertEquals(

                SystemGeographicCompatibilityDefaults
                        .policy(ORGANIZATION_ID),

                snapshot.effectivePolicy()
        );

        assertEquals(

                SYSTEM_DEFAULT,

                snapshot.resolutionLevel()
        );

        assertEquals(

                SystemGeographicCompatibilityDefaults
                        .BASIS_REFERENCE,

                snapshot.basisReference()
        );
    }

    @Test
    void inheritedDefaultsDoNotModifyConfiguredPolicy() {

        var snapshot =
                GeographicCompatibilityPolicySnapshot
                        .unconfigured(ORGANIZATION_ID);

        assertFalse(snapshot.isPersisted());

        assertEquals(
                0L,
                snapshot.policyRevision()
        );

        assertFalse(
                snapshot.policy().hasConfiguredCriteria()
        );

        assertTrue(
                snapshot.effectivePolicy().hasConfiguredCriteria()
        );
    }

    // ========================================================
    // Organization configuration
    // ========================================================

    @Test
    void configuredOrganizationPolicyTakesPrecedence() {

        var configured =
                new GeographicCompatibilityPolicy(

                        ORGANIZATION_ID,

                        OptionalDouble.of(10_000.0),

                        OptionalDouble.of(0.20),

                        OptionalDouble.of(2_000.0),

                        OptionalDouble.of(25_000.0)
                );

        var snapshot =
                new GeographicCompatibilityPolicySnapshot(

                        configured,

                        3L
                );

        assertSame(

                configured,

                snapshot.effectivePolicy()
        );

        assertEquals(

                ORGANIZATION_DEFAULT,

                snapshot.resolutionLevel()
        );

        assertEquals(

                "geographic-compatibility-policy:"
                        + ORGANIZATION_ID
                        + ":revision:3",

                snapshot.basisReference()
        );
    }

    @Test
    void preservesIntentionallyOmittedCriteria() {

        var configured =
                new GeographicCompatibilityPolicy(

                        ORGANIZATION_ID,

                        OptionalDouble.of(5_000.0),

                        OptionalDouble.empty(),

                        OptionalDouble.empty(),

                        OptionalDouble.empty()
                );

        var snapshot =
                new GeographicCompatibilityPolicySnapshot(

                        configured,

                        1L
                );

        var effective =
                snapshot.effectivePolicy();

        assertSame(configured, effective);

        assertEquals(

                5_000.0,

                effective.maximumAdditionalDistanceMeters()
                        .orElseThrow()
        );

        assertTrue(
                effective.maximumRelativeDistanceIncreaseFraction()
                        .isEmpty()
        );

        assertTrue(
                effective.minimumConsolidationDistanceReductionMeters()
                        .isEmpty()
        );

        assertTrue(
                effective.maximumEmptyTransferDistanceMeters()
                        .isEmpty()
        );

        assertEquals(

                ORGANIZATION_DEFAULT,

                snapshot.resolutionLevel()
        );
    }

    @Test
    void preservesExplicitZeroThreshold() {

        var configured =
                new GeographicCompatibilityPolicy(

                        ORGANIZATION_ID,

                        OptionalDouble.of(0.0),

                        OptionalDouble.empty(),

                        OptionalDouble.empty(),

                        OptionalDouble.empty()
                );

        var snapshot =
                new GeographicCompatibilityPolicySnapshot(

                        configured,

                        1L
                );

        assertEquals(

                0.0,

                snapshot.effectivePolicy()
                        .maximumAdditionalDistanceMeters()
                        .orElseThrow()
        );

        assertEquals(

                ORGANIZATION_DEFAULT,

                snapshot.resolutionLevel()
        );
    }

    // ========================================================
    // Clearing organization configuration
    // ========================================================

    @Test
    void clearedPersistedPolicyRevertsToSystemDefaults() {

        var snapshot =
                new GeographicCompatibilityPolicySnapshot(

                        GeographicCompatibilityPolicy
                                .unconfigured(ORGANIZATION_ID),

                        4L
                );

        assertTrue(snapshot.isPersisted());

        assertEquals(

                4L,

                snapshot.policyRevision()
        );

        assertFalse(
                snapshot.policy().hasConfiguredCriteria()
        );

        assertEquals(

                SystemGeographicCompatibilityDefaults
                        .policy(ORGANIZATION_ID),

                snapshot.effectivePolicy()
        );

        assertEquals(

                SYSTEM_DEFAULT,

                snapshot.resolutionLevel()
        );

        assertEquals(

                SystemGeographicCompatibilityDefaults
                        .BASIS_REFERENCE,

                snapshot.basisReference()
        );
    }
}