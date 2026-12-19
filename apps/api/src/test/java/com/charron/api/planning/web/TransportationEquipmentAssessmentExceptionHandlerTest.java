package com.charron.api.planning.web;

import com.charron.api.planning.application
        .TransportationEquipmentAssessmentService;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransportationEquipmentAssessmentControllerTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID SANDBOX_SESSION =
            UUID.randomUUID();

    private static final UUID SYNTHETIC_ORGANIZATION =
            UUID.randomUUID();

    private static final UUID REFERENCE_SHIPMENT =
            UUID.randomUUID();

    private static final UUID CANDIDATE_SHIPMENT =
            UUID.randomUUID();

    private static final UUID EQUIPMENT =
            UUID.randomUUID();

    private static final UUID CARGO_SPACE =
            UUID.randomUUID();

    private static final long REFERENCE_REVISION = 2L;

    private static final long CANDIDATE_REVISION = 3L;

    private static final Instant INITIAL_ARRIVAL =
            Instant.parse("2027-01-10T08:00:00Z");

    private static final ShipmentGeographicSequence SEQUENCE =
            ShipmentGeographicSequence
                    .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY;

    private TransportationEquipmentAssessmentService service;

    private OperationalAuthorizationService authorizationService;

    private CharronPrincipal principal;

    private TransportationEquipmentAssessmentController controller;

    private TransportationEquipmentAssessmentExceptionHandler
            exceptionHandler;

    @BeforeEach
    void setUp() {

        service = mock(
                TransportationEquipmentAssessmentService.class
        );

        authorizationService = mock(
                OperationalAuthorizationService.class
        );

        principal = mock(
                CharronPrincipal.class
        );

        controller =
                new TransportationEquipmentAssessmentController(

                        service,

                        authorizationService
                );

        exceptionHandler =
                new TransportationEquipmentAssessmentExceptionHandler();
    }

    // ========================================================
    // Persistent and sandbox authorization
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void delegatesUsingAuthorizedOperationalOrganization(

            boolean sandbox

    ) {

        UUID requestedOrganization = sandbox

                ? null

                : ORGANIZATION;

        UUID requestedSession = sandbox

                ? SANDBOX_SESSION

                : null;

        UUID authorizedOrganization = sandbox

                ? SYNTHETIC_ORGANIZATION

                : ORGANIZATION;

        when(authorizationService.requirePermission(

                principal,

                requestedOrganization,

                requestedSession,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(authorizedOrganization);

        var expectedRequest = expectedRequest();

        var failure =
                new NoSuchElementException(
                        "Selected resource unavailable"
                );

        when(service.assess(

                authorizedOrganization,

                expectedRequest

        )).thenThrow(failure);

        assertSame(

                failure,

                assertThrows(

                        NoSuchElementException.class,

                        () -> invoke(

                                requestedOrganization,

                                requestedSession,

                                REFERENCE_REVISION,

                                CANDIDATE_SHIPMENT,

                                CANDIDATE_REVISION
                        )
                )
        );

        var order = inOrder(
                authorizationService,
                service
        );

        order.verify(authorizationService)
                .requirePermission(

                        principal,

                        requestedOrganization,

                        requestedSession,

                        OrganizationPermission.READ_OPERATIONAL_DATA
                );

        order.verify(service)
                .assess(

                        authorizedOrganization,

                        expectedRequest
                );

        verifyNoMoreInteractions(
                authorizationService,
                service
        );
    }

    // ========================================================
    // Access denial prevents application execution
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deniesUnauthorizedOperationalAccess(

            boolean sandbox

    ) {

        UUID requestedOrganization = sandbox

                ? null

                : ORGANIZATION;

        UUID requestedSession = sandbox

                ? SANDBOX_SESSION

                : null;

        when(authorizationService.requirePermission(

                principal,

                requestedOrganization,

                requestedSession,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenThrow(

                new AccessDeniedException(
                        "Operational access denied"
                )
        );

        assertThrows(

                AccessDeniedException.class,

                () -> invoke(

                        requestedOrganization,

                        requestedSession,

                        REFERENCE_REVISION,

                        CANDIDATE_SHIPMENT,

                        CANDIDATE_REVISION
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Invalid demand revisions
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsNegativeDemandRevisions(

            boolean invalidReferenceRevision

    ) {

        authorizePersistentOrganization();

        long referenceRevision =
                invalidReferenceRevision
                        ? -1L
                        : REFERENCE_REVISION;

        long candidateRevision =
                invalidReferenceRevision
                        ? CANDIDATE_REVISION
                        : -1L;

        assertThrows(

                IllegalArgumentException.class,

                () -> invoke(

                        ORGANIZATION,

                        null,

                        referenceRevision,

                        CANDIDATE_SHIPMENT,

                        candidateRevision
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Distinct shipment requirement
    // ========================================================

    @Test
    void rejectsAssessmentOfShipmentAgainstItself() {

        authorizePersistentOrganization();

        assertThrows(

                IllegalArgumentException.class,

                () -> invoke(

                        ORGANIZATION,

                        null,

                        REFERENCE_REVISION,

                        REFERENCE_SHIPMENT,

                        REFERENCE_REVISION
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Stale shipment demand
    // ========================================================

    @Test
    void propagatesShipmentRevisionConflict() {

        authorizePersistentOrganization();

        var conflict =
                new OptimisticLockingFailureException(

                        "Shipment demand changed"
                );

        when(service.assess(

                ORGANIZATION,

                expectedRequest()

        )).thenThrow(conflict);

        assertSame(

                conflict,

                assertThrows(

                        OptimisticLockingFailureException.class,

                        () -> invoke(

                                ORGANIZATION,

                                null,

                                REFERENCE_REVISION,

                                CANDIDATE_SHIPMENT,

                                CANDIDATE_REVISION
                        )
                )
        );

        verify(service).assess(

                ORGANIZATION,

                expectedRequest()
        );
    }

    // ========================================================
    // Invalid request problem contract
    // ========================================================

    @Test
    void invalidRequestProducesGenericBadRequestProblem() {

        var problem =
                exceptionHandler.handleInvalidRequest(

                        new IllegalArgumentException(
                                "Internal validation detail"
                        )
                );

        assertAll(

                () -> assertEquals(

                        HttpStatus.BAD_REQUEST.value(),

                        problem.getStatus()
                ),

                () -> assertEquals(

                        "INVALID_TRANSPORTATION_EQUIPMENT_ASSESSMENT_REQUEST",

                        problem.getProperties().get("code")
                ),

                () -> assertFalse(

                        problem.getDetail()
                                .contains("Internal validation detail")
                )
        );
    }

    // ========================================================
    // Missing resource problem contract
    // ========================================================

    @Test
    void unavailableResourcesProduceNotFoundProblem() {

        var problem =
                exceptionHandler.handleResourceNotFound();

        assertAll(

                () -> assertEquals(

                        HttpStatus.NOT_FOUND.value(),

                        problem.getStatus()
                ),

                () -> assertEquals(

                        "TRANSPORTATION_EQUIPMENT_ASSESSMENT_RESOURCE_NOT_FOUND",

                        problem.getProperties().get("code")
                ),

                () -> assertFalse(

                        problem.getDetail()
                                .contains(ORGANIZATION.toString())
                ),

                () -> assertFalse(

                        problem.getDetail()
                                .contains(EQUIPMENT.toString())
                )
        );
    }

    // ========================================================
    // Revision conflict problem contract
    // ========================================================

    @Test
    void shipmentRevisionConflictRequiresRefresh() {

        var problem =
                exceptionHandler.handleDemandRevisionChanged();

        assertAll(

                () -> assertEquals(

                        HttpStatus.CONFLICT.value(),

                        problem.getStatus()
                ),

                () -> assertEquals(

                        "TRANSPORTATION_SHIPMENT_DEMAND_REVISION_CHANGED",

                        problem.getProperties().get("code")
                ),

                () -> assertEquals(

                        true,

                        problem.getProperties()
                                .get("refreshRequired")
                )
        );
    }

    // ========================================================
    // Test helpers
    // ========================================================

    private void authorizePersistentOrganization() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(ORGANIZATION);
    }

    private TransportationEquipmentAssessmentService.Request
    expectedRequest() {

        return new TransportationEquipmentAssessmentService.Request(

                REFERENCE_SHIPMENT,

                REFERENCE_REVISION,

                CANDIDATE_SHIPMENT,

                CANDIDATE_REVISION,

                SEQUENCE,

                INITIAL_ARRIVAL,

                EQUIPMENT,

                CARGO_SPACE
        );
    }

    private TransportationEquipmentAssessmentResponse invoke(

            UUID requestedOrganization,

            UUID requestedSession,

            long referenceRevision,

            UUID candidateShipment,

            long candidateRevision

    ) {

        return controller.assess(

                requestedOrganization,

                requestedSession,

                REFERENCE_SHIPMENT,

                principal,

                referenceRevision,

                candidateShipment,

                candidateRevision,

                SEQUENCE,

                INITIAL_ARRIVAL,

                EQUIPMENT,

                CARGO_SPACE
        );
    }
}