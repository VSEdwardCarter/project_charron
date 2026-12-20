package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.location.domain.GeographicCoordinates;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ValhallaPolylineDecoderTest {

    private static final double TOLERANCE = 0.000000001;

    @Test
    void decodesColoradoCoordinateSequence() {

        var geometry = ValhallaPolylineDecoder.decode(
                "_snxjAvdbggE_sg@glp@~oRo}}Bnfg@ooxC"
        );

        assertEquals(
                4,
                geometry.coordinateCount()
        );

        assertCoordinate(
                geometry.coordinates().get(0),
                39.7392,
                -104.9903
        );

        assertCoordinate(
                geometry.coordinates().get(1),
                39.7600,
                -104.9650
        );

        assertCoordinate(
                geometry.coordinates().get(2),
                39.7500,
                -104.9000
        );

        assertCoordinate(
                geometry.coordinates().get(3),
                39.7294,
                -104.8214
        );
    }

    @Test
    void decodesPositiveAndNegativeCoordinateDeltas() {

        var geometry =
                ValhallaPolylineDecoder.decode("??AC@B");

        assertEquals(
                3,
                geometry.coordinateCount()
        );

        assertCoordinate(
                geometry.coordinates().get(0),
                0.0,
                0.0
        );

        assertCoordinate(
                geometry.coordinates().get(1),
                0.000001,
                0.000002
        );

        assertCoordinate(
                geometry.coordinates().get(2),
                0.0,
                0.0
        );
    }

    @Test
    void preservesRepeatedCoordinates() {

        var geometry =
                ValhallaPolylineDecoder.decode("????");

        assertEquals(
                2,
                geometry.coordinateCount()
        );

        assertEquals(
                geometry.start(),
                geometry.end()
        );
    }

    @Test
    void supportsGeographicCoordinateBoundaries() {

        var geometry =
                ValhallaPolylineDecoder.decode(
                        "_gdtjD~niivI~niivI__tsmT"
                );

        assertEquals(
                2,
                geometry.coordinateCount()
        );

        assertCoordinate(
                geometry.start(),
                90.0,
                -180.0
        );

        assertCoordinate(
                geometry.end(),
                -90.0,
                180.0
        );
    }

    @Test
    void rejectsNullGeometry() {

        assertThrows(
                NullPointerException.class,
                () -> ValhallaPolylineDecoder.decode(null)
        );
    }

    @Test
    void rejectsEmptyGeometry() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaPolylineDecoder.decode("")
        );
    }

    @Test
    void rejectsSingleCoordinateGeometry() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaPolylineDecoder.decode("??")
        );
    }

    @Test
    void rejectsUnpairedLatitudeComponent() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaPolylineDecoder.decode("???")
        );
    }

    @Test
    void rejectsTruncatedContinuationComponent() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaPolylineDecoder.decode("??_")
        );
    }

    @Test
    void rejectsInvalidCharacters() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaPolylineDecoder.decode("??!?")
        );
    }

    @Test
    void rejectsOversizedCoordinateComponent() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaPolylineDecoder.decode(
                        "~~~~~~~?"
                )
        );
    }

    @Test
    void rejectsLatitudeOutsideGeographicRange() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaPolylineDecoder.decode(
                        "_keqlD???"
                )
        );
    }

    @Test
    void rejectsLongitudeOutsideGeographicRange() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ValhallaPolylineDecoder.decode(
                        "?_sjfxI??"
                )
        );
    }

    private static void assertCoordinate(

            GeographicCoordinates coordinate,

            double expectedLatitude,

            double expectedLongitude

    ) {

        assertEquals(
                expectedLatitude,
                coordinate.latitude(),
                TOLERANCE
        );

        assertEquals(
                expectedLongitude,
                coordinate.longitude(),
                TOLERANCE
        );
    }
}