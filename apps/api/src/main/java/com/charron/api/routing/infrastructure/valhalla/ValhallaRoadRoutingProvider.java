package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.RoutingProvenance;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.charron.api.routing.domain
        .RoadRoutingOutcome.FailureReason;

import static com.charron.api.routing.domain
        .RoadRoutingOutcome.Limitation;

public final class ValhallaRoadRoutingProvider
        implements RoadRoutingProvider {

    private final HttpClient httpClient;

    private final JsonMapper jsonMapper;

    private final URI routeEndpoint;

    private final Duration requestTimeout;

    private final Clock clock;

    private final Optional<String> providerVersion;

    private final Optional<String> datasetReference;

    private final Set<Limitation> limitations;

    public ValhallaRoadRoutingProvider(

            HttpClient httpClient,

            JsonMapper jsonMapper,

            URI routeEndpoint,

            Duration requestTimeout,

            Clock clock,

            Optional<String> providerVersion,

            Optional<String> datasetReference,

            Set<Limitation> limitations

    ) {

        this.httpClient = Objects.requireNonNull(
                httpClient
        );

        this.jsonMapper = Objects.requireNonNull(
                jsonMapper
        );

        this.routeEndpoint = validateEndpoint(
                routeEndpoint
        );

        this.requestTimeout = Objects.requireNonNull(
                requestTimeout
        );

        if (requestTimeout.isZero()
                || requestTimeout.isNegative()) {

            throw new IllegalArgumentException(
                    "Routing request timeout must be positive"
            );
        }

        this.clock = Objects.requireNonNull(clock);

        var validatedProvenance =
                new RoutingProvenance(

                        "valhalla",

                        providerVersion,

                        datasetReference,

                        clock.instant()
                );

        this.providerVersion =
                validatedProvenance.providerVersion();

        this.datasetReference =
                validatedProvenance.datasetReference();

        var declaredLimitations =
                EnumSet.noneOf(Limitation.class);

        declaredLimitations.addAll(
                Objects.requireNonNull(limitations)
        );

        declaredLimitations.add(
                Limitation.PROVIDER_VEHICLE_DEFAULTS
        );

        this.limitations = Set.copyOf(
                declaredLimitations
        );
    }

    @Override
    public RoadRoutingOutcome route(

            RoadRoutingRequest request

    ) {

        Objects.requireNonNull(request);

        if (!request.vehicleProfile()
                .hasCompleteCharacteristics()) {

            return failure(

                    request,

                    FailureReason.INCOMPLETE_VEHICLE_PROFILE,

                    "Missing truck routing characteristics: "
                            + request.vehicleProfile()
                            .missingCharacteristics()
            );
        }

        if (request.departureTime().isPresent()) {

            return failure(

                    request,

                    FailureReason.UNSUPPORTED_REQUEST,

                    "Explicit departure-time routing "
                            + "is not yet supported"
            );
        }

        String requestBody;

        try {

            requestBody = jsonMapper.writeValueAsString(

                    ValhallaRoutingRequestMapper.map(
                            request
                    )
            );

        } catch (RuntimeException failure) {

            return failure(

                    request,

                    FailureReason.INVALID_REQUEST,

                    "Unable to construct Valhalla routing request"
            );
        }

        var httpRequest = HttpRequest.newBuilder(
                        routeEndpoint
                )

                .timeout(requestTimeout)

                .header(
                        "Content-Type",
                        "application/json"
                )

                .header(
                        "Accept",
                        "application/json"
                )

                .POST(
                        HttpRequest.BodyPublishers.ofString(
                                requestBody,
                                StandardCharsets.UTF_8
                        )
                )

                .build();

        HttpResponse<String> response;

        try {

            response = httpClient.send(

                    httpRequest,

                    HttpResponse.BodyHandlers.ofString(
                            StandardCharsets.UTF_8
                    )
            );

        } catch (HttpTimeoutException failure) {

            return failure(

                    request,

                    FailureReason.PROVIDER_TIMEOUT,

                    "Valhalla routing request timed out"
            );

        } catch (InterruptedException failure) {

            Thread.currentThread().interrupt();

            return failure(

                    request,

                    FailureReason.PROVIDER_UNAVAILABLE,

                    "Valhalla routing request was interrupted"
            );

        } catch (IOException failure) {

            return failure(

                    request,

                    FailureReason.PROVIDER_UNAVAILABLE,

                    "Unable to communicate with Valhalla"
            );
        }

        int statusCode = response.statusCode();

        if (statusCode < 200 || statusCode >= 300) {

            return classifyError(

                    request,

                    statusCode,

                    response.body()
            );
        }

        try {

            Map<?, ?> decoded = jsonMapper.readValue(

                    response.body(),

                    Map.class
            );

            return ValhallaRoutingResponseMapper.map(

                    decoded,

                    request,

                    provenance(),

                    limitations
            );

        } catch (RuntimeException failure) {

            return failure(

                    request,

                    FailureReason.INVALID_PROVIDER_RESPONSE,

                    "Unable to normalize Valhalla routing response"
            );
        }
    }

    private RoadRoutingOutcome.Failure classifyError(

            RoadRoutingRequest request,

            int httpStatus,

            String responseBody

    ) {

        if (httpStatus == 408 || httpStatus == 504) {

            return failure(

                    request,

                    FailureReason.PROVIDER_TIMEOUT,

                    "Valhalla returned HTTP " + httpStatus
            );
        }

        if (httpStatus == 429 || httpStatus >= 500) {

            return failure(

                    request,

                    FailureReason.PROVIDER_UNAVAILABLE,

                    "Valhalla returned HTTP " + httpStatus
            );
        }

        Optional<Integer> providerCode =
                extractProviderErrorCode(responseBody);

        if (providerCode.isPresent()

                && Set.of(170, 171, 441, 442)
                .contains(providerCode.get())) {

            return failure(

                    request,

                    FailureReason.NO_ROUTE_FOUND,

                    "Valhalla could not calculate a suitable "
                            + "road route; provider code "
                            + providerCode.get()
            );
        }

        if (httpStatus >= 400 && httpStatus < 500) {

            return failure(

                    request,

                    FailureReason.PROVIDER_REJECTED_REQUEST,

                    "Valhalla rejected the request; HTTP "
                            + httpStatus
                            + providerCode
                            .map(code -> ", provider code " + code)
                            .orElse("")
            );
        }

        return failure(

                request,

                FailureReason.INVALID_PROVIDER_RESPONSE,

                "Unexpected Valhalla HTTP status "
                        + httpStatus
        );
    }

    private Optional<Integer> extractProviderErrorCode(

            String responseBody

    ) {

        try {

            Map<?, ?> response = jsonMapper.readValue(

                    responseBody,

                    Map.class
            );

            if (response != null

                    && response.get("error_code")
                    instanceof Number number) {

                return Optional.of(

                        new BigDecimal(number.toString())
                                .intValueExact()
                );
            }

        } catch (RuntimeException ignored) {

            // The HTTP status remains available to classify
            // the failure when the body cannot be interpreted.
        }

        return Optional.empty();
    }

    private RoutingProvenance provenance() {

        return new RoutingProvenance(

                "valhalla",

                providerVersion,

                datasetReference,

                clock.instant()
        );
    }

    private RoadRoutingOutcome.Failure failure(

            RoadRoutingRequest request,

            FailureReason reason,

            String message

    ) {

        return new RoadRoutingOutcome.Failure(

                request,

                provenance(),

                reason,

                message
        );
    }

    private static URI validateEndpoint(

            URI endpoint

    ) {

        Objects.requireNonNull(endpoint);

        if (!endpoint.isAbsolute()

                || endpoint.getHost() == null

                || endpoint.getUserInfo() != null

                || endpoint.getQuery() != null

                || endpoint.getFragment() != null

                || !("http".equalsIgnoreCase(
                endpoint.getScheme()
        ) || "https".equalsIgnoreCase(
                endpoint.getScheme()
        ))) {

            throw new IllegalArgumentException(
                    "Valhalla endpoint must be an absolute "
                            + "HTTP or HTTPS URI without credentials, "
                            + "query parameters, or fragments"
            );
        }

        return endpoint;
    }
}