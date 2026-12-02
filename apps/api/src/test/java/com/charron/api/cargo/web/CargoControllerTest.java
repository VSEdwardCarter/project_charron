package com.charron.api.cargo.web;

import com.charron.api.cargo.application.CargoRepository;
import com.charron.api.cargo.domain.Cargo;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationPermission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CargoControllerTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private final CargoRepository repository =
            mock(CargoRepository.class);

    private final OrganizationAuthorizationService authorizationService =
            mock(OrganizationAuthorizationService.class);

    private final CharronPrincipal principal =
            mock(CharronPrincipal.class);

    private final CargoController controller =
            new CargoController(
                    repository,
                    authorizationService
            );

    @BeforeEach
    void setUp() {
        when(principal.getUserId()).thenReturn(USER_ID);
    }

    @Test
    void registersCargoWithCompleteMeasurements() {

        var request = new CargoRegistrationRequest(
                "Generator",
                "GEN-001",
                "Portable generator",
                150000L,
                1200L,
                800L,
                1000L
        );

        CargoResponse response = controller.register(
                ORGANIZATION_ID,
                principal,
                request
        );

        assertNotNull(response.id());
        assertEquals("Generator", response.name());
        assertEquals(150000L, response.weightGrams());
        assertEquals(1200L, response.lengthMm());
        assertEquals(800L, response.widthMm());
        assertEquals(1000L, response.heightMm());

        var ordered = inOrder(
                authorizationService,
                repository
        );

        ordered.verify(authorizationService)
                .requirePermission(
                        USER_ID,
                        ORGANIZATION_ID,
                        OrganizationPermission.MANAGE_CARGO
                );

        ordered.verify(repository)
                .insert(
                        eq(ORGANIZATION_ID),
                        any(Cargo.class)
                );
    }

    @Test
    void registersCargoWithoutMeasurements() {

        var request = new CargoRegistrationRequest(
                "Unmeasured Cargo",
                null,
                null,
                null,
                null,
                null,
                null
        );

        CargoResponse response = controller.register(
                ORGANIZATION_ID,
                principal,
                request
        );

        assertNull(response.weightGrams());
        assertNull(response.lengthMm());
        assertNull(response.widthMm());
        assertNull(response.heightMm());

        verify(repository).insert(
                eq(ORGANIZATION_ID),
                any(Cargo.class)
        );
    }

    @Test
    void rejectsPartialDimensions() {

        var request = new CargoRegistrationRequest(
                "Invalid Cargo",
                null,
                null,
                null,
                1200L,
                null,
                1000L
        );

        var exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.register(
                        ORGANIZATION_ID,
                        principal,
                        request
                )
        );

        assertEquals(400, exception.getStatusCode().value());

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsZeroWeight() {

        var request = new CargoRegistrationRequest(
                "Invalid Weight",
                null,
                null,
                0L,
                null,
                null,
                null
        );

        var exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.register(
                        ORGANIZATION_ID,
                        principal,
                        request
                )
        );

        assertEquals(400, exception.getStatusCode().value());

        verifyNoInteractions(repository);
    }

    @Test
    void listsRegisteredCargo() {

        Cargo cargo = createCargo();

        when(repository.findAll(ORGANIZATION_ID))
                .thenReturn(List.of(cargo));

        List<CargoResponse> response =
                controller.findAll(
                        ORGANIZATION_ID,
                        principal
                );

        assertEquals(1, response.size());
        assertEquals(cargo.getId(), response.getFirst().id());

        verify(authorizationService).requirePermission(
                USER_ID,
                ORGANIZATION_ID,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );
    }

    @Test
    void returnsCargoById() {

        Cargo cargo = createCargo();

        when(repository.findById(
                ORGANIZATION_ID,
                cargo.getId()
        )).thenReturn(Optional.of(cargo));

        CargoResponse response = controller.findById(
                ORGANIZATION_ID,
                cargo.getId(),
                principal
        );

        assertEquals(cargo.getId(), response.id());

        verify(authorizationService).requirePermission(
                USER_ID,
                ORGANIZATION_ID,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );
    }

    @Test
    void returnsNotFoundForUnknownCargo() {

        UUID unknownId = UUID.randomUUID();

        when(repository.findById(
                ORGANIZATION_ID,
                unknownId
        )).thenReturn(Optional.empty());

        var exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.findById(
                        ORGANIZATION_ID,
                        unknownId,
                        principal
                )
        );

        assertEquals(404, exception.getStatusCode().value());
    }

    @Test
    void deniesRegistrationWithoutWritePermission() {

        denyPermission(
                ORGANIZATION_ID,
                OrganizationPermission.MANAGE_CARGO
        );

        var request = new CargoRegistrationRequest(
                "Unauthorized Cargo",
                null,
                null,
                null,
                null,
                null,
                null
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.register(
                        ORGANIZATION_ID,
                        principal,
                        request
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void deniesListingAnotherOrganizationWithoutPermission() {

        UUID otherOrganizationId = UUID.randomUUID();

        denyPermission(
                otherOrganizationId,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findAll(
                        otherOrganizationId,
                        principal
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void deniesRetrievalWithoutReadPermission() {

        denyPermission(
                ORGANIZATION_ID,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findById(
                        ORGANIZATION_ID,
                        UUID.randomUUID(),
                        principal
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void deniesUnauthenticatedAccess() {

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findAll(
                        ORGANIZATION_ID,
                        null
                )
        );

        verifyNoInteractions(
                repository,
                authorizationService
        );
    }

    private Cargo createCargo() {

        return new Cargo(
                UUID.randomUUID(),
                "Test Cargo",
                null,
                null
        );
    }

    private void denyPermission(
            UUID organizationId,
            OrganizationPermission permission
    ) {

        doThrow(
                new AccessDeniedException(
                        "Organization access denied"
                )
        ).when(authorizationService)
                .requirePermission(
                        USER_ID,
                        organizationId,
                        permission
                );
    }
}