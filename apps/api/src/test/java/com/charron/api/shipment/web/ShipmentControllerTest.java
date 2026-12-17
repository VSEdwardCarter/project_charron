package com.charron.api.shipment.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import com.charron.api.shipment.application.ShipmentLifecycleConflictException;
import com.charron.api.shipment.application.ShipmentService;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShipmentControllerTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID MEMBERSHIP_ID =
            UUID.randomUUID();

    private static final UUID SHIPMENT_ID =
            UUID.randomUUID();

    private static final UUID ORIGIN_ID =
            UUID.randomUUID();

    private static final UUID DESTINATION_ID =
            UUID.randomUUID();

    private static final UUID CARGO_ID =
            UUID.randomUUID();

    private static final UUID CARGO_LINE_ID =
            UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2027-01-01T12:00:00Z");

    private static final Instant PICKUP =
            Instant.parse("2027-01-04T08:00:00Z");

    private static final Instant DELIVERY_START =
            Instant.parse("2027-01-05T08:00:00Z");

    private static final Instant DELIVERY_END =
            Instant.parse("2027-01-05T17:00:00Z");

    private final ShipmentService service =
            mock(ShipmentService.class);

    private final CharronPrincipal principal =
            mock(CharronPrincipal.class);

    private final ShipmentController controller =
            new ShipmentController(
                    service,
                    new OperationalAuthorizationService()
            );

    private final ShipmentExceptionHandler exceptionHandler =
            new ShipmentExceptionHandler();

    @BeforeEach
    void setUp() {

        when(principal.getUserId())
                .thenReturn(USER_ID);

        establishContext(
                OrganizationRole.OPERATOR,
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA,
                        OrganizationPermission.MANAGE_SHIPMENTS
                )
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    // ========================================================
    // Shipment creation
    // ========================================================

    @Test
    void createsShipmentUsingAuthorizedOrganization() {

        Shipment shipment = shipment(
                ShipmentStatus.PENDING,
                1,
                25
        );

        when(service.create(
                ORGANIZATION_ID,
                "SHIP-001",
                ORIGIN_ID,
                DESTINATION_ID,
                PICKUP,
                DELIVERY_START,
                DELIVERY_END,
                requestedCargo(25)
        )).thenReturn(shipment);

        ShipmentResponse response = controller.create(
                ORGANIZATION_ID,
                null,
                principal,
                demand(25)
        );

        assertEquals(
                ShipmentResponse.from(shipment),
                response
        );

        assertEquals(1L, response.demandRevision());

        assertEquals(
                CARGO_LINE_ID,
                response.cargo().getFirst().id()
        );

        verify(service).create(
                ORGANIZATION_ID,
                "SHIP-001",
                ORIGIN_ID,
                DESTINATION_ID,
                PICKUP,
                DELIVERY_START,
                DELIVERY_END,
                requestedCargo(25)
        );
    }

    @Test
    void rejectsMissingCargoQuantityBeforeCallingService() {

        ShipmentDemandRequest request =
                new ShipmentDemandRequest(

                        "SHIP-001",
                        ORIGIN_ID,
                        DESTINATION_ID,

                        PICKUP,
                        DELIVERY_START,
                        DELIVERY_END,

                        List.of(
                                new ShipmentDemandRequest.CargoRequest(
                                        CARGO_ID,
                                        null
                                )
                        )
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.create(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        request
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Shipment retrieval
    // ========================================================

    @Test
    void retrievesCompleteShipment() {

        Shipment shipment = shipment(
                ShipmentStatus.PENDING,
                1,
                25
        );

        when(service.findById(
                ORGANIZATION_ID,
                SHIPMENT_ID
        )).thenReturn(Optional.of(shipment));

        assertEquals(
                ShipmentResponse.from(shipment),
                controller.findById(
                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal
                )
        );
    }

    @Test
    void forwardsPaginationAndStatusFilter() {

        Shipment shipment = shipment(
                ShipmentStatus.PENDING,
                1,
                25
        );

        when(service.findPage(
                ORGANIZATION_ID,
                Optional.of(ShipmentStatus.PENDING),
                Optional.of("SHP"),
                50,
                100
        )).thenReturn(List.of(shipment));

        List<ShipmentResponse> response =
                controller.findPage(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        ShipmentStatus.PENDING,
                        "SHP",
                        50,
                        100
                );

        assertEquals(
                List.of(ShipmentResponse.from(shipment)),
                response
        );

        verify(service).findPage(
                ORGANIZATION_ID,
                Optional.of(ShipmentStatus.PENDING),
                Optional.of("SHP"),
                50,
                100
        );
    }

    @Test
    void missingShipmentProducesNotFoundException() {

        when(service.findById(
                ORGANIZATION_ID,
                SHIPMENT_ID
        )).thenReturn(Optional.empty());

        assertThrows(
                NoSuchElementException.class,
                () -> controller.findById(
                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal
                )
        );
    }

    // ========================================================
    // Shipment modification
    // ========================================================

    @Test
    void modificationForwardsExpectedDemandRevision() {

        Shipment modified = shipment(
                ShipmentStatus.PENDING,
                2,
                50
        );

        when(service.modify(
                ORGANIZATION_ID,
                SHIPMENT_ID,
                1L,
                "SHIP-001",
                ORIGIN_ID,
                DESTINATION_ID,
                PICKUP,
                DELIVERY_START,
                DELIVERY_END,
                requestedCargo(50)
        )).thenReturn(modified);

        ShipmentResponse response =
                controller.modify(

                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal,

                        new ShipmentModificationRequest(
                                1L,
                                demand(50)
                        )
                );

        assertEquals(2L, response.demandRevision());

        assertEquals(
                50,
                response.cargo().getFirst().quantity()
        );

        assertEquals(
                CARGO_LINE_ID,
                response.cargo().getFirst().id()
        );
    }

    @Test
    void modificationRequiresExpectedDemandRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.modify(

                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal,

                        new ShipmentModificationRequest(
                                null,
                                demand(50)
                        )
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Shipment cancellation
    // ========================================================

    @Test
    void cancellationForwardsExpectedDemandRevision() {

        Shipment cancelled = shipment(
                ShipmentStatus.CANCELLED,
                2,
                25
        );

        when(service.cancel(
                ORGANIZATION_ID,
                SHIPMENT_ID,
                1L
        )).thenReturn(cancelled);

        ShipmentResponse response =
                controller.cancel(

                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal,

                        new ShipmentCancellationRequest(1L)
                );

        assertEquals(
                ShipmentStatus.CANCELLED,
                response.status()
        );

        assertEquals(2L, response.demandRevision());

        assertEquals(
                25,
                response.cargo().getFirst().quantity()
        );
    }

    @Test
    void cancellationRejectsMissingOrNegativeRevision() {

        for (ShipmentCancellationRequest request : List.of(
                new ShipmentCancellationRequest(null),
                new ShipmentCancellationRequest(-1L)
        )) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> controller.cancel(
                            ORGANIZATION_ID,
                            null,
                            SHIPMENT_ID,
                            principal,
                            request
                    )
            );
        }

        verifyNoInteractions(service);
    }

    // ========================================================
    // Authorization
    // ========================================================

    @Test
    void viewerCanReadButCannotManageShipments() {

        establishContext(
                OrganizationRole.VIEWER,
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );

        Shipment shipment = shipment(
                ShipmentStatus.PENDING,
                1,
                25
        );

        when(service.findById(
                ORGANIZATION_ID,
                SHIPMENT_ID
        )).thenReturn(Optional.of(shipment));

        assertEquals(
                ShipmentResponse.from(shipment),
                controller.findById(
                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.create(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        demand(25)
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.modify(
                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal,
                        new ShipmentModificationRequest(
                                1L,
                                demand(50)
                        )
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.cancel(
                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal,
                        new ShipmentCancellationRequest(1L)
                )
        );

        verify(service).findById(
                ORGANIZATION_ID,
                SHIPMENT_ID
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void cargoManagementPermissionDoesNotGrantShipmentManagement() {

        establishContext(
                OrganizationRole.OPERATOR,
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA,
                        OrganizationPermission.MANAGE_CARGO
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.create(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        demand(25)
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsMismatchedOrganizationBeforeCallingService() {

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findById(
                        UUID.randomUUID(),
                        null,
                        SHIPMENT_ID,
                        principal
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsUnauthenticatedRequestBeforeCallingService() {

        assertThrows(
                AccessDeniedException.class,
                () -> controller.create(
                        ORGANIZATION_ID,
                        null,
                        null,
                        demand(25)
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Exception response contracts
    // ========================================================

    @Test
    void staleRevisionRequiresRefreshRatherThanBlindRetry() {

        ProblemDetail problem =
                exceptionHandler.handleRevisionConflict();

        assertProblem(
                problem,
                409,
                "SHIPMENT_DEMAND_REVISION_CHANGED"
        );

        assertEquals(
                false,
                problem.getProperties().get("retryable")
        );

        assertEquals(
                true,
                problem.getProperties().get("refreshRequired")
        );
    }

    @Test
    void lifecycleConflictHasDistinctResponseCode() {

        ProblemDetail problem =
                exceptionHandler.handleLifecycleConflict(
                        new ShipmentLifecycleConflictException(
                                "Only pending shipments can be modified"
                        )
                );

        assertProblem(
                problem,
                409,
                "SHIPMENT_LIFECYCLE_CONFLICT"
        );
    }

    @Test
    void invalidRequestProducesBadRequestResponse() {

        assertProblem(
                exceptionHandler.handleInvalidRequest(
                        new IllegalArgumentException(
                                "Invalid cargo quantity"
                        )
                ),
                400,
                "INVALID_SHIPMENT_REQUEST"
        );
    }

    @Test
    void missingShipmentProducesNotFoundResponse() {

        assertProblem(
                exceptionHandler.handleNotFound(),
                404,
                "SHIPMENT_NOT_FOUND"
        );
    }

    @Test
    void foreignKeyViolationProducesSafeResourceError() {

        ProblemDetail problem =
                exceptionHandler.handleIntegrityViolation(
                        integrityFailure("23503")
                );

        assertProblem(
                problem,
                400,
                "INVALID_SHIPMENT_RESOURCE"
        );

        assertFalse(
                problem.getDetail().contains("Internal SQL")
        );
    }

    @Test
    void duplicateDataProducesConflictResponse() {

        assertProblem(
                exceptionHandler.handleIntegrityViolation(
                        integrityFailure("23505")
                ),
                409,
                "SHIPMENT_DATA_CONFLICT"
        );
    }

    @Test
    void checkConstraintViolationProducesBadRequestResponse() {

        assertProblem(
                exceptionHandler.handleIntegrityViolation(
                        integrityFailure("23514")
                ),
                400,
                "INVALID_SHIPMENT_DATA"
        );
    }

    @Test
    void unexpectedPersistenceFailureIsNotDisguised() {

        DataIntegrityViolationException failure =
                integrityFailure("23502");

        assertSame(
                failure,
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> exceptionHandler
                                .handleIntegrityViolation(failure)
                )
        );
    }

    @Test
    void serviceRevisionConflictPropagatesToHttpBoundary() {

        when(service.cancel(
                ORGANIZATION_ID,
                SHIPMENT_ID,
                1L
        )).thenThrow(
                new OptimisticLockingFailureException(
                        "Stale demand revision"
                )
        );

        assertThrows(
                OptimisticLockingFailureException.class,
                () -> controller.cancel(
                        ORGANIZATION_ID,
                        null,
                        SHIPMENT_ID,
                        principal,
                        new ShipmentCancellationRequest(1L)
                )
        );
    }

    // ========================================================
    // Fixture helpers
    // ========================================================

    private void establishContext(
            OrganizationRole role,
            Set<OrganizationPermission> permissions
    ) {

        TenantContextHolder.clear();

        TenantContextHolder.establish(
                new TenantContext(
                        USER_ID,
                        ORGANIZATION_ID,
                        MEMBERSHIP_ID,
                        role,
                        permissions
                )
        );
    }

    private ShipmentDemandRequest demand(
            int quantity
    ) {

        return new ShipmentDemandRequest(

                "SHIP-001",

                ORIGIN_ID,
                DESTINATION_ID,

                PICKUP,
                DELIVERY_START,
                DELIVERY_END,

                List.of(
                        new ShipmentDemandRequest.CargoRequest(
                                CARGO_ID,
                                quantity
                        )
                )
        );
    }

    private List<ShipmentService.RequestedCargo>
    requestedCargo(int quantity) {

        return List.of(
                new ShipmentService.RequestedCargo(
                        CARGO_ID,
                        quantity
                )
        );
    }

    private Shipment shipment(
            ShipmentStatus status,
            long revision,
            int quantity
    ) {

        return new Shipment(

                SHIPMENT_ID,
                ORGANIZATION_ID,
                "SHIP-001",

                ORIGIN_ID,
                DESTINATION_ID,

                PICKUP,
                DELIVERY_START,
                DELIVERY_END,

                status,

                revision,

                List.of(
                        new ShipmentCargo(
                                CARGO_LINE_ID,
                                CARGO_ID,
                                quantity
                        )
                ),

                CREATED_AT,
                CREATED_AT
        );
    }

    private void assertProblem(
            ProblemDetail problem,
            int status,
            String code
    ) {

        assertEquals(status, problem.getStatus());

        assertNotNull(problem.getProperties());

        assertEquals(
                code,
                problem.getProperties().get("code")
        );
    }

    private DataIntegrityViolationException integrityFailure(
            String sqlState
    ) {

        return new DataIntegrityViolationException(
                "Internal persistence failure",
                new SQLException(
                        "Internal SQL information",
                        sqlState
                )
        );
    }
}