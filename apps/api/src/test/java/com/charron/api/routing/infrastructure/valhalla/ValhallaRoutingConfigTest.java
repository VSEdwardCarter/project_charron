package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.routing.application.GuardedRoadRoutingProvider;
import com.charron.api.routing.application.RoadRoutingProvider;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner
        .ApplicationContextRunner;

import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class ValhallaRoutingConfigTest {

    private static final String PREFIX =
            "charron.routing.valhalla.";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()

                    .withUserConfiguration(
                            ValhallaRoutingConfig.class
                    )

                    .withBean(
                            JsonMapper.class,
                            () -> JsonMapper.builder().build()
                    );

    @Test
    void routingIsDisabledByDefault() {

        contextRunner.run(context -> {

            assertNull(context.getStartupFailure());

            assertTrue(
                    context.getBeansOfType(
                            RoadRoutingProvider.class
                    ).isEmpty()
            );
        });
    }

    @Test
    void routingCanBeExplicitlyDisabled() {

        contextRunner

                .withPropertyValues(
                        PREFIX + "enabled=false"
                )

                .run(context -> {

                    assertNull(context.getStartupFailure());

                    assertTrue(

                            context.getBeansOfType(
                                    RoadRoutingProvider.class
                            ).isEmpty()
                    );
                });
    }

    @Test
    void enabledRoutingRegistersProvider() {

        enabledContext().run(context -> {

            assertNull(context.getStartupFailure());

            var providers = context.getBeansOfType(
                    RoadRoutingProvider.class
            );

            assertEquals(1, providers.size());

            assertInstanceOf(

                    GuardedRoadRoutingProvider.class,

                    providers.values()
                            .iterator()
                            .next()
            );
        });
    }

    @Test
    void enabledRoutingRequiresEndpoint() {

        contextRunner

                .withPropertyValues(
                        PREFIX + "enabled=true",
                        PREFIX + "limitations="
                )

                .run(context ->

                        assertNotNull(
                                context.getStartupFailure()
                        )
                );
    }

    @Test
    void enabledRoutingRequiresLimitationsDeclaration() {

        contextRunner

                .withPropertyValues(
                        PREFIX + "enabled=true",

                        PREFIX + "endpoint="
                                + "http://127.0.0.1:8003/route"
                )

                .run(context ->

                        assertNotNull(
                                context.getStartupFailure()
                        )
                );
    }

    @Test
    void rejectsInvalidConnectionTimeout() {

        enabledContext()

                .withPropertyValues(
                        PREFIX + "connect.timeout.millis=0"
                )

                .run(context ->

                        assertNotNull(
                                context.getStartupFailure()
                        )
                );
    }

    @Test
    void rejectsInvalidRequestTimeout() {

        enabledContext()

                .withPropertyValues(
                        PREFIX + "request.timeout.millis=-1"
                )

                .run(context ->

                        assertNotNull(
                                context.getStartupFailure()
                        )
                );
    }

    @Test
    void rejectsUnknownRoutingLimitation() {

        enabledContext()

                .withPropertyValues(
                        PREFIX + "limitations=UNKNOWN_LIMITATION"
                )

                .run(context ->

                        assertNotNull(
                                context.getStartupFailure()
                        )
                );
    }

    @Test
    void rejectsUnsupportedEndpointScheme() {

        enabledContext()

                .withPropertyValues(
                        PREFIX + "endpoint=file:///tmp/route"
                )

                .run(context ->

                        assertNotNull(
                                context.getStartupFailure()
                        )
                );
    }

    @Test
    void regionalRoutingRequiresCoverageBounds() {

        contextRunner.withPropertyValues(

                PREFIX + "enabled=true",

                PREFIX + "endpoint="
                        + "http://127.0.0.1:8003/route",

                PREFIX + "limitations=REGIONAL_GRAPH_COVERAGE"

        ).run(context ->

                assertNotNull(
                        context.getStartupFailure()
                )
        );
    }

    @Test
    void rejectsMalformedCoverageBounds() {

        enabledContext()

                .withPropertyValues(
                        PREFIX + "coverage.bounds=36.8,-109.2"
                )

                .run(context ->

                        assertNotNull(
                                context.getStartupFailure()
                        )
                );
    }

    @Test
    void rejectsInvalidConcurrentRequestLimit() {

        enabledContext()

                .withPropertyValues(
                        PREFIX + "max.concurrent.requests=0"
                )

                .run(context ->

                        assertNotNull(
                                context.getStartupFailure()
                        )
                );
    }

    private ApplicationContextRunner enabledContext() {

        return contextRunner.withPropertyValues(

                PREFIX + "enabled=true",

                PREFIX + "endpoint="
                        + "http://127.0.0.1:8003/route",

                PREFIX + "provider.version=3.9.3",

                PREFIX + "dataset.reference=colorado-test",

                PREFIX + "coverage.bounds="
                        + "36.8,-109.2,41.2,-101.8",

                PREFIX + "limitations="
                        + "NO_LIVE_TRAFFIC,"
                        + "REGIONAL_GRAPH_COVERAGE"
        );
    }
}