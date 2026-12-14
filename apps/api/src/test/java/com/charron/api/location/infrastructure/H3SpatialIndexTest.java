package com.charron.api.location.infrastructure;

import com.charron.api.location.domain.GeographicCoordinates;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class H3SpatialIndexTest {

    private final H3SpatialIndex spatialIndex =
            new H3SpatialIndex();

    private static final GeographicCoordinates DENVER =
            new GeographicCoordinates(
                    39.7392,
                    -104.9903
            );

    @Test
    void indexesGeographicCoordinates() {

        String cell = spatialIndex.cell(DENVER, 8);

        assertNotNull(cell);
        assertEquals(15, cell.length());
        assertTrue(cell.matches("[0-9a-f]+"));
    }

    @Test
    void indexingIsDeterministic() {

        assertEquals(
                spatialIndex.cell(DENVER, 8),
                spatialIndex.cell(DENVER, 8)
        );
    }

    @Test
    void differentResolutionsProduceDifferentCells() {

        assertNotEquals(
                spatialIndex.cell(DENVER, 7),
                spatialIndex.cell(DENVER, 8)
        );
    }

    @Test
    void geographicallySeparatedLocationsProduceDifferentCells() {

        GeographicCoordinates pueblo =
                new GeographicCoordinates(
                        38.2544,
                        -104.6091
                );

        assertNotEquals(
                spatialIndex.cell(DENVER, 8),
                spatialIndex.cell(pueblo, 8)
        );
    }

    @Test
    void retrievesCellBoundary() {

        String cell = spatialIndex.cell(DENVER, 8);

        List<GeographicCoordinates> boundary =
                spatialIndex.boundary(cell);

        assertEquals(6, boundary.size());

        for (GeographicCoordinates point : boundary) {

            assertTrue(
                    Math.abs(
                            point.latitude() - DENVER.latitude()
                    ) < 0.02
            );

            assertTrue(
                    Math.abs(
                            point.longitude() - DENVER.longitude()
                    ) < 0.02
            );
        }
    }

    @Test
    void zeroRadiusReturnsOriginCell() {

        String cell = spatialIndex.cell(DENVER, 8);

        assertEquals(
                List.of(cell),
                spatialIndex.neighborhood(cell, 0)
        );
    }

    @Test
    void retrievesImmediateNeighborhood() {

        String cell = spatialIndex.cell(DENVER, 8);

        List<String> neighborhood =
                spatialIndex.neighborhood(cell, 1);

        assertEquals(7, neighborhood.size());
        assertTrue(neighborhood.contains(cell));

        assertEquals(
                neighborhood.size(),
                new HashSet<>(neighborhood).size()
        );
    }

    @Test
    void rejectsInvalidResolution() {

        assertThrows(
                IllegalArgumentException.class,
                () -> spatialIndex.cell(DENVER, -1)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> spatialIndex.cell(DENVER, 16)
        );
    }

    @Test
    void rejectsInvalidCell() {

        assertThrows(
                IllegalArgumentException.class,
                () -> spatialIndex.boundary("invalid")
        );
    }

    @Test
    void rejectsInvalidNeighborhoodRadius() {

        String cell = spatialIndex.cell(DENVER, 8);

        assertThrows(
                IllegalArgumentException.class,
                () -> spatialIndex.neighborhood(cell, -1)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> spatialIndex.neighborhood(cell, 11)
        );
    }
}