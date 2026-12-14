package com.charron.api.fleet.web;

import com.charron.api.fleet.application.VehicleVinDecoder;
import com.charron.api.fleet.domain.DecodedVehicle;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.MANAGE_EQUIPMENT;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/vehicles",
        "/api/sandbox/workspaces/{sessionId}/operations/vehicles"
})
public class VehicleVinController {

    private final VehicleVinDecoder decoder;

    private final OperationalAuthorizationService
            authorizationService;

    public VehicleVinController(
            VehicleVinDecoder decoder,
            OperationalAuthorizationService authorizationService
    ) {

        this.decoder =
                Objects.requireNonNull(decoder);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @GetMapping("/decode/{vin}")
    public ResponseEntity<DecodedVehicle> decode(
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

            @PathVariable("vin")
            String vin
    ) {

        authorizationService.requirePermission(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                MANAGE_EQUIPMENT
        );

        return ResponseEntity.ok(
                decoder.decode(vin)
        );
    }
}