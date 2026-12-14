package com.charron.api.location.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GeographicCoordinatesTest {

    @Test
    void acceptsValidCoordinates() {

        GeographicCoordinates coordinates =
                new GeographicCoordinates(
                        39.75,
                        -104.95
                );

        assertEquals(39.75, coordinates.latitude());
        assertEquals(-104.95, coordinates.longitude());
    }

    @Test
    void acceptsCoordinateBoundaries() {

        assertDoesNotThrow(() ->
                new GeographicCoordinates(-90.0, -180.0)
        );

        assertDoesNotThrow(() ->
                new GeographicCoordinates(90.0, 180.0)
        );
    }

    @Test
    void acceptsZeroCoordinates() {

        assertDoesNotThrow(() ->
                new GeographicCoordinates(0.0, 0.0)
        );
    }

    @Test
    void rejectsLatitudeAboveMaximum() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicCoordinates(90.01, 0.0)
        );
    }

    @Test
    void rejectsLatitudeBelowMinimum() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicCoordinates(-90.01, 0.0)
        );
    }

    @Test
    void rejectsLongitudeAboveMaximum() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicCoordinates(0.0, 180.01)
        );
    }

    @Test
    void rejectsLongitudeBelowMinimum() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new GeographicCoordinates(0.0, -180.01)
        );
    }

    @Test
    void rejectsNonFiniteLatitude() {

        for (double value : new double[]{
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY
        }) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeographicCoordinates(value, 0.0)
            );
        }
    }

    @Test
    void rejectsNonFiniteLongitude() {

        for (double value : new double[]{
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY
        }) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> new GeographicCoordinates(0.0, value)
            );
        }
    }

    @Test
    void coordinatesHaveValueEquality() {

        assertEquals(
                new GeographicCoordinates(39.75, -104.95),
                new GeographicCoordinates(39.75, -104.95)
        );
    }
}