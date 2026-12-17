package com.charron.api.location.application;

import com.charron.api.location.domain.CoordinateSource;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;
import com.charron.api.location.domain.OperationalLocation;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OperationalLocationServiceTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID LOCATION_ID =
            UUID.randomUUID();

    private static final GeographicCoordinates COORDINATES =
            new GeographicCoordinates(
                    39.7392,
                    -104.9903
            );

    private final OperationalLocationRepository repository =
            mock(OperationalLocationRepository.class);

    private final OperationalLocationService service =
            new OperationalLocationService(repository);

    // ========================================================
    // Registration
    // ========================================================

    @Test
    void registersOrganizationOwnedOperationalLocation() {

        OperationalLocation persisted = existingLocation();

        when(repository.findById(
                eq(ORGANIZATION_ID),
                any(UUID.class)
        )).thenReturn(Optional.of(persisted));

        Instant before = Instant.now();

        OperationalLocation result = register(
                ORGANIZATION_ID,
                "Denver Distribution Center"
        );

        Instant after = Instant.now();

        var captor = ArgumentCaptor.forClass(
                OperationalLocation.class
        );

        verify(repository).insert(
                eq(ORGANIZATION_ID),
                captor.capture()
        );

        OperationalLocation submitted = captor.getValue();

        assertNotNull(submitted.id());

        assertEquals(
                ORGANIZATION_ID,
                submitted.organizationId()
        );

        assertEquals(
                "Denver Distribution Center",
                submitted.name()
        );

        assertEquals(
                LocationType.DISTRIBUTION_CENTER,
                submitted.locationType()
        );

        assertEquals(
                "100 Example Street",
                submitted.streetAddress()
        );

        assertEquals("Building A", submitted.streetAddressLine2());
        assertEquals("Denver", submitted.city());
        assertEquals("CO", submitted.stateProvince());
        assertEquals("80201", submitted.postalCode());
        assertEquals("US", submitted.countryCode());
        assertEquals(COORDINATES, submitted.coordinates());

        assertEquals(
                CoordinateSource.USER_PROVIDED,
                submitted.coordinateSource()
        );

        assertNull(submitted.geographicReferenceId());

        assertFalse(submitted.createdAt().isBefore(before));
        assertFalse(submitted.createdAt().isAfter(after));

        assertEquals(
                submitted.createdAt(),
                submitted.updatedAt()
        );

        verify(repository).findById(
                ORGANIZATION_ID,
                submitted.id()
        );

        assertSame(persisted, result);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void registrationPersistsBeforeRetrieval() {

        when(repository.findById(
                eq(ORGANIZATION_ID),
                any(UUID.class)
        )).thenReturn(Optional.of(existingLocation()));

        register(
                ORGANIZATION_ID,
                "Denver Distribution Center"
        );

        var order = inOrder(repository);

        var captor = ArgumentCaptor.forClass(
                OperationalLocation.class
        );

        order.verify(repository).insert(
                eq(ORGANIZATION_ID),
                captor.capture()
        );

        order.verify(repository).findById(
                ORGANIZATION_ID,
                captor.getValue().id()
        );

        order.verifyNoMoreInteractions();
    }

    @Test
    void generatesIndependentLocationIdentifiers() {

        when(repository.findById(
                eq(ORGANIZATION_ID),
                any(UUID.class)
        )).thenAnswer(invocation -> {

            UUID locationId = invocation.getArgument(1);

            return Optional.of(
                    new OperationalLocation(
                            locationId,
                            ORGANIZATION_ID,
                            null,
                            "Denver Distribution Center",
                            LocationType.DISTRIBUTION_CENTER,
                            null,
                            null,
                            null,
                            null,
                            null,
                            "US",
                            COORDINATES,
                            CoordinateSource.USER_PROVIDED,
                            Instant.EPOCH,
                            Instant.EPOCH
                    )
            );
        });

        OperationalLocation first = register(
                ORGANIZATION_ID,
                "Denver Distribution Center"
        );

        OperationalLocation second = register(
                ORGANIZATION_ID,
                "Denver Distribution Center"
        );

        assertNotEquals(
                first.id(),
                second.id()
        );

        verify(repository, times(2)).insert(
                eq(ORGANIZATION_ID),
                any(OperationalLocation.class)
        );
    }

    @Test
    void rejectsInvalidRegistrationBeforePersistence() {

        assertThrows(
                IllegalArgumentException.class,
                () -> register(
                        ORGANIZATION_ID,
                        " "
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingRegistrationOrganization() {

        assertThrows(
                NullPointerException.class,
                () -> register(
                        null,
                        "Denver Distribution Center"
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void failsWhenRegisteredLocationCannotBeRetrieved() {

        when(repository.findById(
                eq(ORGANIZATION_ID),
                any(UUID.class)
        )).thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                () -> register(
                        ORGANIZATION_ID,
                        "Denver Distribution Center"
                )
        );

        verify(repository).insert(
                eq(ORGANIZATION_ID),
                any(OperationalLocation.class)
        );

        verify(repository).findById(
                eq(ORGANIZATION_ID),
                any(UUID.class)
        );
    }

    // ========================================================
    // Individual retrieval
    // ========================================================

    @Test
    void retrievesLocationWithinRequestedOrganization() {

        OperationalLocation location = existingLocation();

        when(repository.findById(
                ORGANIZATION_ID,
                LOCATION_ID
        )).thenReturn(Optional.of(location));

        assertSame(
                location,
                service.findById(
                        ORGANIZATION_ID,
                        LOCATION_ID
                )
        );

        verify(repository).findById(
                ORGANIZATION_ID,
                LOCATION_ID
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void rejectsUnavailableLocation() {

        when(repository.findById(
                ORGANIZATION_ID,
                LOCATION_ID
        )).thenReturn(Optional.empty());

        assertThrows(
                NoSuchElementException.class,
                () -> service.findById(
                        ORGANIZATION_ID,
                        LOCATION_ID
                )
        );
    }

    // ========================================================
    // Paginated retrieval
    // ========================================================

    @Test
    void retrievesRequestedPage() {

        List<OperationalLocation> expected =
                List.of(existingLocation());

        when(repository.findPage(
                ORGANIZATION_ID,
                50,
                100L
        )).thenReturn(expected);

        assertEquals(
                expected,
                service.findPage(
                        ORGANIZATION_ID,
                        50,
                        100L
                )
        );

        verify(repository).findPage(
                ORGANIZATION_ID,
                50,
                100L
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void supportsEmptyPages() {

        when(repository.findPage(
                ORGANIZATION_ID,
                50,
                0L
        )).thenReturn(List.of());

        assertTrue(
                service.findPage(
                        ORGANIZATION_ID,
                        50,
                        0L
                ).isEmpty()
        );
    }

    @Test
    void acceptsMaximumPageSize() {

        when(repository.findPage(
                ORGANIZATION_ID,
                OperationalLocationRepository.MAX_PAGE_SIZE,
                0L
        )).thenReturn(List.of());

        assertTrue(
                service.findPage(
                        ORGANIZATION_ID,
                        OperationalLocationRepository.MAX_PAGE_SIZE,
                        0L
                ).isEmpty()
        );

        verify(repository).findPage(
                ORGANIZATION_ID,
                OperationalLocationRepository.MAX_PAGE_SIZE,
                0L
        );
    }

    @Test
    void rejectsInvalidPageSizesBeforeRepositoryAccess() {

        for (int limit : new int[]{
                -1,
                0,
                OperationalLocationRepository.MAX_PAGE_SIZE + 1
        }) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.findPage(
                            ORGANIZATION_ID,
                            limit,
                            0L
                    )
            );
        }

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsNegativePageOffset() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findPage(
                        ORGANIZATION_ID,
                        50,
                        -1L
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingRetrievalIdentifiers() {

        assertAll(
                () -> assertThrows(
                        NullPointerException.class,
                        () -> service.findById(
                                null,
                                LOCATION_ID
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> service.findById(
                                ORGANIZATION_ID,
                                null
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> service.findPage(
                                null,
                                50,
                                0L
                        )
                )
        );

        verifyNoInteractions(repository);
    }

    // ========================================================
    // Fixtures
    // ========================================================

    private OperationalLocation register(
            UUID organizationId,
            String name
    ) {

        return service.register(
                organizationId,
                name,
                LocationType.DISTRIBUTION_CENTER,
                "100 Example Street",
                "Building A",
                "Denver",
                "CO",
                "80201",
                "US",
                COORDINATES
        );
    }

    private OperationalLocation existingLocation() {

        Instant timestamp =
                Instant.parse("2026-12-01T12:00:00Z");

        return new OperationalLocation(
                LOCATION_ID,
                ORGANIZATION_ID,
                null,
                "Denver Distribution Center",
                LocationType.DISTRIBUTION_CENTER,
                "100 Example Street",
                "Building A",
                "Denver",
                "CO",
                "80201",
                "US",
                COORDINATES,
                CoordinateSource.USER_PROVIDED,
                timestamp,
                timestamp
        );
    }
}