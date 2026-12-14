package com.charron.api.fleet.web;

import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.application.VinDecodeSnapshot;
import com.charron.api.fleet.application.VinDecodeSnapshotRepository;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

import static com.charron.api.security.organization.domain.OrganizationPermission.READ_OPERATIONAL_DATA;

@RestController
@RequestMapping({
        "/api/organizations/{organizationId}/equipment/{equipmentId}/vin-decodes",
        "/api/sandbox/workspaces/{sessionId}/operations/equipment/{equipmentId}/vin-decodes"
})
public class EquipmentVinDecodeController {

    private final EquipmentRepository equipmentRepository;
    private final VinDecodeSnapshotRepository snapshotRepository;
    private final OperationalAuthorizationService authorizationService;

    public EquipmentVinDecodeController(
            EquipmentRepository equipmentRepository,
            VinDecodeSnapshotRepository snapshotRepository,
            OperationalAuthorizationService authorizationService
    ) {
        this.equipmentRepository = equipmentRepository;
        this.snapshotRepository = snapshotRepository;
        this.authorizationService = authorizationService;
    }

    @GetMapping("/latest")
    @Transactional(readOnly = true)
    public ResponseEntity<VinDecodeSnapshot> findLatest(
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

        if (equipmentRepository.findIdentityById(
                organizationId,
                equipmentId
        ).isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        return snapshotRepository
                .findLatestByEquipmentId(
                        organizationId,
                        equipmentId
                )
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}