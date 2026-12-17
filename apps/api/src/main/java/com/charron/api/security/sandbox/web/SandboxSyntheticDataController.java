package com.charron.api.security.sandbox.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.sandbox.infrastructure.SyntheticDataset;
import com.charron.api.security.sandbox.infrastructure.SyntheticDatasetRepository;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping(
        "/api/sandbox/workspaces/{sessionId}"
                + "/operations/synthetic-data"
)
public class SandboxSyntheticDataController {

    private final OperationalAuthorizationService
            authorizationService;

    private final SyntheticDatasetRepository repository;

    public SandboxSyntheticDataController(
            OperationalAuthorizationService authorizationService,
            SyntheticDatasetRepository repository
    ) {

        this.authorizationService =
                Objects.requireNonNull(authorizationService);

        this.repository =
                Objects.requireNonNull(repository);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public PopulationResponse populate(
            @PathVariable("sessionId")
            UUID sessionId,

            @AuthenticationPrincipal
            CharronPrincipal principal
    ) {

        var context =
                TenantContextHolder.requireContext();

        if (!context.isSandbox()) {

            throw new AccessDeniedException(
                    "Synthetic population is restricted "
                            + "to sandbox workspaces"
            );
        }

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        null,
                        sessionId,
                        OrganizationPermission.MANAGE_EQUIPMENT
                );

        authorizationService.requirePermission(
                principal,
                null,
                sessionId,
                OrganizationPermission.MANAGE_CARGO
        );

        authorizationService.requirePermission(
                principal,
                null,
                sessionId,
                OrganizationPermission.MANAGE_SHIPMENTS
        );

        authorizationService.requirePermission(
                principal,
                null,
                sessionId,
                OrganizationPermission.MANAGE_LOCATIONS
        );

        authorizationService.requirePermission(
                principal,
                null,
                sessionId,
                OrganizationPermission.MANAGE_MOVEMENTS
        );

        try {

            SyntheticDataset dataset =
                    SyntheticDataset.load();

            int inserted = repository.populate(
                    organizationId,
                    dataset
            );

            return new PopulationResponse(
                    "colorado-distribution-v1",
                    "POPULATED",
                    inserted,
                    dataset.rows(
                            SyntheticDataset.Table
                                    .OPERATIONAL_LOCATIONS
                    ).size(),
                    dataset.rows(
                            SyntheticDataset.Table.EQUIPMENT
                    ).size(),
                    dataset.rows(
                            SyntheticDataset.Table.CARGO
                    ).size(),
                    dataset.rows(
                            SyntheticDataset.Table.SHIPMENTS
                    ).size(),
                    dataset.rows(
                            SyntheticDataset.Table.SHIPMENT_CARGO
                    ).size()
            );

        } catch (
                SyntheticDatasetRepository
                        .PopulationConflictException exception
        ) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    exception.getMessage(),
                    exception
            );
        }
    }

    public record PopulationResponse(
            String dataset,
            String status,
            int totalRecords,
            int operationalLocations,
            int equipment,
            int cargoCatalogEntries,
            int shipments,
            int shipmentCargoLines
    ) {
    }
}