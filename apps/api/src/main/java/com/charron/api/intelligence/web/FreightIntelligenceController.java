package com.charron.api.intelligence.web;

import com.charron.api.intelligence.application.FreightIntelligenceService;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;

import org.springframework.transaction.annotation.Transactional;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.server.ResponseStatusException;

import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/operations/intelligence/freight",
        "/api/sandbox/workspaces/{sessionId}/operations/intelligence/freight"
})
public class FreightIntelligenceController {

    private final FreightIntelligenceService service;

    private final OperationalAuthorizationService
            authorizationService;

    public FreightIntelligenceController(
            FreightIntelligenceService service,
            OperationalAuthorizationService authorizationService
    ) {

        this.service = Objects.requireNonNull(service);

        this.authorizationService =
                Objects.requireNonNull(
                        authorizationService
                );
    }

    @GetMapping(
            value = "/{resource}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> findResource(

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

            @PathVariable("resource")
            String resource,

            @AuthenticationPrincipal
            CharronPrincipal principal

    ) {

        authorizationService.requirePermission(
                principal,
                requestedOrganizationId,
                requestedSandboxSessionId,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        if (!FreightIntelligenceService.supportsResource(
                resource
        )) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Intelligence resource not found"
            );
        }

        byte[] content = service.findResource(
                resource
        ).orElseThrow(
                () -> new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Freight intelligence is unavailable"
                )
        );

        return ResponseEntity.ok()
                .contentType(
                        MediaType.APPLICATION_JSON
                )
                .cacheControl(
                        CacheControl.noStore()
                )
                .contentLength(content.length)
                .body(content);
    }
}