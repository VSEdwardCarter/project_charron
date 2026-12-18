package com.charron.api.shipment.domain;

import org.junit.jupiter.api.Test;

import java.util.OptionalDouble;
import java.util.UUID;

import static com.charron.api.shipment.domain.ShipmentGeographicSequence.Pattern.*;
import static org.junit.jupiter.api.Assertions.*;

class GeographicCompatibilityPolicyTest {

    private final UUID organizationId = UUID.randomUUID();

    @Test
    void createsUnconfiguredOrganizationalPolicy() {

        GeographicCompatibilityPolicy policy =
                GeographicCompatibilityPolicy.unconfigured(
                        organizationId
                );

        assertEquals(
                organizationId,
                policy.organizationId()
        );

        assertFalse(policy.hasConfiguredCriteria());

        assertFalse(
                policy.hasApplicableCriteria(CONSOLIDATED)
        );

        assertFalse(
                policy.hasApplicableCriteria(SEQUENTIAL)
        );
    }

    @Test
    void generalDistanceCriteriaApplyToBothPatterns() {

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(
                        organizationId,
                        OptionalDouble.of(10_000.0),
                        OptionalDouble.of(0.15),
                        OptionalDouble.empty(),
                        OptionalDouble.empty()
                );

        assertTrue(policy.hasConfiguredCriteria());

        assertTrue(
                policy.hasApplicableCriteria(CONSOLIDATED)
        );

        assertTrue(
                policy.hasApplicableCriteria(SEQUENTIAL)
        );
    }

    @Test
    void consolidationCriterionAppliesOnlyToConsolidation() {

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(
                        organizationId,
                        OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        OptionalDouble.of(2_000.0),
                        OptionalDouble.empty()
                );

        assertTrue(policy.hasConfiguredCriteria());

        assertTrue(
                policy.hasApplicableCriteria(CONSOLIDATED)
        );

        assertFalse(
                policy.hasApplicableCriteria(SEQUENTIAL)
        );
    }

    @Test
    void emptyTransferCriterionAppliesOnlyToSequentialTransportation() {

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(
                        organizationId,
                        OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        OptionalDouble.of(5_000.0)
                );

        assertTrue(policy.hasConfiguredCriteria());

        assertFalse(
                policy.hasApplicableCriteria(CONSOLIDATED)
        );

        assertTrue(
                policy.hasApplicableCriteria(SEQUENTIAL)
        );
    }

    @Test
    void zeroIsAnExplicitlyConfiguredCriterion() {

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(
                        organizationId,
                        OptionalDouble.of(0.0),
                        OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        OptionalDouble.empty()
                );

        assertTrue(policy.hasConfiguredCriteria());

        assertEquals(
                0.0,
                policy.maximumAdditionalDistanceMeters()
                        .orElseThrow()
        );

        assertTrue(
                policy.hasApplicableCriteria(CONSOLIDATED)
        );

        assertTrue(
                policy.hasApplicableCriteria(SEQUENTIAL)
        );
    }

    @Test
    void allowsRelativeIncreasesGreaterThanOneHundredPercent() {

        GeographicCompatibilityPolicy policy =
                new GeographicCompatibilityPolicy(
                        organizationId,
                        OptionalDouble.empty(),
                        OptionalDouble.of(1.5),
                        OptionalDouble.empty(),
                        OptionalDouble.empty()
                );

        assertEquals(
                1.5,
                policy.maximumRelativeDistanceIncreaseFraction()
                        .orElseThrow()
        );
    }

    @Test
    void rejectsInvalidCriterionValues() {

        for (double invalid : new double[]{
                -1.0,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY
        }) {

            OptionalDouble value =
                    OptionalDouble.of(invalid);

            OptionalDouble absent =
                    OptionalDouble.empty();

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeographicCompatibilityPolicy(
                            organizationId,
                            value,
                            absent,
                            absent,
                            absent
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeographicCompatibilityPolicy(
                            organizationId,
                            absent,
                            value,
                            absent,
                            absent
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeographicCompatibilityPolicy(
                            organizationId,
                            absent,
                            absent,
                            value,
                            absent
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeographicCompatibilityPolicy(
                            organizationId,
                            absent,
                            absent,
                            absent,
                            value
                    )
            );
        }
    }

    @Test
    void rejectsMissingOrganization() {

        assertThrows(
                NullPointerException.class,
                () -> GeographicCompatibilityPolicy.unconfigured(
                        null
                )
        );
    }

    @Test
    void rejectsNullCriterionConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> new GeographicCompatibilityPolicy(
                        organizationId,
                        null,
                        OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        OptionalDouble.empty()
                )
        );
    }

    @Test
    void rejectsMissingTransportationPattern() {

        GeographicCompatibilityPolicy policy =
                GeographicCompatibilityPolicy.unconfigured(
                        organizationId
                );

        assertThrows(
                NullPointerException.class,
                () -> policy.hasApplicableCriteria(null)
        );
    }
}