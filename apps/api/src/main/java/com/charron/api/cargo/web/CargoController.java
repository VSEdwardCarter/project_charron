package com.charron.api.cargo.web;

import com.charron.api.cargo.application.CargoRepository;
import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationPermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{organizationId}/cargo")
public class CargoController {

    private final CargoRepository repository;

    private final OrganizationAuthorizationService authorizationService;

    public CargoController(
            CargoRepository repository,
            OrganizationAuthorizationService authorizationService
    ) {
        this.repository = Objects.requireNonNull(repository);
        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public CargoResponse register(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal,
            @RequestBody CargoRegistrationRequest request
    ) {

        requirePermission(
                principal,
                organizationId,
                OrganizationPermission.MANAGE_CARGO
        );

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Cargo request is required"
            );
        }

        try {
            Cargo cargo = new Cargo(
                    UUID.randomUUID(),
                    request.name(),
                    request.reference(),
                    request.description()
            );

            Long weightGrams = request.weightGrams();
            Long length = request.lengthMm();
            Long width = request.widthMm();
            Long height = request.heightMm();

            boolean anyDimension =
                    length != null || width != null || height != null;

            boolean allDimensions =
                    length != null && width != null && height != null;

            if (anyDimension && !allDimensions) {
                throw new IllegalArgumentException(
                        "All three dimensions must be provided together"
                );
            }

            Weight weight = weightGrams == null
                    ? null
                    : new Weight(weightGrams);

            if (weight != null && weight.grams() == 0) {
                throw new IllegalArgumentException(
                        "Cargo weight must be greater than zero"
                );
            }

            Dimensions dimensions = allDimensions
                    ? new Dimensions(length, width, height)
                    : null;

            if (weight != null || dimensions != null) {
                cargo.setMeasurements(
                        new CargoMeasurements(weight, dimensions)
                );
            }

            repository.insert(organizationId, cargo);

            return CargoResponse.from(cargo);

        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage(),
                    exception
            );
        }
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<CargoResponse> findAll(
            @PathVariable UUID organizationId,
            @AuthenticationPrincipal CharronPrincipal principal
    ) {

        requirePermission(
                principal,
                organizationId,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        return repository.findAll(organizationId)
                .stream()
                .map(CargoResponse::from)
                .toList();
    }

    @GetMapping("/{cargoId}")
    @Transactional(readOnly = true)
    public CargoResponse findById(
            @PathVariable UUID organizationId,
            @PathVariable UUID cargoId,
            @AuthenticationPrincipal CharronPrincipal principal
    ) {

        requirePermission(
                principal,
                organizationId,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        return repository.findById(organizationId, cargoId)
                .map(CargoResponse::from)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Cargo not found"
                ));
    }

    private void requirePermission(
            CharronPrincipal principal,
            UUID organizationId,
            OrganizationPermission permission
    ) {

        if (principal == null) {
            throw new AccessDeniedException(
                    "Authentication required"
            );
        }

        authorizationService.requirePermission(
                principal.getUserId(),
                organizationId,
                permission
        );
    }
}