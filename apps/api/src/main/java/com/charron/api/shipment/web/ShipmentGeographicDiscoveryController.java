package com.charron.api.shipment.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import com.charron.api.shipment.application.ShipmentGeographicDiscoveryService;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/shipments/{shipmentId}/geographic-discovery",
        "/api/sandbox/workspaces/{sessionId}/operations/shipments/{shipmentId}/geographic-discovery"
})
public class ShipmentGeographicDiscoveryController {

    private final ShipmentGeographicDiscoveryService service;

    private final OperationalAuthorizationService authorizationService;

    public ShipmentGeographicDiscoveryController(

            ShipmentGeographicDiscoveryService service,

            OperationalAuthorizationService authorizationService

    ) {

        this.service = Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @GetMapping
    public ShipmentGeographicDiscoveryResponse discover(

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
            UUID referenceShipmentId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestParam("windowStart")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            Instant windowStart,

            @RequestParam("windowEnd")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            Instant windowEnd,

            @RequestParam(
                    name = "pattern",
                    defaultValue = "CONSOLIDATED"
            )
            ShipmentGeographicSequence.Pattern pattern,

            @RequestParam(
                    name = "limit",
                    defaultValue = "25"
            )
            int limit,

            @RequestParam(
                    name = "offset",
                    defaultValue = "0"
            )
            int offset

    ) {

        UUID organizationId =
                authorizationService.requirePermission(

                        principal,

                        requestedOrganizationId,

                        requestedSandboxSessionId,

                        OrganizationPermission.READ_OPERATIONAL_DATA
                );

        ShipmentGeographicDiscoveryResponse.validatePagination(
                limit,
                offset
        );

        ShipmentGeographicDiscoveryResult result =
                service.discover(

                        organizationId,

                        referenceShipmentId,

                        windowStart,

                        windowEnd
                );

        return ShipmentGeographicDiscoveryResponse.from(

                result,

                pattern,

                limit,

                offset
        );
    }
}