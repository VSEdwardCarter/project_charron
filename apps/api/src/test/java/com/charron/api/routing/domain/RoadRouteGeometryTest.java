package com.charron.api.routing.domain;

import com.charron.api.location.domain.GeographicCoordinates;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RoadRouteGeometryTest {

    private static final GeographicCoordinates DENVER =
            new GeographicCoordinates(39.7392, -104.9903);

    private static final GeographicCoordinates AURORA =
            new GeographicCoordinates(39.7294, -104.8214);

    @Test
    void preservesCoordinateOrder() {

        var intermediate =
                new GeographicCoordinates(39.75, -104.90);

        var geometry = new RoadRouteGeometry(
                List.of(DENVER, intermediate, AURORA)
        );

        assertEquals(DENVER, geometry.start());
        assertEquals(AURORA, geometry.end());
        assertEquals(3, geometry.coordinateCount());

        assertEquals(
                intermediate,
                geometry.coordinates().get(1)
        );
    }

    @Test
    void defensivelyCopiesCoordinates() {

        var coordinates = new ArrayList<>(
                List.of(DENVER, AURORA)
        );

        var geometry = new RoadRouteGeometry(coordinates);

        coordinates.clear();

        assertEquals(2, geometry.coordinateCount());
    }

    @Test
    void exposesImmutableCoordinates() {

        var geometry = new RoadRouteGeometry(
                List.of(DENVER, AURORA)
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> geometry.coordinates().clear()
        );
    }

    @Test
    void rejectsEmptyGeometry() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoadRouteGeometry(List.of())
        );
    }

    @Test
    void rejectsSingleCoordinateGeometry() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RoadRouteGeometry(List.of(DENVER))
        );
    }

    @Test
    void rejectsNullCoordinateCollection() {

        assertThrows(
                NullPointerException.class,
                () -> new RoadRouteGeometry(null)
        );
    }

    @Test
    void rejectsNullCoordinateElement() {

        assertThrows(
                NullPointerException.class,
                () -> new RoadRouteGeometry(
                        Arrays.asList(DENVER, null, AURORA)
                )
        );
    }

    @Test
    void preservesRepeatedCoordinates() {

        var geometry = new RoadRouteGeometry(
                List.of(DENVER, DENVER, AURORA)
        );

        assertEquals(3, geometry.coordinateCount());
    }
}