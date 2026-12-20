package com.charron.api.planning.web;

import com.charron.api.common.measurement.Weight;

import com.charron.api.planning.application
        .TransportationRoadRoutingAssessmentService;

import com.charron.api.security.authentication.domain.CharronPrincipal;

import com.charron.api.security.organization.domain
        .OrganizationPermission;

import com.charron.api.security.tenant.application
        .OperationalAuthorizationService;

import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransportationRoadRoutingAssessmentControllerTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID SESSION =
            UUID.randomUUID();

    private static final UUID SHIPMENT =
            UUID.randomUUID();

    private static final UUID CANDIDATE =
            UUID.randomUUID();

    private static final UUID EQUIPMENT =
            UUID.randomUUID();

    private static final UUID CARGO_SPACE =
            UUID.randomUUID();

    private static final Instant START =
            Instant.parse("2026-12-19T15:00:00Z");

    private static final ShipmentGeographicSequence SEQUENCE =

            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private TransportationRoadRoutingAssessmentService service;

    private OperationalAuthorizationService authorizationService;

    private CharronPrincipal principal;

    private TransportationRoadRoutingAssessmentController controller;

    @BeforeEach
    void setUp() {

        service = mock(
                TransportationRoadRoutingAssessmentService.class
        );

        authorizationService = mock(
                OperationalAuthorizationService.class
        );

        principal = mock(CharronPrincipal.class);

        controller = new TransportationRoadRoutingAssessmentController(

                service,

                authorizationService
        );
    }

    // ========================================================
    // Organization authorization
    // ========================================================

    @Test
    void organizationRequestUsesAuthorizedOrganization() {

        var request = request();

        var applicationRequest =
                request.toApplicationRequest(SHIPMENT);

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(ORGANIZATION);

        when(service.assess(

                ORGANIZATION,

                applicationRequest

        )).thenThrow(

                new TransportationRoadRoutingAssessmentService
                        .RoutingUnavailableException()
        );

        assertThrows(

                TransportationRoadRoutingAssessmentService
                        .RoutingUnavailableException.class,

                () -> controller.assess(

                        ORGANIZATION,

                        null,

                        SHIPMENT,

                        principal,

                        request
                )
        );

        var invocationOrder = inOrder(

                authorizationService,

                service
        );

        invocationOrder.verify(authorizationService)
                .requirePermission(

                        principal,

                        ORGANIZATION,

                        null,

                        OrganizationPermission.READ_OPERATIONAL_DATA
                );

        invocationOrder.verify(service).assess(

                ORGANIZATION,

                applicationRequest
        );
    }

    // ========================================================
    // Sandbox authorization
    // ========================================================

    @Test
    void sandboxRequestUsesResolvedOrganization() {

        var request = request();

        when(authorizationService.requirePermission(

                principal,

                null,

                SESSION,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(ORGANIZATION);

        when(service.assess(

                ORGANIZATION,

                request.toApplicationRequest(SHIPMENT)

        )).thenThrow(

                new TransportationRoadRoutingAssessmentService
                        .RoutingUnavailableException()
        );

        assertThrows(

                TransportationRoadRoutingAssessmentService
                        .RoutingUnavailableException.class,

                () -> controller.assess(

                        null,

                        SESSION,

                        SHIPMENT,

                        principal,

                        request
                )
        );

        verify(service).assess(

                ORGANIZATION,

                request.toApplicationRequest(SHIPMENT)
        );
    }

    @Test
    void unauthorizedRequestDoesNotReachRoutingService() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenThrow(

                new AccessDeniedException("Access denied")
        );

        assertThrows(

                AccessDeniedException.class,

                () -> controller.assess(

                        ORGANIZATION,

                        null,

                        SHIPMENT,

                        principal,

                        request()
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Request mapping
    // ========================================================

    @Test
    void preservesSelectedEquipmentAndShipmentRevisions() {

        var mapped = request().toApplicationRequest(
                SHIPMENT
        );

        var equipmentRequest =
                mapped.equipmentRequest();

        assertEquals(

                SHIPMENT,

                equipmentRequest.referenceShipmentId()
        );

        assertEquals(

                CANDIDATE,

                equipmentRequest.candidateShipmentId()
        );

        assertEquals(

                2L,

                equipmentRequest.expectedReferenceDemandRevision()
        );

        assertEquals(

                3L,

                equipmentRequest.expectedCandidateDemandRevision()
        );

        assertEquals(

                EQUIPMENT,

                equipmentRequest.equipmentId()
        );

        assertEquals(

                CARGO_SPACE,

                equipmentRequest.cargoSpaceId()
        );

        assertEquals(

                SEQUENCE,

                equipmentRequest.sequence()
        );

        assertEquals(

                START,

                equipmentRequest.initialArrivalAt()
        );

        assertEquals(

                new Weight(15_000_000L),

                mapped.baselineProfile()
                        .grossOperatingWeight()
        );
    }

    @Test
    void preservesUnknownVehicleCharacteristics() {

        var profile =
                new TransportationRoadRoutingAssessmentRequest
                        .BaselineProfile(

                        null,

                        18_000L,

                        2_500L,

                        4_000L,

                        null
                );

        var mapped = profile.toDomain();

        assertNull(mapped.grossOperatingWeight());

        assertNull(mapped.axleCount());

        assertFalse(mapped.hasCompleteCharacteristics());
    }

    @Test
    void rejectsMissingBaselineProfile() {

        var request =
                new TransportationRoadRoutingAssessmentRequest(

                        2L,

                        CANDIDATE,

                        3L,

                        SEQUENCE,

                        START,

                        EQUIPMENT,

                        CARGO_SPACE,

                        null
                );

        assertThrows(

                IllegalArgumentException.class,

                () -> request.toApplicationRequest(
                        SHIPMENT
                )
        );
    }

    @Test
    void rejectsMissingShipmentDemandRevision() {

        var request =
                new TransportationRoadRoutingAssessmentRequest(

                        null,

                        CANDIDATE,

                        3L,

                        SEQUENCE,

                        START,

                        EQUIPMENT,

                        CARGO_SPACE,

                        request().baselineProfile()
                );

        assertThrows(

                IllegalArgumentException.class,

                () -> request.toApplicationRequest(
                        SHIPMENT
                )
        );
    }

    @Test
    void rejectsNegativeOperatingWeight() {

        var profile =
                new TransportationRoadRoutingAssessmentRequest
                        .BaselineProfile(

                        -1L,

                        18_000L,

                        2_500L,

                        4_000L,

                        5
                );

        assertThrows(

                IllegalArgumentException.class,

                profile::toDomain
        );
    }

    // ========================================================
    // Request fixture
    // ========================================================

    private static TransportationRoadRoutingAssessmentRequest
    request() {

        return new TransportationRoadRoutingAssessmentRequest(

                2L,

                CANDIDATE,

                3L,

                SEQUENCE,

                START,

                EQUIPMENT,

                CARGO_SPACE,

                new TransportationRoadRoutingAssessmentRequest
                        .BaselineProfile(

                        15_000_000L,

                        18_000L,

                        2_500L,

                        4_000L,

                        5
                )
        );
    }
}