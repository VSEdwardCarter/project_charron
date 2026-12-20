package com.charron.api.planning.application;

import com.charron.api.common.measurement.Weight;
import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.TruckRoutingProfile;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.transaction.support
        .TransactionSynchronizationManager;

import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransportationRoadRoutingAssessmentServiceTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final TruckRoutingProfile BASELINE =
            new TruckRoutingProfile(

                    new Weight(15_000_000L),

                    18_000L,

                    2_500L,

                    4_000L,

                    5
            );

    private TransportationEquipmentAssessmentService
            equipmentService;

    private ObjectProvider<RoadRoutingProvider>
            routingProviders;

    private RoadRoutingProvider routingProvider;

    private TransportationRoadRoutingAssessmentService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {

        equipmentService = mock(
                TransportationEquipmentAssessmentService.class
        );

        routingProviders = mock(ObjectProvider.class);

        routingProvider = mock(RoadRoutingProvider.class);

        service = new TransportationRoadRoutingAssessmentService(

                equipmentService,

                routingProviders
        );
    }

    // ========================================================
    // Optional routing provider
    // ========================================================

    @Test
    void disabledRoutingDoesNotAccessEquipmentOrShipments() {

        when(routingProviders.getIfAvailable())

                .thenReturn(null);

        assertThrows(

                TransportationRoadRoutingAssessmentService
                        .RoutingUnavailableException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request()
                )
        );

        verifyNoInteractions(

                equipmentService,

                routingProvider
        );
    }

    // ========================================================
    // Transaction boundary
    // ========================================================

    @Test
    void rejectsRoutingInsideActiveDatabaseTransaction() {

        boolean previousState =

                TransactionSynchronizationManager
                        .isActualTransactionActive();

        try {

            TransactionSynchronizationManager
                    .setActualTransactionActive(true);

            assertThrows(

                    IllegalStateException.class,

                    () -> service.assess(

                            ORGANIZATION,

                            request()
                    )
            );

            verifyNoInteractions(

                    equipmentService,

                    routingProviders,

                    routingProvider
            );

        } finally {

            TransactionSynchronizationManager

                    .setActualTransactionActive(previousState);
        }
    }

    // ========================================================
    // Existing assessment validations
    // ========================================================

    @Test
    void demandRevisionConflictPreventsRoutingRequests() {

        when(routingProviders.getIfAvailable())

                .thenReturn(routingProvider);

        var request = request();

        var conflict = new OptimisticLockingFailureException(
                "Shipment demand changed"
        );

        when(equipmentService.assess(

                ORGANIZATION,

                request.equipmentRequest()

        )).thenThrow(conflict);

        assertSame(

                conflict,

                assertThrows(

                        OptimisticLockingFailureException.class,

                        () -> service.assess(

                                ORGANIZATION,

                                request
                        )
                )
        );

        verify(equipmentService).assess(

                ORGANIZATION,

                request.equipmentRequest()
        );

        verifyNoInteractions(routingProvider);
    }

    @Test
    void missingOperationalResourcesPreventRoutingRequests() {

        when(routingProviders.getIfAvailable())

                .thenReturn(routingProvider);

        var request = request();

        when(equipmentService.assess(

                ORGANIZATION,

                request.equipmentRequest()

        )).thenThrow(

                new NoSuchElementException(
                        "Requested equipment was not found"
                )
        );

        assertThrows(

                NoSuchElementException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request
                )
        );

        verifyNoInteractions(routingProvider);
    }

    @Test
    void invalidEquipmentRequestPreventsRoutingRequests() {

        when(routingProviders.getIfAvailable())

                .thenReturn(routingProvider);

        var request = request();

        when(equipmentService.assess(

                ORGANIZATION,

                request.equipmentRequest()

        )).thenThrow(

                new IllegalArgumentException(
                        "Invalid planning parameters"
                )
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> service.assess(

                        ORGANIZATION,

                        request
                )
        );

        verifyNoInteractions(routingProvider);
    }

    // ========================================================
    // Required application request evidence
    // ========================================================

    @Test
    void rejectsMissingEquipmentAssessmentRequest() {

        assertThrows(

                NullPointerException.class,

                () -> new TransportationRoadRoutingAssessmentService
                        .Request(

                        null,

                        BASELINE
                )
        );
    }

    @Test
    void rejectsMissingBaselineProfile() {

        assertThrows(

                NullPointerException.class,

                () -> new TransportationRoadRoutingAssessmentService
                        .Request(

                        request().equipmentRequest(),

                        null
                )
        );
    }

    // ========================================================
    // Request fixture
    // ========================================================

    private static TransportationRoadRoutingAssessmentService
            .Request request() {

        var equipmentRequest =
                new TransportationEquipmentAssessmentService
                        .Request(

                        UUID.randomUUID(),

                        1L,

                        UUID.randomUUID(),

                        1L,

                        ShipmentGeographicSequence
                                .FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY,

                        Instant.parse(
                                "2026-12-19T15:00:00Z"
                        ),

                        UUID.randomUUID(),

                        UUID.randomUUID()
                );

        return new TransportationRoadRoutingAssessmentService
                .Request(

                equipmentRequest,

                BASELINE
        );
    }
}