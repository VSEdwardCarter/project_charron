package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.routing.application.GuardedRoadRoutingProvider;
import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.RoutingCoverageBounds;
import com.charron.api.routing.domain.RoutingProvenance;
import com.charron.api.routing.domain.RoadRoutingOutcome;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition
        .ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration(proxyBeanMethods = false)

@ConditionalOnProperty(
        prefix = "charron.routing.valhalla",
        name = "enabled",
        havingValue = "true"
)
public class ValhallaRoutingConfig {

    private static final String PREFIX =
            "charron.routing.valhalla.";

    @Bean(destroyMethod = "close")
    public HttpClient valhallaHttpClient(

            Environment environment

    ) {

        long timeoutMillis = environment.getProperty(

                PREFIX + "connect.timeout.millis",

                Long.class,

                2000L
        );

        return HttpClient.newBuilder()

                .connectTimeout(
                        positiveDuration(timeoutMillis)
                )

                .followRedirects(
                        HttpClient.Redirect.NEVER
                )

                .build();
    }

    @Bean
    public RoadRoutingProvider valhallaRoadRoutingProvider(

            @Qualifier("valhallaHttpClient")
            HttpClient httpClient,

            JsonMapper jsonMapper,

            Environment environment

    ) {

        String endpoint = environment.getRequiredProperty(
                PREFIX + "endpoint"
        );

        long requestTimeoutMillis = environment.getProperty(

                PREFIX + "request.timeout.millis",

                Long.class,

                10000L
        );

        var clock = Clock.systemUTC();

        var providerVersion = optionalProperty(
                environment,
                PREFIX + "provider.version"
        );

        var datasetReference = optionalProperty(
                environment,
                PREFIX + "dataset.reference"
        );

        var limitations = parseLimitations(
                environment.getRequiredProperty(
                        PREFIX + "limitations"
                )
        );

        var coverageBounds = optionalProperty(
                environment,
                PREFIX + "coverage.bounds"
        ).map(ValhallaRoutingConfig::parseCoverageBounds);

        if (limitations.contains(
                RoadRoutingOutcome.Limitation
                        .REGIONAL_GRAPH_COVERAGE
        ) && coverageBounds.isEmpty()) {

            throw new IllegalArgumentException(
                    "Regional routing requires a configured "
                            + "coverage envelope"
            );
        }

        int maximumWaypoints = environment.getProperty(

                PREFIX + "max.waypoints",

                Integer.class,

                16
        );

        int maximumConcurrentRequests =
                environment.getProperty(

                        PREFIX + "max.concurrent.requests",

                        Integer.class,

                        2
                );

        var delegate = new ValhallaRoadRoutingProvider(

                httpClient,

                jsonMapper,

                URI.create(endpoint),

                positiveDuration(requestTimeoutMillis),

                clock,

                providerVersion,

                datasetReference,

                limitations
        );

        return new GuardedRoadRoutingProvider(

                delegate,

                coverageBounds,

                maximumWaypoints,

                maximumConcurrentRequests,

                () -> new RoutingProvenance(

                        "valhalla",

                        providerVersion,

                        datasetReference,

                        clock.instant()
                )
        );
    }

    private static RoutingCoverageBounds parseCoverageBounds(

            String configuredBounds

    ) {

        String[] values = configuredBounds.split(",", -1);

        if (values.length != 4) {

            throw new IllegalArgumentException(
                    "Routing coverage requires four values: "
                            + "minimum latitude, minimum longitude, "
                            + "maximum latitude, maximum longitude"
            );
        }

        return new RoutingCoverageBounds(

                Double.parseDouble(values[0].trim()),

                Double.parseDouble(values[1].trim()),

                Double.parseDouble(values[2].trim()),

                Double.parseDouble(values[3].trim())
        );
    }

    private static Duration positiveDuration(

            long milliseconds

    ) {

        if (milliseconds <= 0) {

            throw new IllegalArgumentException(
                    "Routing timeout must be positive"
            );
        }

        return Duration.ofMillis(milliseconds);
    }

    private static Optional<String> optionalProperty(

            Environment environment,

            String property

    ) {

        return Optional.ofNullable(

                        environment.getProperty(property)

                ).map(String::trim)

                .filter(value -> !value.isEmpty());
    }

    private static Set<RoadRoutingOutcome.Limitation>
    parseLimitations(String configuredLimitations) {

        if (configuredLimitations.isBlank()) {

            return Set.of();
        }

        return Arrays.stream(
                        configuredLimitations.split(",")
                )

                .map(String::trim)

                .map(RoadRoutingOutcome.Limitation::valueOf)

                .collect(Collectors.toUnmodifiableSet());
    }
}