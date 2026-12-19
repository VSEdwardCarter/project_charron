package com.charron.api.planning.web;

import com.charron.api.planning.application.TransportationEquipmentAssessmentService;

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
                + "/transportation-opportunities"
                + "/equipment-assessment",

        "/api/sandbox/workspaces/{sessionId}/operations"
                + "/shipments/{shipmentId}"
                + "/transportation-opportunities"
                + "/equipment-assessment"

})
public class TransportationEquipmentAssessmentController {

    private final TransportationEquipmentAssessmentService service;

    private final OperationalAuthorizationService authorizationService;

    public TransportationEquipmentAssessmentController(

            TransportationEquipmentAssessmentService service,

            OperationalAuthorizationService authorizationService

    ) {

        this.service =
                Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Read-only equipment-specific transportation assessment
    // ========================================================

    @GetMapping
    public TransportationEquipmentAssessmentResponse assess(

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

            @RequestParam("expectedReferenceDemandRevision")
            long expectedReferenceDemandRevision,

            @RequestParam("candidateShipmentId")
            UUID candidateShipmentId,

            @RequestParam("expectedCandidateDemandRevision")
            long expectedCandidateDemandRevision,

            @RequestParam("sequence")
            ShipmentGeographicSequence sequence,

            @RequestParam("initialArrivalAt")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            Instant initialArrivalAt,

            @RequestParam("equipmentId")
            UUID equipmentId,

            @RequestParam("cargoSpaceId")
            UUID cargoSpaceId

    ) {

        UUID organizationId =
                authorizationService.requirePermission(

                        principal,

                        requestedOrganizationId,

                        requestedSandboxSessionId,

                        OrganizationPermission.READ_OPERATIONAL_DATA
                );

        var request =
                new TransportationEquipmentAssessmentService.Request(

                        referenceShipmentId,

                        expectedReferenceDemandRevision,

                        candidateShipmentId,

                        expectedCandidateDemandRevision,

                        sequence,

                        initialArrivalAt,

                        equipmentId,

                        cargoSpaceId
                );

        return TransportationEquipmentAssessmentResponse.from(

                service.assess(

                        organizationId,

                        request
                )
        );
    }
}