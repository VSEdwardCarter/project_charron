package com.charron.api.planning.web;

import com.charron.api.planning.application.TransportationOpportunityAssessmentService;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({

        "/api/organizations/{organizationId}"
                + "/shipments/{shipmentId}"
                + "/transportation-opportunities",

        "/api/sandbox/workspaces/{sessionId}"
                + "/operations/shipments/{shipmentId}"
                + "/transportation-opportunities"

})
public class TransportationOpportunityAssessmentController {

    private final TransportationOpportunityAssessmentService service;

    private final OperationalAuthorizationService authorizationService;

    public TransportationOpportunityAssessmentController(

            TransportationOpportunityAssessmentService service,

            OperationalAuthorizationService authorizationService

    ) {

        this.service =
                Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Preliminary transportation opportunity assessment
    // ========================================================

    @GetMapping
    public TransportationOpportunityAssessmentResponse assess(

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
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            Instant windowStart,

            @RequestParam("windowEnd")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            Instant windowEnd,

            @RequestParam("initialArrivalAt")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            Instant initialArrivalAt,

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

        var assessment = service.assess(

                organizationId,

                referenceShipmentId,

                windowStart,

                windowEnd,

                initialArrivalAt,

                pattern,

                limit,

                offset
        );

        return TransportationOpportunityAssessmentResponse.from(
                assessment
        );
    }
}