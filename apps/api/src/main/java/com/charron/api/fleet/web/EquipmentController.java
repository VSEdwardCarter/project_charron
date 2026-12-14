package com.charron.api.fleet.web;

import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.application.EquipmentConfigurationRepository;
import com.charron.api.fleet.application.EquipmentRegistrationService;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.*;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/equipment",
        "/api/sandbox/workspaces/{sessionId}/operations/equipment"
})
public class EquipmentController {

    private final EquipmentRepository equipmentRepository;
    private final EquipmentConfigurationRepository configurationRepository;
    private final EquipmentRegistrationService registrationService;
    private final OperationalAuthorizationService authorizationService;

    public EquipmentController(
            EquipmentRepository equipmentRepository,
            EquipmentConfigurationRepository configurationRepository,
            EquipmentRegistrationService registrationService,
            OperationalAuthorizationService authorizationService
    ) {
        this.equipmentRepository = equipmentRepository;
        this.configurationRepository = configurationRepository;
        this.registrationService = registrationService;
        this.authorizationService = authorizationService;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<EquipmentResponse> findAll(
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
            @AuthenticationPrincipal CharronPrincipal principal
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        return equipmentRepository.findAllIdentities(organizationId)
                .stream()
                .map(EquipmentController::toResponse)
                .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EquipmentResponse register(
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
            @RequestBody EquipmentRegistrationRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        Equipment equipment = registrationService.register(
                organizationId,
                request.name(),
                request.category(),
                request.vin()
        );

        return toResponse(equipment);
    }

    @GetMapping("/{id}/specifications")
    @Transactional(readOnly = true)
    public ResponseEntity<EquipmentSpecificationsResponse> findSpecifications(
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
            @PathVariable UUID id
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        requireEquipment(organizationId, id);

        return equipmentRepository
                .findSpecificationsByEquipmentId(organizationId, id)
                .map(specifications -> ResponseEntity.ok(
                        toSpecificationsResponse(specifications)
                ))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/{id}/specifications")
    @Transactional
    public EquipmentSpecificationsResponse saveSpecifications(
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
            @PathVariable UUID id,
            @RequestBody EquipmentSpecificationsRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        requireEquipment(organizationId, id);

        try {
            boolean hasDimensions =
                    request.lengthMm() != null
                            || request.widthMm() != null
                            || request.heightMm() != null;

            Dimensions dimensions = hasDimensions
                    ? new Dimensions(
                    requireValue(request.lengthMm(), "Length"),
                    requireValue(request.widthMm(), "Width"),
                    requireValue(request.heightMm(), "Height")
            )
                    : null;

            boolean hasWeightValues =
                    request.emptyWeightGrams() != null
                            || request.grossWeightRatingGrams() != null
                            || request.ratedPayloadCapacityGrams() != null;

            if (!request.weightSpecificationsPresent()
                    && hasWeightValues) {
                throw new IllegalArgumentException(
                        "Weight values require weight specifications"
                );
            }

            WeightSpecifications weights =
                    request.weightSpecificationsPresent()
                            ? new WeightSpecifications(
                            toWeight(request.emptyWeightGrams()),
                            toWeight(request.grossWeightRatingGrams()),
                            toWeight(request.ratedPayloadCapacityGrams())
                    )
                            : null;

            EquipmentSpecifications specifications =
                    new EquipmentSpecifications(dimensions, weights);

            equipmentRepository.saveSpecifications(
                    organizationId,
                    id,
                    specifications
            );

            return toSpecificationsResponse(specifications);

        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage(),
                    exception
            );
        }
    }

    @GetMapping("/{id}/capabilities")
    @Transactional(readOnly = true)
    public ResponseEntity<Set<EquipmentCapability>> findCapabilities(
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
            @PathVariable UUID id
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        requireEquipment(organizationId, id);

        return ResponseEntity.ok(
                equipmentRepository.findCapabilitiesByEquipmentId(
                        organizationId,
                        id
                )
        );
    }

    @PostMapping("/{id}/capabilities")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void addCapability(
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
            @PathVariable UUID id,
            @RequestBody EquipmentCapabilityRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        requireEquipment(organizationId, id);

        if (request == null || request.capability() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Equipment capability is required"
            );
        }

        try {
            equipmentRepository.insertCapability(
                    organizationId,
                    id,
                    request.capability()
            );
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Equipment already has this capability",
                    exception
            );
        }
    }

    @DeleteMapping("/{id}/capabilities/{capability}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void removeCapability(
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
            @PathVariable UUID id,
            @PathVariable EquipmentCapability capability
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        requireEquipment(organizationId, id);

        boolean removed = equipmentRepository.removeCapability(
                organizationId,
                id,
                capability
        );

        if (!removed) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Equipment capability not assigned"
            );
        }
    }

    @GetMapping("/{id}/configurations")
    @Transactional(readOnly = true)
    public ResponseEntity<List<EquipmentConfigurationResponse>> findConfigurations(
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
            @PathVariable UUID id
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        requireEquipment(organizationId, id);

        return ResponseEntity.ok(
                configurationRepository.findByEquipmentId(
                                organizationId,
                                id
                        )
                        .stream()
                        .map(EquipmentController::toConfigurationResponse)
                        .toList()
        );
    }

    @PostMapping("/{id}/configurations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public EquipmentConfigurationResponse createConfiguration(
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
            @PathVariable UUID id,
            @RequestBody EquipmentConfigurationRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        requireEquipment(organizationId, id);

        try {
            EquipmentConfiguration configuration =
                    new EquipmentConfiguration(
                            UUID.randomUUID(),
                            id,
                            request.name(),
                            request.active()
                    );

            configurationRepository.insert(
                    organizationId,
                    configuration
            );

            return toConfigurationResponse(configuration);

        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage(),
                    exception
            );
        }
    }

    @PutMapping("/{id}/configurations/{configurationId}")
    @Transactional
    public EquipmentConfigurationResponse updateConfiguration(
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
            @PathVariable UUID id,
            @PathVariable UUID configurationId,
            @RequestBody EquipmentConfigurationRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        EquipmentConfiguration configuration =
                requireConfiguration(
                        organizationId,
                        id,
                        configurationId
                );

        try {
            configuration.setName(request.name());

            if (request.active()) {
                configuration.activate();
            } else {
                configuration.deactivate();
            }

            boolean updated = configurationRepository.updateDetails(
                    organizationId,
                    configuration
            );

            if (!updated) {
                throw new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Configuration could not be updated"
                );
            }

            return toConfigurationResponse(configuration);

        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage(),
                    exception
            );
        }
    }

    @GetMapping("/{id}/configurations/{configurationId}/capabilities")
    @Transactional(readOnly = true)
    public ResponseEntity<Set<EquipmentCapability>> findConfigurationCapabilities(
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
            @PathVariable UUID id,
            @PathVariable UUID configurationId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        requireConfiguration(
                organizationId,
                id,
                configurationId
        );

        return ResponseEntity.ok(
                configurationRepository.findCapabilitiesByConfigurationId(
                        organizationId,
                        configurationId
                )
        );
    }

    @PostMapping("/{id}/configurations/{configurationId}/capabilities")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void addConfigurationCapability(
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
            @PathVariable UUID id,
            @PathVariable UUID configurationId,
            @RequestBody EquipmentCapabilityRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        requireConfiguration(
                organizationId,
                id,
                configurationId
        );

        if (request == null || request.capability() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Configuration capability is required"
            );
        }

        try {
            configurationRepository.insertCapability(
                    organizationId,
                    configurationId,
                    request.capability()
            );
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Configuration already has this capability",
                    exception
            );
        }
    }

    @DeleteMapping("/{id}/configurations/{configurationId}/capabilities/{capability}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void removeConfigurationCapability(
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
            @PathVariable UUID id,
            @PathVariable UUID configurationId,
            @PathVariable EquipmentCapability capability
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        requireConfiguration(
                organizationId,
                id,
                configurationId
        );

        boolean removed = configurationRepository.removeCapability(
                organizationId,
                configurationId,
                capability
        );

        if (!removed) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Configuration capability not assigned"
            );
        }
    }

    @PutMapping("/{id}/configurations/{configurationId}/weight-adjustment")
    @Transactional
    public EquipmentConfigurationResponse updateConfigurationWeightAdjustment(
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
            @PathVariable UUID id,
            @PathVariable UUID configurationId,
            @RequestBody ConfigurationWeightAdjustmentRequest request
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        MANAGE_EQUIPMENT
                );

        EquipmentConfiguration configuration =
                requireConfiguration(
                        organizationId,
                        id,
                        configurationId
                );

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Weight adjustment request is required"
            );
        }

        if (request.grams() == null) {
            configuration.removeWeightAdjustment();
        } else {
            configuration.updateWeightAdjustment(
                    new ConfigurationWeightAdjustment(
                            request.grams()
                    )
            );
        }

        boolean updated =
                configurationRepository.updateWeightAdjustment(
                        organizationId,
                        configuration
                );

        if (!updated) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Configuration could not be updated"
            );
        }

        return toConfigurationResponse(configuration);
    }

    @GetMapping("/{id}/configurations/{configurationId}/operating-weights")
    @Transactional(readOnly = true)
    public OperatingWeightsResponse getConfigurationOperatingWeights(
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
            @PathVariable UUID id,
            @PathVariable UUID configurationId
    ) {

        UUID organizationId =
                authorizationService.requirePermission(
                        principal,
                        requestedOrganizationId,
                        requestedSandboxSessionId,
                        READ_OPERATIONAL_DATA
                );

        Equipment equipment = requireEquipment(
                organizationId,
                id
        );

        EquipmentConfiguration configuration =
                configurationRepository.findById(
                                organizationId,
                                configurationId
                        )
                        .filter(item ->
                                item.getEquipmentId().equals(id)
                        )
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Configuration not found for this equipment"
                        ));

        EquipmentSpecifications specifications =
                equipmentRepository.findSpecificationsByEquipmentId(
                                organizationId,
                                id
                        )
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.UNPROCESSABLE_ENTITY,
                                "Equipment specifications are not available"
                        ));

        equipment.updateSpecifications(specifications);

        try {
            Weight effectiveEmptyWeight =
                    EquipmentWeightResolver.resolveEmptyWeight(
                            equipment,
                            configuration
                    );

            Weight availablePayload =
                    EquipmentWeightResolver.resolveAvailablePayload(
                            equipment,
                            configuration
                    );

            return new OperatingWeightsResponse(
                    id,
                    configurationId,
                    effectiveEmptyWeight.grams(),
                    availablePayload.grams()
            );

        } catch (IllegalStateException | IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    exception.getMessage(),
                    exception
            );
        }
    }

    private Equipment requireEquipment(
            UUID organizationId,
            UUID equipmentId
    ) {

        return equipmentRepository.findIdentityById(
                        organizationId,
                        equipmentId
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Equipment not found"
                ));
    }

    private EquipmentConfiguration requireConfiguration(
            UUID organizationId,
            UUID equipmentId,
            UUID configurationId
    ) {

        requireEquipment(
                organizationId,
                equipmentId
        );

        return configurationRepository.findById(
                        organizationId,
                        configurationId
                )
                .filter(configuration ->
                        equipmentId.equals(configuration.getEquipmentId())
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Configuration not found for this equipment"
                ));
    }

    private static EquipmentResponse toResponse(Equipment equipment) {
        return new EquipmentResponse(
                equipment.getId(),
                equipment.getName(),
                equipment.getCategory(),
                equipment.getVin()
        );
    }

    private static EquipmentConfigurationResponse toConfigurationResponse(
            EquipmentConfiguration configuration
    ) {
        return new EquipmentConfigurationResponse(
                configuration.getId(),
                configuration.getEquipmentId(),
                configuration.getName(),
                configuration.isActive(),
                configuration.getWeightAdjustment() == null
                        ? null
                        : configuration.getWeightAdjustment().grams()
        );
    }

    private static EquipmentSpecificationsResponse toSpecificationsResponse(
            EquipmentSpecifications specifications
    ) {

        Dimensions dimensions = specifications.exteriorDimensions();
        WeightSpecifications weights = specifications.weightSpecifications();

        return new EquipmentSpecificationsResponse(
                dimensions == null ? null : dimensions.lengthMm(),
                dimensions == null ? null : dimensions.widthMm(),
                dimensions == null ? null : dimensions.heightMm(),
                weights != null,
                weights == null ? null : gramsOrNull(weights.emptyWeight()),
                weights == null ? null : gramsOrNull(weights.grossWeightRating()),
                weights == null ? null : gramsOrNull(weights.ratedPayloadCapacity())
        );
    }

    private static Long gramsOrNull(Weight weight) {
        return weight == null ? null : weight.grams();
    }

    private static Weight toWeight(Long grams) {
        return grams == null ? null : new Weight(grams);
    }

    private static long requireValue(Long value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(
                    name + " is required when dimensions are provided"
            );
        }

        return value;
    }

    public record EquipmentRegistrationRequest(
            String name,
            EquipmentCategory category,
            String vin
    ) {}

    public record EquipmentResponse(
            UUID id,
            String name,
            EquipmentCategory category,
            String vin
    ) {}

    public record EquipmentSpecificationsResponse(
            Long lengthMm,
            Long widthMm,
            Long heightMm,
            boolean weightSpecificationsPresent,
            Long emptyWeightGrams,
            Long grossWeightRatingGrams,
            Long ratedPayloadCapacityGrams
    ) {}

    public record EquipmentSpecificationsRequest(
            Long lengthMm,
            Long widthMm,
            Long heightMm,
            boolean weightSpecificationsPresent,
            Long emptyWeightGrams,
            Long grossWeightRatingGrams,
            Long ratedPayloadCapacityGrams
    ) {}

    public record EquipmentCapabilityRequest(
            EquipmentCapability capability
    ) {}

    public record EquipmentConfigurationResponse(
            UUID id,
            UUID equipmentId,
            String name,
            boolean active,
            Long weightAdjustmentGrams
    ) {}

    public record EquipmentConfigurationRequest(
            String name,
            boolean active
    ) {}

    public record ConfigurationWeightAdjustmentRequest(
            Long grams
    ) {}

    public record OperatingWeightsResponse(
            UUID equipmentId,
            UUID configurationId,
            long effectiveEmptyWeightGrams,
            long availablePayloadGrams
    ) {}
}