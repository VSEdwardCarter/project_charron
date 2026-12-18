package com.charron.api.planning.domain;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.GeographicDistance;

import com.charron.api.shipment.domain
        .PendingShipmentGeographicSnapshot;

import com.charron.api.shipment.domain
        .ShipmentGeographicSequence;

import com.charron.api.planning.domain
        .ShipmentSequenceTransferResolver.TransferKey;

import com.charron.api.travel.domain.GeographicTravelTimeRangeModel;
import com.charron.api.travel.domain.TravelDurationRangeEstimate;

import com.charron.api.travel.domain
        .TravelDurationEstimate.Source;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceTransferResolverTest {

    private static final Instant START =
            Instant.parse("2026-12-18T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final GeographicTravelTimeRangeModel MODEL =
            new GeographicTravelTimeRangeModel(

                    10.0,
                    20.0,

                    1.0,
                    1.5,

                    "test-geographic-model-1"
            );

    @Test
    void prefersOperatorProvidedEstimate() {

        var context = context();

        var key = firstTransfer(context);

        var operator = estimate(
                Source.OPERATOR_PROVIDED,
                45,
                60
        );

        var routing = estimate(
                Source.ROUTING_ESTIMATE,
                30,
                45
        );

        var historical = estimate(
                Source.HISTORICAL_ESTIMATE,
                60,
                90
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(
                                key,
                                List.of(
                                        historical,
                                        routing,
                                        operator
                                )
                        ),

                        Optional.of(MODEL)
                );

        assertEquals(

                operator,

                result.getFirst().orElseThrow()
        );
    }

    @Test
    void prefersRoutingOverHistoricalEstimate() {

        var context = context();

        var routing = estimate(
                Source.ROUTING_ESTIMATE,
                30,
                45
        );

        var historical = estimate(
                Source.HISTORICAL_ESTIMATE,
                45,
                60
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(

                                firstTransfer(context),

                                List.of(
                                        historical,
                                        routing
                                )
                        ),

                        Optional.of(MODEL)
                );

        assertEquals(

                routing,

                result.getFirst().orElseThrow()
        );
    }

    @Test
    void prefersHistoricalOverGeographicEstimate() {

        var context = context();

        var historical = estimate(
                Source.HISTORICAL_ESTIMATE,
                45,
                60
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(
                                firstTransfer(context),
                                List.of(historical)
                        ),

                        Optional.of(MODEL)
                );

        assertEquals(

                historical,

                result.getFirst().orElseThrow()
        );
    }

    @Test
    void reusesExistingGeographicCalculation() {

        var context = context();

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(),

                        Optional.of(MODEL)
                );

        assertEquals(
                context.transfers().size(),
                result.size()
        );

        for (int i = 0;
             i < context.transfers().size();
             i++) {

            var transfer =
                    context.transfers().get(i);

            double expectedDistance =
                    GeographicDistance.betweenMeters(

                            transfer.departure()
                                    .endpoint()
                                    .coordinates(),

                            transfer.arrival()
                                    .endpoint()
                                    .coordinates()
                    );

            assertEquals(

                    MODEL.estimate(expectedDistance),

                    result.get(i).orElseThrow()
            );
        }
    }

    @Test
    void preservesTransferSequenceOrder() {

        var context = context();

        var first = estimate(
                Source.OPERATOR_PROVIDED,
                10,
                20
        );

        var second = estimate(
                Source.OPERATOR_PROVIDED,
                30,
                40
        );

        var third = estimate(
                Source.OPERATOR_PROVIDED,
                50,
                60
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(

                                TransferKey.from(
                                        context.transfers().get(2)
                                ),
                                List.of(third),

                                TransferKey.from(
                                        context.transfers().get(0)
                                ),
                                List.of(first),

                                TransferKey.from(
                                        context.transfers().get(1)
                                ),
                                List.of(second)
                        ),

                        Optional.empty()
                );

        assertEquals(

                List.of(

                        Optional.of(first),

                        Optional.of(second),

                        Optional.of(third)
                ),

                result
        );
    }

    @Test
    void missingModelDoesNotInventTravelDurations() {

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context(),

                        Map.of(),

                        Optional.empty()
                );

        assertEquals(
                3,
                result.size()
        );

        assertTrue(

                result.stream()
                        .allMatch(Optional::isEmpty)
        );
    }

    @Test
    void sharedFacilityDoesNotImplyZeroTransfer() {

        var sharedOrigin = endpoint(
                39.7,
                -104.9
        );

        var context = context(

                sharedOrigin,

                sharedOrigin
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(),

                        Optional.of(MODEL)
                );

        assertTrue(

                result.getFirst().isEmpty()
        );
    }

    @Test
    void distinctLocationsWithIdenticalCoordinatesRemainUnknown() {

        var context = context(

                endpoint(
                        39.7,
                        -104.9
                ),

                endpoint(
                        39.7,
                        -104.9
                )
        );

        assertFalse(

                context.transfers()
                        .getFirst()
                        .isSameOperationalLocation()
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(),

                        Optional.of(MODEL)
                );

        assertTrue(

                result.getFirst().isEmpty()
        );
    }

    @Test
    void explicitlyProvidedZeroTransferIsPreserved() {

        var sharedOrigin = endpoint(
                39.7,
                -104.9
        );

        var context = context(
                sharedOrigin,
                sharedOrigin
        );

        var zero = estimate(
                Source.OPERATOR_PROVIDED,
                0,
                0
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(

                                firstTransfer(context),

                                List.of(zero)
                        ),

                        Optional.of(MODEL)
                );

        assertEquals(

                zero,

                result.getFirst().orElseThrow()
        );
    }

    @Test
    void supportsExplicitInternalFacilityTransfer() {

        var sharedOrigin = endpoint(
                39.7,
                -104.9
        );

        var context = context(
                sharedOrigin,
                sharedOrigin
        );

        var repositioning = estimate(
                Source.OPERATOR_PROVIDED,
                10,
                25
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(

                                firstTransfer(context),

                                List.of(repositioning)
                        ),

                        Optional.of(MODEL)
                );

        assertEquals(

                repositioning,

                result.getFirst().orElseThrow()
        );
    }

    @Test
    void rejectsEstimateForTransferOutsideSequence() {

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceTransferResolver.resolve(

                        context(),

                        Map.of(

                                new TransferKey(
                                        FIRST_PICKUP,
                                        SECOND_DELIVERY
                                ),

                                List.of(
                                        estimate(
                                                Source.OPERATOR_PROVIDED,
                                                10,
                                                20
                                        )
                                )
                        ),

                        Optional.empty()
                )
        );
    }

    @Test
    void rejectsCompetingEstimatesFromSameSource() {

        var context = context();

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(

                                firstTransfer(context),

                                List.of(

                                        estimate(
                                                Source.ROUTING_ESTIMATE,
                                                10,
                                                20
                                        ),

                                        estimate(
                                                Source.ROUTING_ESTIMATE,
                                                30,
                                                40
                                        )
                                )
                        ),

                        Optional.empty()
                )
        );
    }

    @Test
    void rejectsExternallySuppliedGeographicApproximation() {

        var context = context();

        assertThrows(

                IllegalArgumentException.class,

                () -> ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(

                                firstTransfer(context),

                                List.of(
                                        MODEL.estimate(60_000)
                                )
                        ),

                        Optional.of(MODEL)
                )
        );
    }

    @Test
    void equivalentAntimeridianCoordinatesRemainUnknown() {

        var context = context(

                endpoint(40.0, 180.0),

                endpoint(40.0, -180.0)
        );

        var result =
                ShipmentSequenceTransferResolver.resolve(

                        context,

                        Map.of(),

                        Optional.of(MODEL)
                );

        assertTrue(
                result.getFirst().isEmpty()
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static TransferKey firstTransfer(
            ShipmentSequenceOperationalContext context
    ) {

        return TransferKey.from(
                context.transfers().getFirst()
        );
    }

    private static TravelDurationRangeEstimate estimate(

            Source source,

            long minimumMinutes,

            long maximumMinutes

    ) {

        return new TravelDurationRangeEstimate(

                new DurationRange(

                        Duration.ofMinutes(minimumMinutes),

                        Duration.ofMinutes(maximumMinutes)
                ),

                source,

                "test-estimation-basis"
        );
    }

    private static ShipmentSequenceOperationalContext context() {

        return context(

                endpoint(39.7, -104.9),

                endpoint(39.9, -105.1)
        );
    }

    private static ShipmentSequenceOperationalContext context(

            PendingShipmentGeographicSnapshot.Endpoint
                    firstOrigin,

            PendingShipmentGeographicSnapshot.Endpoint
                    secondOrigin

    ) {

        return ShipmentSequenceOperationalContext.derive(

                new ShipmentPlanningSequence(

                        shipment(

                                "A",

                                firstOrigin,

                                endpoint(40.5, -105.0)
                        ),

                        shipment(

                                "B",

                                secondOrigin,

                                endpoint(40.8, -104.9)
                        ),

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY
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
    endpoint(

            double latitude,

            double longitude

    ) {

        return new PendingShipmentGeographicSnapshot.Endpoint(

                UUID.randomUUID(),

                new GeographicCoordinates(
                        latitude,
                        longitude
                ),

                START
        );
    }
}