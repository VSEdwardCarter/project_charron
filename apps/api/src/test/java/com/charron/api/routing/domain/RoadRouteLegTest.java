package com.charron.api.routing.domain;

import com.charron.api.location.domain.GeographicCoordinates;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RoadRouteLegTest {

    private static final RoadRouteGeometry GEOMETRY =
            new RoadRouteGeometry(
                    List.of(
                            new GeographicCoordinates(
                                    39.7392, -104.9903
                            ),
                            new GeographicCoordinates(
                                    39.7294, -104.8214
                            )
                    )
            );

    @Test
    void acceptsValidRouteLeg() {

        var leg = new RoadRouteLeg(
                0,
                27831,
                Duration.ofMillis(2124600),
                GEOMETRY
        );

        assertEquals(0, leg.legIndex());
        assertEquals(27831, leg.distanceMeters());

        assertEquals(
                Duration.ofMillis(2124600),
                leg.travelDuration()
        );

        assertEquals(GEOMETRY, leg.geometry());
    }

    @Test
    void preservesSubsecondDuration() {

        var duration = Duration.ofMillis(502642);

        var leg = new RoadRouteLeg(
                0,
                4861,
                duration,
                GEOMETRY
        );

        assertEquals(
                duration,
                leg.travelDuration()
        );
    }

    @Test
    void rejectsNegativeLegIndex() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoadRouteLeg(
                        -1,
                        1000,
                        Duration.ofMinutes(1),
                        GEOMETRY
                )
        );
    }

    @Test
    void rejectsNegativeDistance() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoadRouteLeg(
                        0,
                        -1,
                        Duration.ofMinutes(1),
                        GEOMETRY
                )
        );
    }

    @Test
    void rejectsNegativeDuration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoadRouteLeg(
                        0,
                        1000,
                        Duration.ofSeconds(-1),
                        GEOMETRY
                )
        );
    }

    @Test
    void rejectsNullDuration() {

        assertThrows(
                NullPointerException.class,
                () -> new RoadRouteLeg(
                        0,
                        1000,
                        null,
                        GEOMETRY
                )
        );
    }

    @Test
    void rejectsNullGeometry() {

        assertThrows(
                NullPointerException.class,
                () -> new RoadRouteLeg(
                        0,
                        1000,
                        Duration.ofMinutes(1),
                        null
                )
        );
    }

    @Test
    void acceptsZeroDistanceAndDuration() {

        var coordinate = GEOMETRY.start();

        var stationaryGeometry = new RoadRouteGeometry(
                List.of(coordinate, coordinate)
        );

        var leg = new RoadRouteLeg(
                0,
                0,
                Duration.ZERO,
                stationaryGeometry
        );

        assertEquals(0, leg.distanceMeters());
        assertEquals(Duration.ZERO, leg.travelDuration());
    }
}