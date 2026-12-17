package com.charron.api.shipment.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import com.charron.api.shipment.application.ShipmentService;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/shipments",
        "/api/sandbox/workspaces/{sessionId}/operations/shipments"
})
public class ShipmentController {

    private final ShipmentService service;

    private final OperationalAuthorizationService
            authorizationService;

    public ShipmentController(
            ShipmentService service,
            OperationalAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Shipment creation
    // ========================================================

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ShipmentResponse create(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSandboxSessionId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            ShipmentDemandRequest request

    ) {

        UUID organizationId = authorize(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.MANAGE_SHIPMENTS
        );

        if (request == null) {

            throw new IllegalArgumentException(
                    "Shipment demand is required"
            );
        }

        List<ShipmentService.RequestedCargo> cargo =
                request.toRequestedCargo();

        Shipment shipment = service.create(

                organizationId,
                request.reference(),

                request.originLocationId(),
                request.destinationLocationId(),

                request.availableForPickupAt(),
                request.deliveryWindowStart(),
                request.deliveryWindowEnd(),

                cargo
        );

        return ShipmentResponse.from(shipment);
    }

    // ========================================================
    // Shipment retrieval
    // ========================================================

    @GetMapping("/{shipmentId}")
    public ShipmentResponse findById(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSandboxSessionId,

            @PathVariable("shipmentId")
            UUID shipmentId,

            @AuthenticationPrincipal
            CharronPrincipal principal

    ) {

        UUID organizationId = authorize(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        return service.findById(
                        organizationId,
                        shipmentId
                )
                .map(ShipmentResponse::from)
                .orElseThrow(
                        () -> new NoSuchElementException(
                                "Shipment not found"
                        )
                );
    }

    // ========================================================
    // Paginated shipment retrieval
    // ========================================================

    @GetMapping
    public List<ShipmentResponse> findPage(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSandboxSessionId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestParam(
                    name = "status",
                    required = false
            )
            ShipmentStatus status,

            @RequestParam(
                    name = "reference",
                    required = false
            )
            String reference,

            @RequestParam(
                    name = "limit",
                    defaultValue = "50"
            )
            int limit,

            @RequestParam(
                    name = "offset",
                    defaultValue = "0"
            )
            long offset

    ) {

        UUID organizationId = authorize(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        return service.findPage(
                        organizationId,
                        Optional.ofNullable(status),
                        Optional.ofNullable(reference),
                        limit,
                        offset
                )
                .stream()
                .map(ShipmentResponse::from)
                .toList();
    }

    // ========================================================
    // Shipment modification
    // ========================================================

    @PutMapping("/{shipmentId}")
    public ShipmentResponse modify(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSandboxSessionId,

            @PathVariable("shipmentId")
            UUID shipmentId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            ShipmentModificationRequest request

    ) {

        UUID organizationId = authorize(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.MANAGE_SHIPMENTS
        );

        if (request == null) {

            throw new IllegalArgumentException(
                    "Shipment modification request is required"
            );
        }

        long expectedRevision =
                request.requireExpectedRevision();

        ShipmentDemandRequest demand =
                request.requireDemand();

        List<ShipmentService.RequestedCargo> cargo =
                demand.toRequestedCargo();

        Shipment shipment = service.modify(

                organizationId,
                shipmentId,
                expectedRevision,

                demand.reference(),

                demand.originLocationId(),
                demand.destinationLocationId(),

                demand.availableForPickupAt(),
                demand.deliveryWindowStart(),
                demand.deliveryWindowEnd(),

                cargo
        );

        return ShipmentResponse.from(shipment);
    }

    // ========================================================
    // Shipment cancellation
    // ========================================================

    @PostMapping("/{shipmentId}/cancel")
    public ShipmentResponse cancel(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSandboxSessionId,

            @PathVariable("shipmentId")
            UUID shipmentId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            ShipmentCancellationRequest request

    ) {

        UUID organizationId = authorize(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.MANAGE_SHIPMENTS
        );

        if (request == null) {

            throw new IllegalArgumentException(
                    "Shipment cancellation request is required"
            );
        }

        Shipment shipment = service.cancel(
                organizationId,
                shipmentId,
                request.requireExpectedRevision()
        );

        return ShipmentResponse.from(shipment);
    }

    // ========================================================
    // Operational authorization
    // ========================================================

    private UUID authorize(
            CharronPrincipal principal,
            UUID requestedOrganizationId,
            UUID requestedSandboxSessionId,
            OrganizationPermission permission
    ) {

        return authorizationService.requirePermission(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                permission
        );
    }
}