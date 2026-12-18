package com.charron.api.location.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GeographicDistanceTest {

    @Test
    void identicalCoordinatesHaveZeroDistance() {

        GeographicCoordinates coordinates =
                new GeographicCoordinates(
                        39.7392,
                        -104.9903
                );

        assertEquals(
                0.0,
                GeographicDistance.betweenMeters(
                        coordinates,
                        coordinates
                ),
                0.001
        );
    }

    @Test
    void calculatesDistanceAcrossOneDegreeOfLongitude() {

        GeographicCoordinates origin =
                new GeographicCoordinates(0.0, 0.0);

        GeographicCoordinates destination =
                new GeographicCoordinates(0.0, 1.0);

        assertEquals(
                111_195.0,
                GeographicDistance.betweenMeters(
                        origin,
                        destination
                ),
                1.0
        );
    }

    @Test
    void calculatesDistanceAcrossOneDegreeOfLatitude() {

        GeographicCoordinates origin =
                new GeographicCoordinates(0.0, 0.0);

        GeographicCoordinates destination =
                new GeographicCoordinates(1.0, 0.0);

        assertEquals(
                111_195.0,
                GeographicDistance.betweenMeters(
                        origin,
                        destination
                ),
                1.0
        );
    }

    @Test
    void distanceIsSymmetric() {

        GeographicCoordinates origin =
                new GeographicCoordinates(
                        39.7392,
                        -104.9903
                );

        GeographicCoordinates destination =
                new GeographicCoordinates(
                        38.8339,
                        -104.8214
                );

        assertEquals(
                GeographicDistance.betweenMeters(
                        origin,
                        destination
                ),
                GeographicDistance.betweenMeters(
                        destination,
                        origin
                ),
                0.001
        );
    }

    @Test
    void calculatesDistanceAcrossAntimeridian() {

        GeographicCoordinates origin =
                new GeographicCoordinates(0.0, 179.5);

        GeographicCoordinates destination =
                new GeographicCoordinates(0.0, -179.5);

        assertEquals(
                111_195.0,
                GeographicDistance.betweenMeters(
                        origin,
                        destination
                ),
                1.0
        );
    }

    @Test
    void calculatesDistanceBetweenAntipodalCoordinates() {

        GeographicCoordinates origin =
                new GeographicCoordinates(0.0, 0.0);

        GeographicCoordinates destination =
                new GeographicCoordinates(0.0, 180.0);

        double distance =
                GeographicDistance.betweenMeters(
                        origin,
                        destination
                );

        assertTrue(Double.isFinite(distance));

        assertEquals(
                20_015_114.4,
                distance,
                1.0
        );
    }

    @Test
    void rejectsNullOrigin() {

        GeographicCoordinates destination =
                new GeographicCoordinates(0.0, 0.0);

        assertThrows(
                NullPointerException.class,
                () -> GeographicDistance.betweenMeters(
                        null,
                        destination
                )
        );
    }

    @Test
    void rejectsNullDestination() {

        GeographicCoordinates origin =
                new GeographicCoordinates(0.0, 0.0);

        assertThrows(
                NullPointerException.class,
                () -> GeographicDistance.betweenMeters(
                        origin,
                        null
                )
        );
    }
}