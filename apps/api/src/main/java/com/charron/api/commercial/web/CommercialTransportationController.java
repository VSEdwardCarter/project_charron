package com.charron.api.commercial.web;

import com.charron.api.commercial.application.CommercialAgreementService;
import com.charron.api.commercial.application.CommercialCounterpartyService;
import com.charron.api.commercial.domain.CommercialCounterparty;
import com.charron.api.commercial.domain.CommercialPartyIdentity;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.shipment.web.ShipmentDemandRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({

        "/api/organizations/{organizationId}/commercial",

        "/api/sandbox/workspaces/{sessionId}/operations/commercial"

})
public class CommercialTransportationController {

    private final CommercialAgreementService agreements;

    private final CommercialCounterpartyService counterparties;

    private final OperationalAuthorizationService authorizationService;

    public CommercialTransportationController(

            CommercialAgreementService agreements,

            CommercialCounterpartyService counterparties,

            OperationalAuthorizationService authorizationService

    ) {

        this.agreements = Objects.requireNonNull(agreements);

        this.counterparties =
                Objects.requireNonNull(counterparties);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    // ========================================================
    // Atomic shipment creation
    // ========================================================

    @PostMapping("/shipments")
    public ResponseEntity<CommercialAgreementResponse> createShipment(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            ShipmentCreationRequest request

    ) {

        UUID organizationId = authorize(

                principal,

                requestedOrganizationId,

                requestedSessionId,

                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        authorize(

                principal,

                requestedOrganizationId,

                requestedSessionId,

                OrganizationPermission.MANAGE_SHIPMENTS
        );

        require(request, "Shipment creation request");

        var demand = require(
                request.demand(),
                "Shipment demand"
        );

        var agreement = require(
                request.agreement(),
                "Commercial agreement"
        );

        var result = agreements.createShipmentWithAgreement(

                organizationId,

                demand.reference(),

                demand.originLocationId(),

                demand.destinationLocationId(),

                demand.availableForPickupAt(),

                demand.deliveryWindowStart(),

                demand.deliveryWindowEnd(),

                demand.toRequestedCargo(),

                agreement.toInput()
        );

        return created(
                CommercialAgreementResponse.from(result)
        );
    }

    // ========================================================
    // Append commercial agreement revision
    // ========================================================

    @PostMapping("/shipments/{shipmentId}/agreements")
    public ResponseEntity<CommercialAgreementResponse> appendAgreement(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @PathVariable("shipmentId")
            UUID shipmentId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            AgreementRevisionRequest request

    ) {

        UUID organizationId = authorize(

                principal,

                requestedOrganizationId,

                requestedSessionId,

                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        require(request, "Agreement revision request");

        long demandRevision = require(
                request.expectedDemandRevision(),
                "Expected shipment demand revision"
        );

        long agreementRevision = require(
                request.expectedAgreementRevision(),
                "Expected commercial agreement revision"
        );

        var input = require(
                request.agreement(),
                "Commercial agreement"
        );

        return created(
                CommercialAgreementResponse.from(

                        agreements.append(

                                organizationId,

                                shipmentId,

                                demandRevision,

                                agreementRevision,

                                input.toInput()
                        )
                )
        );
    }

    // ========================================================
    // Latest agreement
    // ========================================================

    @GetMapping("/shipments/{shipmentId}/agreements/latest")
    public ResponseEntity<CommercialAgreementResponse> findLatest(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @PathVariable("shipmentId")
            UUID shipmentId,

            @AuthenticationPrincipal
            CharronPrincipal principal

    ) {

        UUID organizationId = authorize(

                principal,

                requestedOrganizationId,

                requestedSessionId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return ok(
                agreements.findLatest(
                                organizationId,
                                shipmentId
                        )
                        .map(CommercialAgreementResponse::from)
                        .orElseThrow(() ->
                                new NoSuchElementException(
                                        "Commercial agreement not found"
                                )
                        )
        );
    }

    // ========================================================
    // Agreement revision history
    // ========================================================

    @GetMapping("/shipments/{shipmentId}/agreements")
    public ResponseEntity<List<CommercialAgreementResponse>> findHistory(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @PathVariable("shipmentId")
            UUID shipmentId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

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

                requestedSessionId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return ok(
                agreements.findHistory(

                                organizationId,

                                shipmentId,

                                limit,

                                offset
                        )
                        .stream()
                        .map(CommercialAgreementResponse::from)
                        .toList()
        );
    }

    // ========================================================
    // Specific historical agreement
    // ========================================================

    @GetMapping("/agreements/{agreementId}")
    public ResponseEntity<CommercialAgreementResponse> findAgreement(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @PathVariable("agreementId")
            UUID agreementId,

            @AuthenticationPrincipal
            CharronPrincipal principal

    ) {

        UUID organizationId = authorize(

                principal,

                requestedOrganizationId,

                requestedSessionId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return ok(
                agreements.findById(
                                organizationId,
                                agreementId
                        )
                        .map(CommercialAgreementResponse::from)
                        .orElseThrow(() ->
                                new NoSuchElementException(
                                        "Commercial agreement not found"
                                )
                        )
        );
    }

    // ========================================================
    // Register commercial counterparty
    // ========================================================

    @PostMapping("/counterparties")
    public ResponseEntity<CommercialCounterparty> createCounterparty(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            CounterpartyRequest request

    ) {

        UUID organizationId = authorize(

                principal,

                requestedOrganizationId,

                requestedSessionId,

                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        require(request, "Commercial counterparty request");

        return created(
                counterparties.create(

                        organizationId,

                        request.reference(),

                        require(
                                request.identity(),
                                "Counterparty identity"
                        ),

                        request.taxIdentifier()
                )
        );
    }

    // ========================================================
    // Paginated counterparty retrieval
    // ========================================================

    @GetMapping("/counterparties")
    public ResponseEntity<List<CommercialCounterparty>> findCounterparties(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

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

                requestedSessionId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return ok(
                counterparties.findPage(

                        organizationId,

                        limit,

                        offset
                )
        );
    }

    // ========================================================
    // Individual counterparty retrieval
    // ========================================================

    @GetMapping("/counterparties/{counterpartyId}")
    public ResponseEntity<CommercialCounterparty> findCounterparty(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @PathVariable("counterpartyId")
            UUID counterpartyId,

            @AuthenticationPrincipal
            CharronPrincipal principal

    ) {

        UUID organizationId = authorize(

                principal,

                requestedOrganizationId,

                requestedSessionId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return ok(
                counterparties.findById(

                        organizationId,

                        counterpartyId

                ).orElseThrow(() ->
                        new NoSuchElementException(
                                "Commercial counterparty not found"
                        )
                )
        );
    }

    // ========================================================
    // Counterparty modification
    // ========================================================

    @PutMapping("/counterparties/{counterpartyId}")
    public ResponseEntity<CommercialCounterparty> modifyCounterparty(

            @PathVariable(
                    name = "organizationId",
                    required = false
            )
            UUID requestedOrganizationId,

            @PathVariable(
                    name = "sessionId",
                    required = false
            )
            UUID requestedSessionId,

            @PathVariable("counterpartyId")
            UUID counterpartyId,

            @AuthenticationPrincipal
            CharronPrincipal principal,

            @RequestBody
            CounterpartyModificationRequest request

    ) {

        UUID organizationId = authorize(

                principal,

                requestedOrganizationId,

                requestedSessionId,

                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        require(request, "Counterparty modification request");

        var replacement = require(

                request.counterparty(),

                "Replacement counterparty"
        );

        return ok(
                counterparties.modify(

                        organizationId,

                        counterpartyId,

                        require(
                                request.expectedUpdatedAt(),
                                "Expected update timestamp"
                        ),

                        replacement.reference(),

                        require(
                                replacement.identity(),
                                "Counterparty identity"
                        ),

                        replacement.taxIdentifier()
                )
        );
    }

    // ========================================================
    // Authorization and response helpers
    // ========================================================

    private UUID authorize(

            CharronPrincipal principal,

            UUID organizationId,

            UUID sessionId,

            OrganizationPermission permission

    ) {

        return authorizationService.requirePermission(

                principal,

                organizationId,

                sessionId,

                permission
        );
    }

    private static <T> T require(
            T value,
            String field
    ) {

        if (value == null) {

            throw new IllegalArgumentException(
                    field + " is required"
            );
        }

        return value;
    }

    private static <T> ResponseEntity<T> ok(T body) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    private static <T> ResponseEntity<T> created(T body) {

        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    // ========================================================
    // Request contracts
    // ========================================================

    public record ShipmentCreationRequest(

            ShipmentDemandRequest demand,

            CommercialAgreementRequest agreement

    ) {
    }

    public record AgreementRevisionRequest(

            Long expectedDemandRevision,

            Long expectedAgreementRevision,

            CommercialAgreementRequest agreement

    ) {
    }

    public record CounterpartyRequest(

            String reference,

            CommercialPartyIdentity identity,

            String taxIdentifier

    ) {
    }

    public record CounterpartyModificationRequest(

            Instant expectedUpdatedAt,

            CounterpartyRequest counterparty

    ) {
    }
}