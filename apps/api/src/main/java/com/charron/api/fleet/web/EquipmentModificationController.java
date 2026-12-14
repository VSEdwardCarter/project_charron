package com.charron.api.fleet.web;

import com.charron.api.fleet.application.EquipmentModificationRecordingService;
import com.charron.api.fleet.application.EquipmentModificationRemovalService;
import com.charron.api.fleet.application.EquipmentModificationRepository;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.EquipmentModification;
import com.charron.api.fleet.domain.EquipmentModificationEvent;
import com.charron.api.fleet.domain.EquipmentModificationType;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.*;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/equipment/{equipmentId}/modifications",
        "/api/sandbox/workspaces/{sessionId}/operations/equipment/{equipmentId}/modifications"
})
public class EquipmentModificationController {

    private final EquipmentRepository equipmentRepository;
    private final EquipmentModificationRecordingService recordingService;
    private final EquipmentModificationRepository modificationRepository;
    private final EquipmentModificationRemovalService removalService;
    private final OperationalAuthorizationService authorizationService;

    public EquipmentModificationController(
            EquipmentRepository equipmentRepository,
            EquipmentModificationRecordingService recordingService,
            EquipmentModificationRepository modificationRepository,
            EquipmentModificationRemovalService removalService,
            OperationalAuthorizationService authorizationService
    ) {
        this.equipmentRepository = equipmentRepository;
        this.recordingService = recordingService;
        this.modificationRepository = modificationRepository;
        this.removalService = removalService;
        this.authorizationService = authorizationService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ModificationResponse record(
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
            @RequestBody RecordModificationRequest request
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

        if (request == null
                || request.type() == null
                || request.description() == null
                || request.description().isBlank()
                || request.effectiveAt() == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Type, description, and effectiveAt are required"
            );
        }

        Instant recordedAt = Instant.now();

        EquipmentModification modification =
                new EquipmentModification(
                        UUID.randomUUID(),
                        equipmentId,
                        null,
                        request.type(),
                        request.description(),
                        request.effectiveAt(),
                        recordedAt
                );

        EquipmentModificationEvent event =
                recordingService.record(
                        organizationId,
                        modification
                );

        return new ModificationResponse(
                modification.id(),
                modification.equipmentId(),
                modification.type(),
                modification.description(),
                modification.effectiveAt(),
                modification.recordedAt(),
                event.id()
        );
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<EquipmentModification> findAll(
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

        return modificationRepository.findByEquipmentId(
                organizationId,
                equipmentId
        );
    }

    @PostMapping("/{modificationId}/remove")
    @Transactional
    public EquipmentModificationEvent remove(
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
            @PathVariable UUID modificationId,
            @RequestBody RemoveModificationRequest request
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

        EquipmentModification modification =
                modificationRepository.findById(
                                organizationId,
                                modificationId
                        )
                        .filter(item ->
                                equipmentId.equals(item.equipmentId())
                        )
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Modification not found for this equipment"
                        ));

        if (request == null || request.effectiveAt() == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Removal effectiveAt is required"
            );
        }

        if (modification.removedAt() != null) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Modification is already removed"
            );
        }

        if (request.effectiveAt().isBefore(
                modification.effectiveAt()
        )) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Removal cannot precede modification effective date"
            );
        }

        try {

            return removalService.remove(
                    organizationId,
                    modificationId,
                    request.effectiveAt()
            );

        } catch (IllegalStateException exception) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    exception.getMessage(),
                    exception
            );
        }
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

    public record RecordModificationRequest(
            EquipmentModificationType type,
            String description,
            Instant effectiveAt
    ) {}

    public record ModificationResponse(
            UUID id,
            UUID equipmentId,
            EquipmentModificationType type,
            String description,
            Instant effectiveAt,
            Instant recordedAt,
            UUID eventId
    ) {}

    public record RemoveModificationRequest(
            Instant effectiveAt
    ) {}
}