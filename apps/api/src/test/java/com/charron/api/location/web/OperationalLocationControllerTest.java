package com.charron.api.location.web;

import com.charron.api.location.application.OperationalLocationService;
import com.charron.api.location.domain.CoordinateSource;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;
import com.charron.api.location.domain.OperationalLocation;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.junit.jupiter.api.Test;

import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperationalLocationControllerTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID SANDBOX_SESSION_ID =
            UUID.randomUUID();

    private static final UUID SYNTHETIC_ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID LOCATION_ID =
            UUID.randomUUID();

    private static final GeographicCoordinates COORDINATES =
            new GeographicCoordinates(
                    39.7392,
                    -104.9903
            );

    private final OperationalLocationService service =
            mock(OperationalLocationService.class);

    private final OperationalAuthorizationService
            authorizationService =
            mock(OperationalAuthorizationService.class);

    private final CharronPrincipal principal =
            mock(CharronPrincipal.class);

    private final OperationalLocationController controller =
            new OperationalLocationController(
                    service,
                    authorizationService
            );

    private final OperationalLocationExceptionHandler exceptionHandler =
            new OperationalLocationExceptionHandler();

    // ========================================================
    // Persistent organization registration
    // ========================================================

    @Test
    void registersPersistentOperationalLocation() {

        authorizePersistent(
                OrganizationPermission.MANAGE_LOCATIONS
        );

        var location = existingLocation(ORGANIZATION_ID);

        stubRegistration(
                ORGANIZATION_ID,
                location
        );

        var result = controller.register(
                ORGANIZATION_ID,
                null,
                principal,
                registration(39.7392, -104.9903)
        );

        verifyRegistration(ORGANIZATION_ID);

        assertEquals(LOCATION_ID, result.id());

        assertEquals(
                "Denver Distribution Center",
                result.name()
        );

        assertEquals(
                LocationType.DISTRIBUTION_CENTER,
                result.locationType()
        );

        assertEquals(39.7392, result.latitude());
        assertEquals(-104.9903, result.longitude());

        assertEquals(
                CoordinateSource.USER_PROVIDED,
                result.coordinateSource()
        );

        assertNull(result.geographicReferenceId());

        verify(authorizationService).requirePermission(
                principal,
                ORGANIZATION_ID,
                null,
                OrganizationPermission.MANAGE_LOCATIONS
        );
    }

    // ========================================================
    // Sandbox organization resolution
    // ========================================================

    @Test
    void registersLocationUsingAuthoritativeSandboxOrganization() {

        authorizeSandbox(
                OrganizationPermission.MANAGE_LOCATIONS
        );

        stubRegistration(
                SYNTHETIC_ORGANIZATION_ID,
                existingLocation(SYNTHETIC_ORGANIZATION_ID)
        );

        var result = controller.register(
                null,
                SANDBOX_SESSION_ID,
                principal,
                registration(39.7392, -104.9903)
        );

        assertEquals(
                LOCATION_ID,
                result.id()
        );

        verifyRegistration(
                SYNTHETIC_ORGANIZATION_ID
        );

        verify(authorizationService).requirePermission(
                principal,
                null,
                SANDBOX_SESSION_ID,
                OrganizationPermission.MANAGE_LOCATIONS
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Individual retrieval
    // ========================================================

    @Test
    void retrievesPersistentLocationWithReadPermission() {

        authorizePersistent(
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        when(service.findById(
                ORGANIZATION_ID,
                LOCATION_ID
        )).thenReturn(existingLocation(ORGANIZATION_ID));

        var result = controller.findById(
                ORGANIZATION_ID,
                null,
                LOCATION_ID,
                principal
        );

        assertEquals(LOCATION_ID, result.id());

        verify(authorizationService).requirePermission(
                principal,
                ORGANIZATION_ID,
                null,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        verify(service).findById(
                ORGANIZATION_ID,
                LOCATION_ID
        );
    }

    @Test
    void retrievesLocationWithinAuthoritativeSandboxOrganization() {

        authorizeSandbox(
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        when(service.findById(
                SYNTHETIC_ORGANIZATION_ID,
                LOCATION_ID
        )).thenReturn(
                existingLocation(SYNTHETIC_ORGANIZATION_ID)
        );

        var result = controller.findById(
                null,
                SANDBOX_SESSION_ID,
                LOCATION_ID,
                principal
        );

        assertEquals(LOCATION_ID, result.id());

        verify(service).findById(
                SYNTHETIC_ORGANIZATION_ID,
                LOCATION_ID
        );

        verify(authorizationService).requirePermission(
                principal,
                null,
                SANDBOX_SESSION_ID,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Paginated retrieval
    // ========================================================

    @Test
    void retrievesRequestedPersistentPage() {

        authorizePersistent(
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        when(service.findPage(
                ORGANIZATION_ID,
                50,
                100L
        )).thenReturn(
                List.of(existingLocation(ORGANIZATION_ID))
        );

        var result = controller.findPage(
                ORGANIZATION_ID,
                null,
                principal,
                50,
                100L
        );

        assertEquals(1, result.size());
        assertEquals(LOCATION_ID, result.getFirst().id());

        verify(authorizationService).requirePermission(
                principal,
                ORGANIZATION_ID,
                null,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        verify(service).findPage(
                ORGANIZATION_ID,
                50,
                100L
        );
    }

    @Test
    void retrievesRequestedSandboxPage() {

        authorizeSandbox(
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        when(service.findPage(
                SYNTHETIC_ORGANIZATION_ID,
                100,
                200L
        )).thenReturn(
                List.of(
                        existingLocation(SYNTHETIC_ORGANIZATION_ID)
                )
        );

        var result = controller.findPage(
                null,
                SANDBOX_SESSION_ID,
                principal,
                100,
                200L
        );

        assertEquals(1, result.size());

        verify(authorizationService).requirePermission(
                principal,
                null,
                SANDBOX_SESSION_ID,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        verify(service).findPage(
                SYNTHETIC_ORGANIZATION_ID,
                100,
                200L
        );

        verifyNoMoreInteractions(service);
    }

    // ========================================================
    // Authorization rejection
    // ========================================================

    @Test
    void rejectsRegistrationWithoutManagementPermission() {

        when(authorizationService.requirePermission(
                principal,
                ORGANIZATION_ID,
                null,
                OrganizationPermission.MANAGE_LOCATIONS
        )).thenThrow(
                new AccessDeniedException("Access denied")
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.register(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        registration(39.7392, -104.9903)
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsIndividualRetrievalWithoutReadPermission() {

        when(authorizationService.requirePermission(
                principal,
                ORGANIZATION_ID,
                null,
                OrganizationPermission.READ_OPERATIONAL_DATA
        )).thenThrow(
                new AccessDeniedException("Access denied")
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findById(
                        ORGANIZATION_ID,
                        null,
                        LOCATION_ID,
                        principal
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsSandboxRetrievalWhenAuthorizationFails() {

        when(authorizationService.requirePermission(
                principal,
                null,
                SANDBOX_SESSION_ID,
                OrganizationPermission.READ_OPERATIONAL_DATA
        )).thenThrow(
                new AccessDeniedException("Access denied")
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findPage(
                        null,
                        SANDBOX_SESSION_ID,
                        principal,
                        50,
                        0L
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Request validation
    // ========================================================

    @Test
    void rejectsMissingRegistrationRequest() {

        authorizePersistent(
                OrganizationPermission.MANAGE_LOCATIONS
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.register(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        null
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsMissingCoordinates() {

        authorizePersistent(
                OrganizationPermission.MANAGE_LOCATIONS
        );

        for (var request : List.of(
                registration(null, -104.9903),
                registration(39.7392, null),
                registration(null, null)
        )) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> controller.register(
                            ORGANIZATION_ID,
                            null,
                            principal,
                            request
                    )
            );
        }

        verifyNoInteractions(service);
    }

    @Test
    void rejectsInvalidCoordinates() {

        authorizePersistent(
                OrganizationPermission.MANAGE_LOCATIONS
        );

        for (var request : List.of(
                registration(91.0, 0.0),
                registration(-91.0, 0.0),
                registration(0.0, 181.0),
                registration(0.0, -181.0),
                registration(Double.NaN, 0.0),
                registration(0.0, Double.POSITIVE_INFINITY)
        )) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> controller.register(
                            ORGANIZATION_ID,
                            null,
                            principal,
                            request
                    )
            );
        }

        verifyNoInteractions(service);
    }

    @Test
    void rejectsMissingLocationType() {

        authorizePersistent(
                OrganizationPermission.MANAGE_LOCATIONS
        );

        var request =
                new OperationalLocationRegistrationRequest(
                        "Location",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "US",
                        39.7392,
                        -104.9903
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.register(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        request
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Error response contracts
    // ========================================================

    @Test
    void reportsInvalidLocationRequest() {

        var problem = exceptionHandler.handleInvalidRequest(
                new IllegalArgumentException(
                        "Latitude and longitude are required"
                )
        );

        assertEquals(400, problem.getStatus());

        assertEquals(
                "INVALID_LOCATION_REQUEST",
                problem.getProperties().get("code")
        );

        assertEquals(
                "Latitude and longitude are required",
                problem.getDetail()
        );
    }

    @Test
    void reportsUnavailableLocationWithoutExposingOwnership() {

        authorizePersistent(
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        when(service.findById(
                ORGANIZATION_ID,
                LOCATION_ID
        )).thenThrow(
                new NoSuchElementException("Location not found")
        );

        assertThrows(
                NoSuchElementException.class,
                () -> controller.findById(
                        ORGANIZATION_ID,
                        null,
                        LOCATION_ID,
                        principal
                )
        );

        var problem = exceptionHandler.handleNotFound();

        assertEquals(404, problem.getStatus());

        assertEquals(
                "LOCATION_NOT_FOUND",
                problem.getProperties().get("code")
        );

        assertEquals(
                "The requested operational location was not found.",
                problem.getDetail()
        );
    }

    // ========================================================
    // Authorization fixtures
    // ========================================================

    private void authorizePersistent(
            OrganizationPermission permission
    ) {

        when(authorizationService.requirePermission(
                principal,
                ORGANIZATION_ID,
                null,
                permission
        )).thenReturn(ORGANIZATION_ID);
    }

    private void authorizeSandbox(
            OrganizationPermission permission
    ) {

        when(authorizationService.requirePermission(
                principal,
                null,
                SANDBOX_SESSION_ID,
                permission
        )).thenReturn(SYNTHETIC_ORGANIZATION_ID);
    }

    // ========================================================
    // Registration fixtures
    // ========================================================

    private OperationalLocationRegistrationRequest registration(
            Double latitude,
            Double longitude
    ) {

        return new OperationalLocationRegistrationRequest(
                "Denver Distribution Center",
                LocationType.DISTRIBUTION_CENTER,
                "100 Example Street",
                "Building A",
                "Denver",
                "CO",
                "80201",
                "US",
                latitude,
                longitude
        );
    }

    private void stubRegistration(
            UUID organizationId,
            OperationalLocation location
    ) {

        when(service.register(
                organizationId,
                "Denver Distribution Center",
                LocationType.DISTRIBUTION_CENTER,
                "100 Example Street",
                "Building A",
                "Denver",
                "CO",
                "80201",
                "US",
                COORDINATES
        )).thenReturn(location);
    }

    private void verifyRegistration(UUID organizationId) {

        verify(service).register(
                organizationId,
                "Denver Distribution Center",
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

    private OperationalLocation existingLocation(
            UUID organizationId
    ) {

        Instant timestamp =
                Instant.parse("2026-12-01T12:00:00Z");

        return new OperationalLocation(
                LOCATION_ID,
                organizationId,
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