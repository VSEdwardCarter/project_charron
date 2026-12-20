package com.charron.api.planning.web;

import com.charron.api.planning.application
        .TransportationRoadRoutingAssessmentService;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;

import com.charron.api.security.tenant.application
        .OperationalAuthorizationService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;

import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

@RestController

@RequestMapping({

        "/api/organizations/{organizationId}"
                + "/shipments/{shipmentId}"
                + "/transportation-opportunities"
                + "/equipment-assessment"
                + "/road-routing",

        "/api/sandbox/workspaces/{sessionId}/operations"
                + "/shipments/{shipmentId}"
                + "/transportation-opportunities"
                + "/equipment-assessment"
                + "/road-routing"

})
public class TransportationRoadRoutingAssessmentController {

    private final TransportationRoadRoutingAssessmentService
            service;

    private final OperationalAuthorizationService
            authorizationService;

    public TransportationRoadRoutingAssessmentController(

            TransportationRoadRoutingAssessmentService service,

            OperationalAuthorizationService authorizationService

    ) {

        this.service =
                Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Authorized on-demand road routing assessment
    //
    // This operation does not modify shipment, equipment,
    // policy, or movement records.
    // ========================================================

    @PostMapping
    public TransportationRoadRoutingAssessmentResponse assess(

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

            @RequestBody
            TransportationRoadRoutingAssessmentRequest request

    ) {

        UUID organizationId =
                authorizationService.requirePermission(

                        principal,

                        requestedOrganizationId,

                        requestedSandboxSessionId,

                        OrganizationPermission.READ_OPERATIONAL_DATA
                );

        var applicationRequest =
                request.toApplicationRequest(
                        referenceShipmentId
                );

        var result = service.assess(

                organizationId,

                applicationRequest
        );

        return TransportationRoadRoutingAssessmentResponse.from(
                result
        );
    }
}