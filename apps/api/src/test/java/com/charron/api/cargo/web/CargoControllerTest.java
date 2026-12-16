package com.charron.api.cargo.web;

import com.charron.api.cargo.application.CargoRepository;
import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import org.mockito.ArgumentCaptor;
import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.sandbox.domain.SandboxAuthorizationContext;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CargoControllerTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID MEMBERSHIP_ID =
            UUID.randomUUID();

    private static final UUID SANDBOX_SESSION_ID =
            UUID.randomUUID();

    private static final UUID AUTHENTICATION_BINDING =
            UUID.randomUUID();

    private static final UUID SYNTHETIC_USER_ID =
            UUID.randomUUID();

    private static final UUID SYNTHETIC_ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID SYNTHETIC_MEMBERSHIP_ID =
            UUID.randomUUID();

    private final CargoRepository repository =
            mock(CargoRepository.class);

    private final OperationalAuthorizationService authorizationService =
            new OperationalAuthorizationService();

    private final CharronPrincipal principal =
            mock(CharronPrincipal.class);

    private final CargoController controller =
            new CargoController(
                    repository,
                    authorizationService
            );

    @BeforeEach
    void setUp() {

        when(principal.getUserId())
                .thenReturn(USER_ID);

        establishOrganization(
                Set.of(
                        OrganizationPermission.MANAGE_CARGO,
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    // ========================================================
    // Persistent organization operations
    // ========================================================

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
                null,
                principal,
                request
        );

        assertNotNull(response.id());
        assertEquals("Generator", response.name());
        assertEquals(150000L, response.weightGrams());
        assertEquals(1200L, response.lengthMm());
        assertEquals(800L, response.widthMm());
        assertEquals(1000L, response.heightMm());

        assertEquals(
                CargoPackagingType.UNKNOWN,
                response.packagingType()
        );

        assertNull(response.packagingEnclosed());
        assertNull(response.packagingPalletized());
        assertNull(response.stackable());
        assertNull(response.maxSupportedWeightGrams());
        assertNull(response.floorPlacementRequired());

        assertEquals(
                CargoOrientationPolicy.UNKNOWN,
                response.orientationPolicy()
        );

        verify(repository).insert(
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
                null,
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
                        null,
                        principal,
                        request
                )
        );

        assertEquals(
                400,
                exception.getStatusCode().value()
        );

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
                        null,
                        principal,
                        request
                )
        );

        assertEquals(
                400,
                exception.getStatusCode().value()
        );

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
                        null,
                        principal
                );

        assertEquals(1, response.size());

        assertEquals(
                cargo.getId(),
                response.getFirst().id()
        );

        verify(repository).findAll(ORGANIZATION_ID);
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
                null,
                cargo.getId(),
                principal
        );

        assertEquals(cargo.getId(), response.id());

        verify(repository).findById(
                ORGANIZATION_ID,
                cargo.getId()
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
                        null,
                        unknownId,
                        principal
                )
        );

        assertEquals(
                404,
                exception.getStatusCode().value()
        );
    }

    // ========================================================
    // Persistent authorization enforcement
    // ========================================================

    @Test
    void deniesRegistrationWithoutWritePermission() {

        establishOrganization(
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.register(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        registrationRequest()
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void deniesListingAnotherOrganizationWithoutPermission() {

        UUID otherOrganizationId = UUID.randomUUID();

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findAll(
                        otherOrganizationId,
                        null,
                        principal
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void deniesRetrievalWithoutReadPermission() {

        establishOrganization(Set.of());

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findById(
                        ORGANIZATION_ID,
                        null,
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
                        null,
                        null
                )
        );

        verifyNoInteractions(repository);
    }

    // ========================================================
    // Sandbox operational routing
    // ========================================================

    @Test
    void registersCargoUsingSyntheticOrganization() {

        establishSandbox(
                Set.of(
                        OrganizationPermission.MANAGE_CARGO
                )
        );

        CargoResponse response = controller.register(
                null,
                SANDBOX_SESSION_ID,
                principal,
                registrationRequest()
        );

        assertNotNull(response.id());

        assertEquals(
                "Test Cargo",
                response.name()
        );

        verify(repository).insert(
                eq(SYNTHETIC_ORGANIZATION_ID),
                any(Cargo.class)
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void listsCargoUsingSyntheticOrganization() {

        establishSandbox(
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );

        Cargo cargo = createCargo();

        when(repository.findAll(
                SYNTHETIC_ORGANIZATION_ID
        )).thenReturn(List.of(cargo));

        var response = controller.findAll(
                null,
                SANDBOX_SESSION_ID,
                principal
        );

        assertEquals(1, response.size());

        assertEquals(
                cargo.getId(),
                response.getFirst().id()
        );

        verify(repository).findAll(
                SYNTHETIC_ORGANIZATION_ID
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void retrievesCargoUsingSyntheticOrganization() {

        establishSandbox(
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );

        Cargo cargo = createCargo();

        when(repository.findById(
                SYNTHETIC_ORGANIZATION_ID,
                cargo.getId()
        )).thenReturn(Optional.of(cargo));

        CargoResponse response = controller.findById(
                null,
                SANDBOX_SESSION_ID,
                cargo.getId(),
                principal
        );

        assertEquals(
                cargo.getId(),
                response.id()
        );

        verify(repository).findById(
                SYNTHETIC_ORGANIZATION_ID,
                cargo.getId()
        );

        verifyNoMoreInteractions(repository);
    }

    @Test
    void deniesSandboxAccessUsingForeignSessionIdentifier() {

        establishSandbox(
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findAll(
                        null,
                        UUID.randomUUID(),
                        principal
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void deniesSandboxRegistrationWithoutWritePermission() {

        establishSandbox(
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.register(
                        null,
                        SANDBOX_SESSION_ID,
                        principal,
                        registrationRequest()
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void deniesOrganizationRouteUsingSandboxContext() {

        establishSandbox(
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findAll(
                        SYNTHETIC_ORGANIZATION_ID,
                        null,
                        principal
                )
        );

        verifyNoInteractions(repository);
    }

    // ========================================================
    // Test context helpers
    // ========================================================

    private void establishOrganization(
            Set<OrganizationPermission> permissions
    ) {

        TenantContextHolder.clear();

        TenantContextHolder.establish(
                new TenantContext(
                        USER_ID,
                        ORGANIZATION_ID,
                        MEMBERSHIP_ID,
                        OrganizationRole.OPERATOR,
                        permissions,
                        ExecutionMode.ORGANIZATION
                )
        );
    }

    private void establishSandbox(
            Set<OrganizationPermission> permissions
    ) {

        TenantContextHolder.clear();

        TenantContext context =
                new TenantContext(
                        SYNTHETIC_USER_ID,
                        SYNTHETIC_ORGANIZATION_ID,
                        SYNTHETIC_MEMBERSHIP_ID,
                        OrganizationRole.OPERATOR,
                        permissions,
                        ExecutionMode.SANDBOX
                );

        SandboxAuthorizationContext authorization =
                new SandboxAuthorizationContext(
                        new AuthenticationSessionIdentity(
                                USER_ID,
                                AUTHENTICATION_BINDING
                        ),
                        SANDBOX_SESSION_ID,
                        SYNTHETIC_USER_ID,
                        SYNTHETIC_ORGANIZATION_ID,
                        SYNTHETIC_MEMBERSHIP_ID
                );

        TenantContextHolder.establish(
                context,
                authorization
        );
    }

    @Test
    void registersCargoWithExplicitHandlingCharacteristics() {

        var request = new CargoRegistrationRequest(
                "Crated Generator",
                "GEN-002",
                null,
                350000L,
                1200L,
                800L,
                1100L,
                CargoPackagingType.CRATED,
                true,
                true,
                false,
                0L,
                true,
                CargoOrientationPolicy.FIXED_UPRIGHT
        );

        CargoResponse response = controller.register(
                ORGANIZATION_ID,
                null,
                principal,
                request
        );

        assertEquals(
                CargoPackagingType.CRATED,
                response.packagingType()
        );

        assertEquals(Boolean.TRUE, response.packagingEnclosed());
        assertEquals(Boolean.TRUE, response.packagingPalletized());
        assertEquals(Boolean.FALSE, response.stackable());
        assertEquals(0L, response.maxSupportedWeightGrams());
        assertEquals(Boolean.TRUE, response.floorPlacementRequired());

        assertEquals(
                CargoOrientationPolicy.FIXED_UPRIGHT,
                response.orientationPolicy()
        );

        var captor = ArgumentCaptor.forClass(Cargo.class);

        verify(repository).insert(
                eq(ORGANIZATION_ID),
                captor.capture()
        );

        Cargo stored = captor.getValue();

        assertEquals(
                CargoPackagingType.CRATED,
                stored.getPackaging().type()
        );

        assertFalse(
                stored.getHandlingConstraints()
                        .permitsSupportingCargo()
        );

        assertFalse(
                stored.getHandlingConstraints()
                        .permitsElevatedPlacement()
        );
    }

    @Test
    void rejectsContradictoryStackingCharacteristics() {

        var request = new CargoRegistrationRequest(
                "Invalid Stackable Cargo",
                null,
                null,
                25000L,
                600L,
                400L,
                500L,
                CargoPackagingType.CARTON,
                true,
                false,
                false,
                100000L,
                false,
                CargoOrientationPolicy.ROTATABLE_UPRIGHT
        );

        var exception = assertThrows(
                ResponseStatusException.class,
                () -> controller.register(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        request
                )
        );

        assertEquals(
                400,
                exception.getStatusCode().value()
        );

        verifyNoInteractions(repository);
    }

    private Cargo createCargo() {

        return new Cargo(
                UUID.randomUUID(),
                "Test Cargo",
                null,
                null
        );
    }

    private CargoRegistrationRequest registrationRequest() {

        return new CargoRegistrationRequest(
                "Test Cargo",
                null,
                null,
                null,
                null,
                null,
                null
        );
    }
}