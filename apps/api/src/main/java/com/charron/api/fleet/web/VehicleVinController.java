package com.charron.api.fleet.web;

import com.charron.api.fleet.application.VehicleVinDecoder;
import com.charron.api.fleet.domain.DecodedVehicle;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.MANAGE_EQUIPMENT;

@RestController
@RequestMapping("/api/organizations/{organizationId}/vehicles")
public class VehicleVinController {

    private final VehicleVinDecoder decoder;
    private final OrganizationAuthorizationService authorizationService;

    public VehicleVinController(
            VehicleVinDecoder decoder,
            OrganizationAuthorizationService authorizationService
    ) {
        this.decoder = decoder;
        this.authorizationService = authorizationService;
    }

    @GetMapping("/decode/{vin}")
    public ResponseEntity<DecodedVehicle> decode(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable String vin
    ) {

        authorizationService.requirePermission(
                principal,
                organizationId,
                MANAGE_EQUIPMENT
        );

        return ResponseEntity.ok(
                decoder.decode(vin)
        );
    }
}