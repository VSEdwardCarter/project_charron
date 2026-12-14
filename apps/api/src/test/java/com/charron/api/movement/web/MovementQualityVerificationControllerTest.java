package com.charron.api.movement.web;

import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import org.junit.jupiter.api.AfterEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import com.charron.api.movement.application.ManifestFreshnessConflictException;
import com.charron.api.movement.application.ManifestLifecycleConflictException;
import com.charron.api.movement.application.ManifestNotFoundException;
import com.charron.api.movement.application.MovementQualityVerificationService;
import com.charron.api.movement.application.MovementQualityVerificationService.VerificationStatus;
import com.charron.api.movement.application.QualityVerificationContext;
import com.charron.api.movement.application.QualityVerificationRevisionConflictException;
import com.charron.api.movement.domain.ManifestFreshnessAssessment;
import com.charron.api.movement.domain.ManifestFreshnessStatus;
import com.charron.api.movement.domain.MovementQualityVerification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MovementQualityVerificationControllerTest {

    private final UUID organizationId = UUID.randomUUID();
    private final OperationalAuthorizationService authorizationService =
            mock(OperationalAuthorizationService.class);
    @AfterEach
    void clearSecurityContext() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }


    private static final long EXPECTED_REVISION = 5L;

    private MovementQualityVerificationService service;

    private MockMvc mockMvc;

    private final UUID movementId = UUID.randomUUID();

    private final UUID manifestId = UUID.randomUUID();

    private final UUID reviewerId = UUID.randomUUID();

    private final UUID verificationId = UUID.randomUUID();

    private final Instant verifiedAt =
            Instant.parse("2026-11-25T20:00:00Z");

    private String endpoint;

    @BeforeEach
    void setUp() {

        service = mock(
                MovementQualityVerificationService.class
        );

        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        new CharronNativePrincipal(reviewerId), null, List.of()));

        TenantContextHolder.establish(
                new TenantContext(
                        reviewerId,
                        organizationId,
                        UUID.randomUUID(),
                        OrganizationRole.OWNER,
                        java.util.EnumSet.allOf(
                                OrganizationPermission.class
                        )
                )
        );

        when(authorizationService.requirePermission(
                any(CharronNativePrincipal.class),
                eq(organizationId),
                isNull(),
                any(OrganizationPermission.class)
        )).thenReturn(organizationId);

        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        new MovementQualityVerificationController(
                                service, authorizationService
                        )
                )
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();

        endpoint = "/api/organizations/" + organizationId + "/movements/"
                + movementId
                + "/manifests/"
                + manifestId
                + "/quality-verifications";
    }

    @Test
    void returnsVerificationHistory() throws Exception {

        when(service.getHistory(organizationId, movementId, manifestId))
                .thenReturn(List.of(completedVerification()));

        mockMvc.perform(get(endpoint))

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.length()").value(1))

                .andExpect(jsonPath("$[0].id")
                        .value(verificationId.toString()))

                .andExpect(jsonPath("$[0].manifestId")
                        .value(manifestId.toString()))

                .andExpect(jsonPath("$[0].reviewerId")
                        .value(reviewerId.toString()))

                .andExpect(jsonPath(
                        "$[0].cargoReconciliationVerified"
                ).value(true))

                .andExpect(jsonPath("$[0].remarks")
                        .value("Inspection completed"));

        verify(service).getHistory(organizationId, movementId, manifestId);
    }

    @Test
    void returnsEmptyVerificationHistory() throws Exception {

        when(service.getHistory(organizationId, movementId, manifestId))
                .thenReturn(List.of());

        mockMvc.perform(get(endpoint))

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest
    @EnumSource(VerificationStatus.class)
    void returnsVerificationStatus(
            VerificationStatus verificationStatus
    ) throws Exception {

        when(service.getVerificationStatus(
                organizationId, movementId,
                manifestId
        )).thenReturn(verificationStatus);

        mockMvc.perform(
                        get(endpoint + "/status")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value(verificationStatus.name()));

        verify(service).getVerificationStatus(
                organizationId, movementId,
                manifestId
        );
    }

    @Test
    void returnsNotFoundForUnknownManifestStatus()
            throws Exception {

        when(service.getVerificationStatus(
                organizationId, movementId,
                manifestId
        )).thenThrow(
                new ManifestNotFoundException(manifestId)
        );

        mockMvc.perform(
                        get(endpoint + "/status")
                )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("MANIFEST_NOT_FOUND"));

        verify(service).getVerificationStatus(
                organizationId, movementId,
                manifestId
        );
    }

    @Test
    void returnsVerificationReviewContext() throws Exception {

        when(service.getReviewContext(
                organizationId, movementId,
                manifestId
        )).thenReturn(
                new QualityVerificationContext(
                        movementId,
                        manifestId,
                        EXPECTED_REVISION,
                        VerificationStatus.VERIFICATION_REQUIRED
                )
        );

        mockMvc.perform(
                        get(endpoint + "/context")
                )
                .andExpect(status().isOk())

                .andExpect(jsonPath("$.movementId")
                        .value(movementId.toString()))

                .andExpect(jsonPath("$.manifestId")
                        .value(manifestId.toString()))

                .andExpect(jsonPath("$.operationalRevision")
                        .value(5))

                .andExpect(jsonPath("$.status")
                        .value("VERIFICATION_REQUIRED"));

        verify(service).getReviewContext(
                organizationId, movementId,
                manifestId
        );
    }

    @Test
    void createsCompletedVerification() throws Exception {

        when(service.complete(
                organizationId, movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        )).thenReturn(completedVerification());

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )

                .andExpect(status().isCreated())

                .andExpect(jsonPath("$.id")
                        .value(verificationId.toString()))

                .andExpect(jsonPath("$.manifestId")
                        .value(manifestId.toString()))

                .andExpect(jsonPath("$.reviewerId")
                        .value(reviewerId.toString()))

                .andExpect(jsonPath(
                        "$.equipmentAssignmentVerified"
                ).value(true))

                .andExpect(jsonPath(
                        "$.equipmentInspectionCompleted"
                ).value(true))

                .andExpect(jsonPath(
                        "$.cargoReconciliationVerified"
                ).value(true))

                .andExpect(jsonPath(
                        "$.loadingArrangementVerified"
                ).value(true))

                .andExpect(jsonPath(
                        "$.cargoSecurementVerified"
                ).value(true))

                .andExpect(jsonPath(
                        "$.documentationVerified"
                ).value(true));

        verify(service).complete(
                organizationId, movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "equipmentAssignmentVerified",
            "equipmentInspectionCompleted",
            "cargoReconciliationVerified",
            "loadingArrangementVerified",
            "cargoSecurementVerified",
            "documentationVerified"
    })
    void rejectsIncompleteVerification(
            String incompleteField
    ) throws Exception {

        String request = validRequest().replace(
                "\"" + incompleteField + "\": true",
                "\"" + incompleteField + "\": false"
        );

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(request)
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void usesAuthenticatedReviewerWhenIdentityIsMissing()
            throws Exception {

        when(service.complete(
                organizationId,
                movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        )).thenReturn(completedVerification());

        String request = validRequest().replace(
                "\"" + reviewerId + "\"",
                "null"
        );

        mockMvc.perform(
                        post(endpoint)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request)
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewerId")
                        .value(reviewerId.toString()));

        verify(service).complete(
                organizationId,
                movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        );
    }

    @Test
    void preventsReviewerIdentitySpoofing()
            throws Exception {

        UUID spoofedIdentity = UUID.randomUUID();

        when(service.complete(
                organizationId,
                movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        )).thenReturn(completedVerification());

        String request = validRequest().replace(
                reviewerId.toString(),
                spoofedIdentity.toString()
        );

        mockMvc.perform(
                        post(endpoint)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request)
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewerId")
                        .value(reviewerId.toString()));

        verify(service).complete(
                organizationId,
                movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        );
    }

    @Test
    void rejectsMissingExpectedRevision() throws Exception {

        String request = validRequest().replace(
                "\"expectedOperationalRevision\": 5,",
                ""
        );

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(request)
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsNegativeExpectedRevision() throws Exception {

        String request = validRequest().replace(
                "\"expectedOperationalRevision\": 5",
                "\"expectedOperationalRevision\": -1"
        );

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(request)
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsMalformedRequest() throws Exception {

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("{invalid-json")
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void returnsNotFoundForUnknownManifest() throws Exception {

        when(service.getHistory(organizationId, movementId, manifestId))
                .thenThrow(
                        new ManifestNotFoundException(manifestId)
                );

        mockMvc.perform(get(endpoint))

                .andExpect(status().isNotFound())

                .andExpect(jsonPath("$.code")
                        .value("MANIFEST_NOT_FOUND"));
    }

    @Test
    void returnsNotFoundWhenCompletingUnknownManifest()
            throws Exception {

        when(service.complete(
                organizationId, movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        )).thenThrow(
                new ManifestNotFoundException(manifestId)
        );

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )

                .andExpect(status().isNotFound())

                .andExpect(jsonPath("$.code")
                        .value("MANIFEST_NOT_FOUND"));
    }

    @Test
    void returnsConflictForInvalidManifestLifecycle()
            throws Exception {

        when(service.complete(
                organizationId, movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        )).thenThrow(
                new ManifestLifecycleConflictException(
                        manifestId,
                        "Quality verification requires an issued manifest"
                )
        );

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )

                .andExpect(status().isConflict())

                .andExpect(jsonPath("$.code")
                        .value("MANIFEST_LIFECYCLE_CONFLICT"));
    }

    @Test
    void returnsConflictForStaleManifest() throws Exception {

        ManifestFreshnessAssessment freshness =
                mock(ManifestFreshnessAssessment.class);

        when(freshness.manifestId())
                .thenReturn(manifestId);

        when(freshness.status())
                .thenReturn(ManifestFreshnessStatus.STALE);

        when(freshness.changes())
                .thenReturn(Set.of());

        when(freshness.reason())
                .thenReturn("Operational data has changed");

        ManifestFreshnessConflictException exception =
                new ManifestFreshnessConflictException(freshness);

        when(service.complete(
                organizationId, movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        )).thenThrow(exception);

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("MANIFEST_FRESHNESS_CONFLICT"));
    }

    @Test
    void returnsConflictForChangedOperationalRevision()
            throws Exception {

        when(service.complete(
                organizationId, movementId,
                manifestId,
                reviewerId,
                EXPECTED_REVISION,
                true, true, true,
                true, true, true,
                "Inspection completed"
        )).thenThrow(
                new QualityVerificationRevisionConflictException(
                        movementId,
                        EXPECTED_REVISION,
                        EXPECTED_REVISION + 1
                )
        );

        mockMvc.perform(
                        post(endpoint)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )

                .andExpect(status().isConflict())

                .andExpect(jsonPath("$.code")
                        .value("OPERATIONAL_REVISION_CHANGED"));
    }

    private MovementQualityVerification completedVerification() {

        return new MovementQualityVerification(
                verificationId,
                manifestId,
                reviewerId,
                true, true, true,
                true, true, true,
                verifiedAt,
                "Inspection completed"
        );
    }

    private String validRequest() {

        return """
                {
                    "reviewerId": "%s",
                    "expectedOperationalRevision": %d,
                    "equipmentAssignmentVerified": true,
                    "equipmentInspectionCompleted": true,
                    "cargoReconciliationVerified": true,
                    "loadingArrangementVerified": true,
                    "cargoSecurementVerified": true,
                    "documentationVerified": true,
                    "remarks": "Inspection completed"
                }
                """.formatted(reviewerId, EXPECTED_REVISION);
    }
}
