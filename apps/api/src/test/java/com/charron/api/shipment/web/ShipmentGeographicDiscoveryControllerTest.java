package com.charron.api.shipment.web;

import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import com.charron.api.shipment.application.ShipmentGeographicDiscoveryLimitException;
import com.charron.api.shipment.application.ShipmentGeographicDiscoveryService;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.charron.api.shipment.domain.ShipmentGeographicSequence.Pattern.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShipmentGeographicDiscoveryControllerTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID MEMBERSHIP_ID =
            UUID.randomUUID();

    private static final UUID SHIPMENT_ID =
            UUID.randomUUID();

    private static final Instant START =
            Instant.parse("2027-01-05T08:00:00Z");

    private static final Instant END =
            Instant.parse("2027-01-05T17:00:00Z");

    private ShipmentGeographicDiscoveryService service;

    private ShipmentGeographicDiscoveryController controller;

    private CharronPrincipal principal;

    @BeforeEach
    void setUp() {

        service = mock(
                ShipmentGeographicDiscoveryService.class
        );

        principal = mock(CharronPrincipal.class);

        when(principal.getUserId())
                .thenReturn(USER_ID);

        controller =
                new ShipmentGeographicDiscoveryController(

                        service,

                        new OperationalAuthorizationService()
                );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    @ParameterizedTest
    @EnumSource(OrganizationRole.class)
    void permitsAllOrganizationReadRoles(
            OrganizationRole role
    ) {

        establishContext(role);

        when(
                service.discover(
                        ORGANIZATION_ID,
                        SHIPMENT_ID,
                        START,
                        END
                )
        ).thenReturn(discoveryResult());

        ShipmentGeographicDiscoveryResponse response =
                controller.discover(

                        ORGANIZATION_ID,

                        null,

                        SHIPMENT_ID,

                        principal,

                        START,

                        END,

                        CONSOLIDATED,

                        25,

                        0
                );

        assertEquals(
                SHIPMENT_ID,
                response.referenceShipment().shipmentId()
        );

        assertEquals(
                CONSOLIDATED,
                response.pattern()
        );

        assertEquals(
                0,
                response.totalCandidates()
        );

        verify(service).discover(
                ORGANIZATION_ID,
                SHIPMENT_ID,
                START,
                END
        );
    }

    @Test
    void rejectsCrossOrganizationDiscovery() {

        establishContext(OrganizationRole.OWNER);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.discover(

                        UUID.randomUUID(),

                        null,

                        SHIPMENT_ID,

                        principal,

                        START,

                        END,

                        CONSOLIDATED,

                        25,

                        0
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsUnauthenticatedDiscovery() {

        establishContext(OrganizationRole.OWNER);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.discover(

                        ORGANIZATION_ID,

                        null,

                        SHIPMENT_ID,

                        null,

                        START,

                        END,

                        CONSOLIDATED,

                        25,

                        0
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsInvalidPaginationBeforeDiscovery() {

        establishContext(OrganizationRole.OWNER);

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.discover(

                        ORGANIZATION_ID,

                        null,

                        SHIPMENT_ID,

                        principal,

                        START,

                        END,

                        SEQUENTIAL,

                        101,

                        0
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void mapsMissingReferenceToNotFound() {

        ShipmentGeographicDiscoveryExceptionHandler handler =
                new ShipmentGeographicDiscoveryExceptionHandler();

        ProblemDetail problem =
                handler.handleReferenceNotFound();

        assertEquals(404, problem.getStatus());

        assertEquals(
                "GEOGRAPHIC_DISCOVERY_REFERENCE_NOT_FOUND",
                problem.getProperties().get("code")
        );
    }

    @Test
    void exposesPopulationLimitAndNarrowerWindowRequirement() {

        ShipmentGeographicDiscoveryExceptionHandler handler =
                new ShipmentGeographicDiscoveryExceptionHandler();

        ProblemDetail problem =
                handler.handlePopulationLimit(
                        new ShipmentGeographicDiscoveryLimitException(
                                10_000
                        )
                );

        assertEquals(400, problem.getStatus());

        assertEquals(
                "GEOGRAPHIC_DISCOVERY_POPULATION_LIMIT_EXCEEDED",
                problem.getProperties().get("code")
        );

        assertEquals(
                10_000,
                problem.getProperties().get("maximumCandidates")
        );

        assertEquals(
                Boolean.TRUE,
                problem.getProperties().get(
                        "narrowerWindowRequired"
                )
        );
    }

    private void establishContext(
            OrganizationRole role
    ) {

        TenantContextHolder.establish(
                new TenantContext(

                        USER_ID,

                        ORGANIZATION_ID,

                        MEMBERSHIP_ID,

                        role,

                        OrganizationAuthorizationService
                                .permissionsForRole(role)
                )
        );
    }

    private ShipmentGeographicDiscoveryResult discoveryResult() {

        PendingShipmentGeographicSnapshot reference =
                new PendingShipmentGeographicSnapshot(

                        ORGANIZATION_ID,

                        SHIPMENT_ID,

                        "REFERENCE-SHIPMENT",

                        0L,

                        new PendingShipmentGeographicSnapshot.Endpoint(

                                UUID.randomUUID(),

                                new GeographicCoordinates(
                                        39.75,
                                        -104.95
                                ),

                                START
                        ),

                        new PendingShipmentGeographicSnapshot.Endpoint(

                                UUID.randomUUID(),

                                new GeographicCoordinates(
                                        40.25,
                                        -105.50
                                ),

                                START
                        ),

                        START,

                        START,

                        END
                );

        return new ShipmentGeographicDiscoveryResult(

                reference,

                GeographicCompatibilityPolicySnapshot
                        .unconfigured(ORGANIZATION_ID),

                START,

                END,

                List.of()
        );
    }
}