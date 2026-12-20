package com.charron.api.routing.domain;

import com.charron.api.location.domain.GeographicCoordinates;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RoutingCoverageBoundsTest {

    private static final RoutingCoverageBounds COLORADO =
            new RoutingCoverageBounds(
                    36.8,
                    -109.2,
                    41.2,
                    -101.8
            );

    @Test
    void containsDenver() {

        assertTrue(

                COLORADO.contains(
                        new GeographicCoordinates(
                                39.7392,
                                -104.9903
                        )
                )
        );
    }

    @Test
    void excludesNewJersey() {

        assertFalse(

                COLORADO.contains(
                        new GeographicCoordinates(
                                40.6639,
                                -74.2107
                        )
                )
        );
    }

    @Test
    void excludesFlorida() {

        assertFalse(

                COLORADO.contains(
                        new GeographicCoordinates(
                                25.7617,
                                -80.1918
                        )
                )
        );
    }

    @Test
    void includesEnvelopeBoundaries() {

        assertTrue(

                COLORADO.contains(
                        new GeographicCoordinates(
                                36.8,
                                -109.2
                        )
                )
        );

        assertTrue(

                COLORADO.contains(
                        new GeographicCoordinates(
                                41.2,
                                -101.8
                        )
                )
        );
    }

    @Test
    void rejectsReversedLatitudeBounds() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new RoutingCoverageBounds(
                        41.2,
                        -109.2,
                        36.8,
                        -101.8
                )
        );
    }

    @Test
    void rejectsReversedLongitudeBounds() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new RoutingCoverageBounds(
                        36.8,
                        -101.8,
                        41.2,
                        -109.2
                )
        );
    }

    @Test
    void rejectsInvalidGeographicCoordinates() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new RoutingCoverageBounds(
                        -95,
                        -109.2,
                        41.2,
                        -101.8
                )
        );
    }
}