package com.charron.api.planning.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.HandlingDurationRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.shipment.domain
        .PendingShipmentGeographicSnapshot;

import com.charron.api.shipment.domain
        .ShipmentGeographicSequence;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Applicability;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Assumptions;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.CargoScope;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.VisitContinuity;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceHandlingResolverTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final ShipmentGeographicSequence
            CONSOLIDATED =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private static final ShipmentGeographicSequence
            SEQUENTIAL =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY;

    @Test
    void resolvesBasicPickupAndDeliveryActivities() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        context(SEQUENTIAL),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        assumptions()
                );

        var pickup = result.get(FIRST_PICKUP);

        var delivery = result.get(FIRST_DELIVERY);

        assertEquals(

                Set.of(
                        Activity.LOCATION_PROCESSING,
                        Activity.LOADING
                ),

                pickup.estimate().requiredActivities()
        );

        assertEquals(

                Set.of(
                        Activity.LOCATION_PROCESSING,
                        Activity.UNLOADING
                ),

                delivery.estimate().requiredActivities()
        );

        assertTrue(
                pickup.undeterminedActivities().isEmpty()
        );

        assertTrue(
                delivery.undeterminedActivities().isEmpty()
        );

        assertEquals(

                range(35, 45),

                pickup.estimate()
                        .totalServiceDuration()
                        .orElseThrow()
        );

        assertEquals(

                range(25, 35),

                delivery.estimate()
                        .totalServiceDuration()
                        .orElseThrow()
        );
    }

    @Test
    void consolidatedReconfigurationRemainsUndetermined() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        context(CONSOLIDATED),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        assumptions()
                );

        assertTrue(

                result.get(FIRST_PICKUP)
                        .undeterminedActivities()
                        .isEmpty()
        );

        assertEquals(

                Set.of(Activity.LOAD_RECONFIGURATION),

                result.get(SECOND_PICKUP)
                        .undeterminedActivities()
        );

        assertEquals(

                Set.of(Activity.LOAD_RECONFIGURATION),

                result.get(FIRST_DELIVERY)
                        .undeterminedActivities()
        );

        assertTrue(

                result.get(SECOND_DELIVERY)
                        .undeterminedActivities()
                        .isEmpty()
        );
    }

    @Test
    void explicitlyRequiredReconfigurationContributesDuration() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        context(CONSOLIDATED),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        new Assumptions(

                                CargoScope.PLANNED_SHIPMENTS_ONLY,

                                Map.of(),

                                Map.of(
                                        SECOND_PICKUP,
                                        Applicability.REQUIRED
                                )
                        )
                );

        var pickup =
                result.get(SECOND_PICKUP);

        assertTrue(

                pickup.estimate()
                        .isRequired(
                                Activity.LOAD_RECONFIGURATION
                        )
        );

        assertTrue(
                pickup.undeterminedActivities().isEmpty()
        );

        assertEquals(

                range(50, 90),

                pickup.estimate()
                        .totalServiceDuration()
                        .orElseThrow()
        );
    }

    @Test
    void explicitlyUnnecessaryReconfigurationIsExcluded() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        context(CONSOLIDATED),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        new Assumptions(

                                CargoScope.PLANNED_SHIPMENTS_ONLY,

                                Map.of(),

                                Map.of(

                                        SECOND_PICKUP,
                                        Applicability.NOT_REQUIRED,

                                        FIRST_DELIVERY,
                                        Applicability.NOT_REQUIRED
                                )
                        )
                );

        var pickup =
                result.get(SECOND_PICKUP);

        assertFalse(

                pickup.estimate()
                        .isRequired(
                                Activity.LOAD_RECONFIGURATION
                        )
        );

        assertTrue(
                pickup.undeterminedActivities().isEmpty()
        );

        assertEquals(

                range(35, 45),

                pickup.estimate()
                        .totalServiceDuration()
                        .orElseThrow()
        );
    }

    @Test
    void additionalCargoUncertaintyIsPreserved() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        context(SEQUENTIAL),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        new Assumptions(

                                CargoScope.ADDITIONAL_CARGO_UNCONFIRMED,

                                Map.of(),

                                Map.of()
                        )
                );

        for (var stop : result.values()) {

            assertTrue(

                    stop.undeterminedActivities()
                            .contains(
                                    Activity.LOAD_RECONFIGURATION
                            )
            );
        }
    }

    @Test
    void sharedFacilityContinuityIsNotAssumed() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        sharedOriginContext(),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        assumptions()
                );

        assertTrue(

                result.get(SECOND_PICKUP)
                        .undeterminedActivities()
                        .contains(Activity.LOCATION_PROCESSING)
        );
    }

    @Test
    void continuousVisitAvoidsDuplicateFacilityProcessing() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        sharedOriginContext(),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        new Assumptions(

                                CargoScope.PLANNED_SHIPMENTS_ONLY,

                                Map.of(
                                        SECOND_PICKUP,
                                        VisitContinuity.CONTINUOUS_VISIT
                                ),

                                Map.of(
                                        SECOND_PICKUP,
                                        Applicability.NOT_REQUIRED
                                )
                        )
                );

        var pickup =
                result.get(SECOND_PICKUP);

        assertFalse(

                pickup.estimate()
                        .isRequired(
                                Activity.LOCATION_PROCESSING
                        )
        );

        assertTrue(
                pickup.undeterminedActivities().isEmpty()
        );

        assertEquals(

                range(20, 30),

                pickup.estimate()
                        .totalServiceDuration()
                        .orElseThrow()
        );
    }

    @Test
    void separateVisitsAtSameFacilityIncludeProcessing() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        sharedOriginContext(),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        new Assumptions(

                                CargoScope.PLANNED_SHIPMENTS_ONLY,

                                Map.of(
                                        SECOND_PICKUP,
                                        VisitContinuity.SEPARATE_VISIT
                                ),

                                Map.of(
                                        SECOND_PICKUP,
                                        Applicability.NOT_REQUIRED
                                )
                        )
                );

        assertEquals(

                range(35, 45),

                result.get(SECOND_PICKUP)
                        .estimate()
                        .totalServiceDuration()
                        .orElseThrow()
        );
    }

    @Test
    void appliesLocationSpecificHandlingProfile() {

        var context = context(SEQUENTIAL);

        UUID locationId =
                context.stop(FIRST_PICKUP)
                        .stop()
                        .locationId();

        var locationProfile =
                new HandlingDurationProfile(

                        Map.of(

                                Activity.LOCATION_PROCESSING,

                                declared(45, 45)
                        )
                );

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        context,

                        organizationProfile(),

                        Map.of(
                                locationId,
                                locationProfile
                        ),

                        Map.of(),

                        assumptions()
                );

        assertEquals(

                range(65, 75),

                result.get(FIRST_PICKUP)
                        .estimate()
                        .totalServiceDuration()
                        .orElseThrow()
        );
    }

    @Test
    void missingProfilesDoNotInventRequiredDurations() {

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        context(SEQUENTIAL),

                        HandlingDurationProfile.empty(),

                        Map.of(),

                        Map.of(),

                        assumptions()
                );

        var pickup =
                result.get(FIRST_PICKUP);

        assertFalse(
                pickup.estimate().isComplete()
        );

        assertTrue(

                pickup.estimate()
                        .missingActivities()
                        .contains(Activity.LOADING)
        );

        assertTrue(

                pickup.estimate()
                        .missingActivities()
                        .contains(Activity.LOCATION_PROCESSING)
        );

        assertTrue(

                pickup.estimate()
                        .totalServiceDuration()
                        .isEmpty()
        );
    }

    @Test
    void resolvesActionSpecificFallbackEstimate() {

        var fallback = new HandlingDurationProfile(

                Map.of(

                        Activity.LOADING,

                        new HandlingDurationRangeEstimate(

                                range(20, 60),

                                HandlingDurationRangeEstimate
                                        .Source.CHARRON_ESTIMATED,

                                "test-fallback-model-1"
                        )
                )
        );

        var result =
                ShipmentSequenceHandlingResolver.resolve(

                        context(SEQUENTIAL),

                        HandlingDurationProfile.empty(),

                        Map.of(),

                        Map.of(
                                FIRST_PICKUP,
                                fallback
                        ),

                        assumptions()
                );

        var pickup =
                result.get(FIRST_PICKUP);

        assertEquals(

                range(20, 60),

                pickup.estimate()
                        .knownServiceDuration()
        );

        assertTrue(

                pickup.estimate()
                        .missingActivities()
                        .contains(Activity.LOCATION_PROCESSING)
        );

        assertFalse(

                result.get(SECOND_PICKUP)
                        .estimate()
                        .resolvedActivities()
                        .containsKey(Activity.LOADING)
        );
    }

    @Test
    void rejectsContinuousVisitAcrossDifferentLocations() {

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceHandlingResolver.resolve(

                        context(CONSOLIDATED),

                        organizationProfile(),

                        Map.of(),

                        Map.of(),

                        new Assumptions(

                                CargoScope.PLANNED_SHIPMENTS_ONLY,

                                Map.of(

                                        SECOND_PICKUP,

                                        VisitContinuity.CONTINUOUS_VISIT
                                ),

                                Map.of()
                        )
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static Assumptions assumptions() {

        return new Assumptions(

                CargoScope.PLANNED_SHIPMENTS_ONLY,

                Map.of(),

                Map.of()
        );
    }

    private static HandlingDurationProfile
    organizationProfile() {

        return new HandlingDurationProfile(

                Map.of(

                        Activity.LOCATION_PROCESSING,
                        declared(15, 15),

                        Activity.LOADING,
                        declared(20, 30),

                        Activity.UNLOADING,
                        declared(10, 20),

                        Activity.LOAD_RECONFIGURATION,
                        declared(15, 45)
                )
        );
    }

    private static HandlingDurationRangeEstimate declared(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return HandlingDurationRangeEstimate
                .organizationProvided(

                        range(
                                minimumMinutes,
                                maximumMinutes
                        ),

                        "test-organization-profile-1"
                );
    }

    private static DurationRange range(

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new DurationRange(

                Duration.ofMinutes(minimumMinutes),

                Duration.ofMinutes(maximumMinutes)
        );
    }

    private static ShipmentSequenceOperationalContext context(
            ShipmentGeographicSequence geographicSequence
    ) {

        return ShipmentSequenceOperationalContext.derive(

                new ShipmentPlanningSequence(

                        shipment(
                                "A",
                                endpoint(),
                                endpoint()
                        ),

                        shipment(
                                "B",
                                endpoint(),
                                endpoint()
                        ),

                        geographicSequence
                )
        );
    }

    private static ShipmentSequenceOperationalContext
    sharedOriginContext() {

        var sharedOrigin = endpoint();

        return ShipmentSequenceOperationalContext.derive(

                new ShipmentPlanningSequence(

                        shipment(
                                "A",
                                sharedOrigin,
                                endpoint()
                        ),

                        shipment(
                                "B",
                                sharedOrigin,
                                endpoint()
                        ),

                        CONSOLIDATED
                )
        );
    }

    private static PendingShipmentGeographicSnapshot shipment(

            String reference,

            PendingShipmentGeographicSnapshot.Endpoint origin,

            PendingShipmentGeographicSnapshot.Endpoint destination

    ) {

        return new PendingShipmentGeographicSnapshot(

                ORGANIZATION,

                UUID.randomUUID(),

                reference,

                1L,

                origin,

                destination,

                START,

                START,

                START.plus(Duration.ofHours(8))
        );
    }

    private static PendingShipmentGeographicSnapshot.Endpoint
    endpoint() {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        40.0,
                        10.0
                ),

                START
        );
    }
}