package com.charron.api.planning.application;

import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.planning.domain.ShipmentPlanningSequence;
import com.charron.api.planning.domain.ShipmentSequenceCargoContext;
import com.charron.api.planning.domain.ShipmentSequencePayloadAssessment;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.Attempted;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.NotRouted;

import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.RoadRouteGeometry;
import com.charron.api.routing.domain.RoadRouteLeg;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.RoutingProvenance;
import com.charron.api.routing.domain.TruckRoutingProfile;

import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.NotRoutedReason.*;

import static com.charron.api.shipment.domain
        .ShipmentGeographicSequence.*;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentSequenceRoadRoutingServiceTest {

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID CARGO_A =
            UUID.randomUUID();

    private static final UUID CARGO_B =
            UUID.randomUUID();

    private static final Weight CAPACITY =
            new Weight(20_000_000L);

    private static final Map<UUID, Weight> WEIGHTS =
            Map.of(

                    CARGO_A, new Weight(3_000_000L),

                    CARGO_B, new Weight(1_000_000L)
            );

    private static final TruckRoutingProfile BASELINE =
            new TruckRoutingProfile(

                    new Weight(15_000_000L),

                    18_000L,

                    2_500L,

                    4_000L,

                    5
            );

    private static final RoutingProvenance PROVENANCE =
            new RoutingProvenance(

                    "test-provider",

                    Optional.of("1"),

                    Optional.of("test-dataset"),

                    START
            );

    private static final ShipmentGeographicSequence
            CONSOLIDATED =

            FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private static final ShipmentGeographicSequence
            SEQUENTIAL =

            FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY;

    // ========================================================
    // Dynamic routing weights
    // ========================================================

    @Test
    void routesEveryTransferUsingItsDepartureCargoWeight() {

        var provider = new RecordingProvider();

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var result = service.assess(

                payload(CONSOLIDATED, WEIGHTS, CAPACITY),

                BASELINE
        );

        assertEquals(3, result.transfers().size());

        assertEquals(3, provider.requests.size());

        assertEquals(3, result.successfulTransfers().size());

        assertEquals(

                List.of(

                        21_000_000L,

                        26_000_000L,

                        20_000_000L
                ),

                requestedWeights(provider)
        );

        for (var request : provider.requests) {

            assertEquals(2, request.waypoints().size());

            assertTrue(request.departureTime().isEmpty());

            assertEquals(

                    BASELINE.axleCount(),

                    request.vehicleProfile().axleCount()
            );
        }
    }

    @Test
    void routesEmptyTransferUsingBaselineOperatingWeight() {

        var provider = new RecordingProvider();

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var result = service.assess(

                payload(SEQUENTIAL, WEIGHTS, CAPACITY),

                BASELINE
        );

        assertEquals(3, result.successfulTransfers().size());

        assertEquals(

                List.of(

                        21_000_000L,

                        15_000_000L,

                        20_000_000L
                ),

                requestedWeights(provider)
        );
    }

    // ========================================================
    // Geographic applicability
    // ========================================================

    @Test
    void skipsTransferWithinSameOperationalLocation() {

        var provider = new RecordingProvider();

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var shared = endpoint(39.7392, -104.9903);

        var result = service.assess(

                payload(

                        CONSOLIDATED,

                        WEIGHTS,

                        CAPACITY,

                        shared,

                        shared
                ),

                BASELINE
        );

        assertEquals(3, result.transfers().size());

        assertEquals(2, provider.requests.size());

        var skipped = assertInstanceOf(

                NotRouted.class,

                result.transfers().getFirst()
        );

        assertEquals(

                SAME_OPERATIONAL_LOCATION,

                skipped.reason()
        );
    }

    @Test
    void skipsCoincidentCoordinatesAtDistinctLocations() {

        var provider = new RecordingProvider();

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var result = service.assess(

                payload(

                        CONSOLIDATED,

                        WEIGHTS,

                        CAPACITY,

                        endpoint(39.7392, -104.9903),

                        endpoint(39.7392, -104.9903)
                ),

                BASELINE
        );

        assertEquals(2, provider.requests.size());

        var skipped = assertInstanceOf(

                NotRouted.class,

                result.transfers().getFirst()
        );

        assertEquals(

                COINCIDENT_COORDINATES,

                skipped.reason()
        );
    }

    // ========================================================
    // Payload and vehicle applicability
    // ========================================================

    @Test
    void skipsOverloadedTransferWithoutSuppressingOtherRoutes() {

        var provider = new RecordingProvider();

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var result = service.assess(

                payload(

                        CONSOLIDATED,

                        WEIGHTS,

                        new Weight(10_000_000L)
                ),

                BASELINE
        );

        assertEquals(2, provider.requests.size());

        assertEquals(

                List.of(21_000_000L, 20_000_000L),

                requestedWeights(provider)
        );

        var overloaded = assertInstanceOf(

                NotRouted.class,

                result.transfers().get(1)
        );

        assertEquals(

                PAYLOAD_EXCEEDS_CAPACITY,

                overloaded.reason()
        );
    }

    @Test
    void unknownCargoWeightPreventsRoutingUntilCargoIsDelivered() {

        var provider = new RecordingProvider();

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var result = service.assess(

                payload(

                        CONSOLIDATED,

                        Map.of(
                                CARGO_B,
                                new Weight(1_000_000L)
                        ),

                        CAPACITY
                ),

                BASELINE
        );

        assertEquals(1, provider.requests.size());

        assertEquals(

                List.of(20_000_000L),

                requestedWeights(provider)
        );

        assertEquals(2, result.notRoutedTransfers().size());

        for (var skipped : result.notRoutedTransfers()) {

            assertEquals(

                    INCOMPLETE_VEHICLE_PROFILE,

                    skipped.reason()
            );

            assertNull(

                    skipped.resolvedProfile()
                            .orElseThrow()
                            .grossOperatingWeight()
            );
        }
    }

    @Test
    void missingAxleCountPreventsAllProviderRequests() {

        var provider = new RecordingProvider();

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var baseline = new TruckRoutingProfile(

                new Weight(15_000_000L),

                18_000L,

                2_500L,

                4_000L,

                null
        );

        var result = service.assess(

                payload(CONSOLIDATED, WEIGHTS, CAPACITY),

                baseline
        );

        assertTrue(provider.requests.isEmpty());

        assertEquals(3, result.notRoutedTransfers().size());

        for (var skipped : result.notRoutedTransfers()) {

            assertEquals(

                    INCOMPLETE_VEHICLE_PROFILE,

                    skipped.reason()
            );
        }
    }

    @Test
    void unrepresentableGrossWeightDoesNotReachProvider() {

        var provider = new RecordingProvider();

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var baseline = new TruckRoutingProfile(

                new Weight(Long.MAX_VALUE),

                18_000L,

                2_500L,

                4_000L,

                5
        );

        var result = service.assess(

                payload(CONSOLIDATED, WEIGHTS, CAPACITY),

                baseline
        );

        assertTrue(provider.requests.isEmpty());

        assertEquals(3, result.notRoutedTransfers().size());

        for (var skipped : result.notRoutedTransfers()) {

            assertEquals(

                    GROSS_WEIGHT_OUT_OF_RANGE,

                    skipped.reason()
            );
        }
    }

    // ========================================================
    // Provider outcomes
    // ========================================================

    @Test
    void retainsProviderFailureWithoutLosingSuccessfulTransfers() {

        var requests = new ArrayList<RoadRoutingRequest>();

        RoadRoutingProvider provider = request -> {

            requests.add(request);

            if (requests.size() == 2) {

                return new RoadRoutingOutcome.Failure(

                        request,

                        PROVENANCE,

                        RoadRoutingOutcome.FailureReason.NO_ROUTE_FOUND,

                        "No route was found"
                );
            }

            return success(request);
        };

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        var result = service.assess(

                payload(CONSOLIDATED, WEIGHTS, CAPACITY),

                BASELINE
        );

        assertEquals(3, result.attemptedTransfers().size());

        assertEquals(2, result.successfulTransfers().size());

        assertEquals(1, result.failedTransfers().size());

        var failed = assertInstanceOf(

                Attempted.class,

                result.transfers().get(1)
        );

        var failure = assertInstanceOf(

                RoadRoutingOutcome.Failure.class,

                failed.outcome()
        );

        assertEquals(

                RoadRoutingOutcome.FailureReason.NO_ROUTE_FOUND,

                failure.reason()
        );

        assertEquals(PROVENANCE, failure.provenance());

        assertTrue(result.notRoutedTransfers().isEmpty());
    }

    @Test
    void rejectsProviderOutcomeForDifferentRequest() {

        RoadRoutingProvider provider = request -> {

            var differentRequest = new RoadRoutingRequest(

                    List.of(

                            request.destination(),

                            request.origin()
                    ),

                    request.vehicleProfile(),

                    Optional.empty()
            );

            return success(differentRequest);
        };

        var service =
                new ShipmentSequenceRoadRoutingService(provider);

        assertThrows(

                IllegalStateException.class,

                () -> service.assess(

                        payload(CONSOLIDATED, WEIGHTS, CAPACITY),

                        BASELINE
                )
        );
    }

    @Test
    void retainsImmutableTransferAssessments() {

        var service = new ShipmentSequenceRoadRoutingService(
                new RecordingProvider()
        );

        var result = service.assess(

                payload(CONSOLIDATED, WEIGHTS, CAPACITY),

                BASELINE
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> result.transfers().clear()
        );
    }

    // ========================================================
    // Provider fixtures
    // ========================================================

    private static final class RecordingProvider
            implements RoadRoutingProvider {

        private final List<RoadRoutingRequest> requests =
                new ArrayList<>();

        @Override
        public RoadRoutingOutcome route(
                RoadRoutingRequest request
        ) {

            requests.add(request);

            return success(request);
        }
    }

    private static RoadRoutingOutcome.Success success(
            RoadRoutingRequest request
    ) {

        var duration = Duration.ofMinutes(10);

        return new RoadRoutingOutcome.Success(

                request,

                PROVENANCE,

                5_000L,

                duration,

                List.of(

                        new RoadRouteLeg(

                                0,

                                5_000L,

                                duration,

                                new RoadRouteGeometry(
                                        request.waypoints()
                                )
                        )
                ),

                Set.of(
                        RoadRoutingOutcome.Limitation.NO_LIVE_TRAFFIC
                )
        );
    }

    private static List<Long> requestedWeights(
            RecordingProvider provider
    ) {

        return provider.requests.stream()

                .map(request ->

                        request.vehicleProfile()

                                .grossOperatingWeight()

                                .grams()
                )

                .toList();
    }

    // ========================================================
    // Shipment and payload fixtures
    // ========================================================

    private static ShipmentSequencePayloadAssessment payload(

            ShipmentGeographicSequence geographicSequence,

            Map<UUID, Weight> weights,

            Weight capacity

    ) {

        return payload(

                geographicSequence,

                weights,

                capacity,

                endpoint(39.7392, -104.9903),

                endpoint(39.7600, -104.9650)
        );
    }

    private static ShipmentSequencePayloadAssessment payload(

            ShipmentGeographicSequence geographicSequence,

            Map<UUID, Weight> weights,

            Weight capacity,

            PendingShipmentGeographicSnapshot.Endpoint firstOrigin,

            PendingShipmentGeographicSnapshot.Endpoint secondOrigin

    ) {

        var first = snapshot(

                "A",

                firstOrigin,

                endpoint(39.7500, -104.9000)
        );

        var second = snapshot(

                "B",

                secondOrigin,

                endpoint(39.7294, -104.8214)
        );

        var sequence = new ShipmentPlanningSequence(

                first,

                second,

                geographicSequence
        );

        var context = ShipmentSequenceCargoContext.derive(

                sequence,

                shipment(first, CARGO_A, 2),

                shipment(second, CARGO_B, 5)
        );

        return ShipmentSequencePayloadAssessment.assess(

                context,

                weights,

                capacity
        );
    }

    private static PendingShipmentGeographicSnapshot snapshot(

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

    private static Shipment shipment(

            PendingShipmentGeographicSnapshot snapshot,

            UUID cargoId,

            int quantity

    ) {

        return new Shipment(

                snapshot.shipmentId(),

                snapshot.organizationId(),

                snapshot.reference(),

                snapshot.origin().locationId(),

                snapshot.destination().locationId(),

                snapshot.availableForPickupAt(),

                snapshot.deliveryWindowStart(),

                snapshot.deliveryWindowEnd(),

                ShipmentStatus.PENDING,

                snapshot.demandRevision(),

                List.of(

                        new ShipmentCargo(

                                UUID.randomUUID(),

                                cargoId,

                                quantity
                        )
                ),

                START,

                START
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