package com.charron.api.fleet.web;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/equipment/{equipmentId}/cargo-spaces",
        "/api/sandbox/workspaces/{sessionId}/operations/equipment/{equipmentId}/cargo-spaces"
})
public class EquipmentCargoSpaceController {

    private final EquipmentCargoSpaceRepository repository;
    private final EquipmentRepository equipmentRepository;
    private final OperationalAuthorizationService authorizationService;

    public EquipmentCargoSpaceController(
            EquipmentCargoSpaceRepository repository,
            EquipmentRepository equipmentRepository,
            OperationalAuthorizationService authorizationService
    ) {
        this.repository = Objects.requireNonNull(repository);
        this.equipmentRepository = Objects.requireNonNull(equipmentRepository);
        this.authorizationService = Objects.requireNonNull(authorizationService);
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<CargoSpaceResponse> findByEquipment(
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
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID equipmentId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        requireEquipment(
                organizationId,
                equipmentId
        );

        return repository.findByEquipmentId(
                        organizationId,
                        equipmentId
                )
                .stream()
                .map(CargoSpaceResponse::from)
                .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public CargoSpaceResponse create(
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
            @AuthenticationPrincipal CharronPrincipal principal,
            @PathVariable UUID equipmentId,
            @RequestBody CreateCargoSpaceRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        requireEquipment(
                organizationId,
                equipmentId
        );

        Objects.requireNonNull(request, "Request is required");

        CargoSpaceSpecifications specifications =
                new CargoSpaceSpecifications(
                        Objects.requireNonNull(
                                request.type(),
                                "Cargo space type is required"
                        ),
                        request.usableLengthMm(),
                        request.usableWidthMm(),
                        request.usableHeightMm()
                );

        UUID cargoSpaceId = UUID.randomUUID();

        repository.insert(
                organizationId,
                cargoSpaceId,
                equipmentId,
                request.name(),
                specifications
        );

        return new CargoSpaceResponse(
                cargoSpaceId,
                equipmentId,
                request.name().trim(),
                specifications.type(),
                specifications.usableLengthMm(),
                specifications.usableWidthMm(),
                specifications.usableHeightMm()
        );
    }

    private void requireEquipment(
            UUID organizationId,
            UUID equipmentId
    ) {

        if (equipmentRepository.findIdentityById(
                organizationId,
                equipmentId
        ).isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Equipment not found"
            );
        }
    }

    public record CreateCargoSpaceRequest(
            String name,
            CargoSpaceType type,
            long usableLengthMm,
            long usableWidthMm,
            Long usableHeightMm
    ) {}

    public record CargoSpaceResponse(
            UUID id,
            UUID equipmentId,
            String name,
            CargoSpaceType type,
            long usableLengthMm,
            long usableWidthMm,
            Long usableHeightMm
    ) {

        static CargoSpaceResponse from(
                EquipmentCargoSpaceRepository.EquipmentCargoSpace space
        ) {
            return new CargoSpaceResponse(
                    space.id(),
                    space.equipmentId(),
                    space.name(),
                    space.specifications().type(),
                    space.specifications().usableLengthMm(),
                    space.specifications().usableWidthMm(),
                    space.specifications().usableHeightMm()
            );
        }
    }
}