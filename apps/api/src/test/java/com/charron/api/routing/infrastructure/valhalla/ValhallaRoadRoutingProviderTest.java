package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.TruckRoutingProfile;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ValhallaRoadRoutingProviderTest {

    private static final JsonMapper JSON =
            JsonMapper.builder().build();

    private static final Instant CALCULATED_AT =
            Instant.parse("2026-12-19T23:00:00Z");

    private static final TruckRoutingProfile PROFILE =
            new TruckRoutingProfile(
                    new Weight(18_000_000L),
                    12_000L,
                    2_500L,
                    4_000L,
                    3
            );

    private static final RoadRoutingRequest REQUEST =
            new RoadRoutingRequest(

                    List.of(
                            new GeographicCoordinates(
                                    39.7392,
                                    -104.9903
                            ),
                            new GeographicCoordinates(
                                    39.7600,
                                    -104.9650
                            ),
                            new GeographicCoordinates(
                                    39.7500,
                                    -104.9000
                            ),
                            new GeographicCoordinates(
                                    39.7294,
                                    -104.8214
                            )
                    ),

                    PROFILE,

                    Optional.empty()
            );

    private HttpServer server;

    private URI endpoint;

    private AtomicInteger responseStatus;

    private AtomicReference<String> responseBody;

    private AtomicInteger requestCount;

    private AtomicReference<String> capturedRequest;

    private AtomicReference<String> capturedMethod;

    private AtomicInteger responseDelayMillis;

    @BeforeEach
    void startServer() throws Exception {

        responseStatus = new AtomicInteger(200);

        responseBody = new AtomicReference<>(
                loadFixture()
        );

        requestCount = new AtomicInteger();

        capturedRequest = new AtomicReference<>();

        capturedMethod = new AtomicReference<>();

        responseDelayMillis = new AtomicInteger();

        server = HttpServer.create(

                new InetSocketAddress(
                        "127.0.0.1",
                        0
                ),

                0
        );

        server.createContext("/route", exchange -> {

            try {

                requestCount.incrementAndGet();

                capturedMethod.set(
                        exchange.getRequestMethod()
                );

                capturedRequest.set(
                        new String(
                                exchange.getRequestBody()
                                        .readAllBytes(),
                                StandardCharsets.UTF_8
                        )
                );

                int delay = responseDelayMillis.get();

                if (delay > 0) {

                    Thread.sleep(delay);
                }

                byte[] body = responseBody.get()
                        .getBytes(StandardCharsets.UTF_8);

                exchange.getResponseHeaders().set(
                        "Content-Type",
                        "application/json"
                );

                exchange.sendResponseHeaders(
                        responseStatus.get(),
                        body.length
                );

                exchange.getResponseBody().write(body);

            } catch (InterruptedException failure) {

                Thread.currentThread().interrupt();

            } finally {

                exchange.close();
            }
        });

        server.start();

        endpoint = URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
                        + "/route"
        );
    }

    @AfterEach
    void stopServer() {

        if (server != null) {

            server.stop(0);
        }
    }

    @Test
    void calculatesRouteUsingActualProviderFixture() {

        var result = assertInstanceOf(

                RoadRoutingOutcome.Success.class,

                provider().route(REQUEST)
        );

        assertEquals(27831, result.distanceMeters());

        assertEquals(
                Duration.ofMillis(2124430),
                result.travelDuration()
        );

        assertEquals(3, result.legs().size());

        assertEquals(1, requestCount.get());
    }

    @Test
    void sendsPostRequestWithTruckCosting() {

        provider().route(REQUEST);

        assertEquals(
                "POST",
                capturedMethod.get()
        );

        Map<?, ?> request = JSON.readValue(

                capturedRequest.get(),

                Map.class
        );

        assertEquals(
                "truck",
                request.get("costing")
        );

        assertEquals(
                "kilometers",
                request.get("units")
        );

        assertEquals(
                4,
                ((List<?>) request.get("locations")).size()
        );
    }

    @Test
    void preservesConfiguredProvenance() {

        var result = provider().route(REQUEST);

        assertEquals(
                "valhalla",
                result.provenance().provider()
        );

        assertEquals(
                Optional.of("3.9.3"),
                result.provenance().providerVersion()
        );

        assertEquals(
                Optional.of("colorado-test"),
                result.provenance().datasetReference()
        );

        assertEquals(
                CALCULATED_AT,
                result.provenance().calculatedAt()
        );
    }

    @Test
    void disclosesProviderVehicleDefaults() {

        var result = assertInstanceOf(

                RoadRoutingOutcome.Success.class,

                provider().route(REQUEST)
        );

        assertTrue(

                result.limitations().contains(

                        RoadRoutingOutcome.Limitation
                                .PROVIDER_VEHICLE_DEFAULTS
                )
        );
    }

    @Test
    void rejectsIncompleteProfileWithoutCallingProvider() {

        var request = new RoadRoutingRequest(

                REQUEST.waypoints(),

                new TruckRoutingProfile(
                        null,
                        null,
                        null,
                        null,
                        null
                ),

                Optional.empty()
        );

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .INCOMPLETE_VEHICLE_PROFILE,

                provider().route(request)
        );

        assertEquals(0, requestCount.get());
    }

    @Test
    void rejectsExplicitDepartureTimeWithoutCallingProvider() {

        var request = new RoadRoutingRequest(

                REQUEST.waypoints(),

                PROFILE,

                Optional.of(CALCULATED_AT)
        );

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .UNSUPPORTED_REQUEST,

                provider().route(request)
        );

        assertEquals(0, requestCount.get());
    }

    @Test
    void classifiesNoRouteFound() {

        responseStatus.set(400);

        responseBody.set("""
                {
                    "error_code": 442,
                    "error": "No path could be found",
                    "status_code": 400
                }
                """);

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .NO_ROUTE_FOUND,

                provider().route(REQUEST)
        );
    }

    @Test
    void doesNotAssumeMissingRoadEdgesMeansOutsideCoverage() {

        responseStatus.set(400);

        responseBody.set("""
                {
                    "error_code": 171,
                    "error": "No suitable edges near location"
                }
                """);

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .NO_ROUTE_FOUND,

                provider().route(REQUEST)
        );
    }

    @Test
    void classifiesProviderRejectedRequest() {

        responseStatus.set(400);

        responseBody.set("""
                {
                    "error_code": 150
                }
                """);

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .PROVIDER_REJECTED_REQUEST,

                provider().route(REQUEST)
        );
    }

    @Test
    void classifiesProviderUnavailable() {

        responseStatus.set(503);

        responseBody.set("Service unavailable");

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .PROVIDER_UNAVAILABLE,

                provider().route(REQUEST)
        );
    }

    @Test
    void classifiesProviderRateLimiting() {

        responseStatus.set(429);

        responseBody.set("Too many requests");

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .PROVIDER_UNAVAILABLE,

                provider().route(REQUEST)
        );
    }

    @Test
    void classifiesGatewayTimeout() {

        responseStatus.set(504);

        responseBody.set("Gateway timeout");

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .PROVIDER_TIMEOUT,

                provider().route(REQUEST)
        );
    }

    @Test
    void classifiesClientRequestTimeout() {

        responseDelayMillis.set(1500);

        var provider = provider(
                Duration.ofMillis(200)
        );

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .PROVIDER_TIMEOUT,

                provider.route(REQUEST)
        );
    }

    @Test
    void classifiesMalformedJsonResponse() {

        responseBody.set("not valid json");

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .INVALID_PROVIDER_RESPONSE,

                provider().route(REQUEST)
        );
    }

    @Test
    void classifiesInvalidSuccessfulResponse() {

        responseBody.set("{}");

        assertFailure(

                RoadRoutingOutcome.FailureReason
                        .INVALID_PROVIDER_RESPONSE,

                provider().route(REQUEST)
        );
    }

    private ValhallaRoadRoutingProvider provider() {

        return provider(Duration.ofSeconds(5));
    }

    private ValhallaRoadRoutingProvider provider(

            Duration timeout

    ) {

        return new ValhallaRoadRoutingProvider(

                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(2))
                        .followRedirects(
                                HttpClient.Redirect.NEVER
                        )
                        .build(),

                JSON,

                endpoint,

                timeout,

                Clock.fixed(
                        CALCULATED_AT,
                        ZoneOffset.UTC
                ),

                Optional.of("3.9.3"),

                Optional.of("colorado-test"),

                Set.of(
                        RoadRoutingOutcome.Limitation
                                .NO_LIVE_TRAFFIC
                )
        );
    }

    private static void assertFailure(

            RoadRoutingOutcome.FailureReason reason,

            RoadRoutingOutcome outcome

    ) {

        var failure = assertInstanceOf(

                RoadRoutingOutcome.Failure.class,

                outcome
        );

        assertEquals(reason, failure.reason());
    }

    private static String loadFixture() throws Exception {

        try (var input =
                     ValhallaRoadRoutingProviderTest.class
                             .getResourceAsStream(
                                     "/routing/valhalla/"
                                             + "colorado-urban-route.json"
                             )) {

            assertNotNull(input);

            return new String(

                    input.readAllBytes(),

                    StandardCharsets.UTF_8
            );
        }
    }
}