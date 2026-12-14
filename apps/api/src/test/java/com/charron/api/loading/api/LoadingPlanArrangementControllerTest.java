package com.charron.api.loading.api;

import com.charron.api.loading.application.InvalidLoadingPlanException;
import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;
import com.charron.api.loading.application.LoadingPlanArrangementService;
import com.charron.api.loading.application.LoadingPlanNotFoundException;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LoadingPlanArrangementControllerTest {

    private LoadingPlanArrangementGenerationService generationService;
    private LoadingPlanArrangementService arrangementService;
    private MockMvc mockMvc;
    private final UUID organizationId = UUID.randomUUID();
    private final CharronNativePrincipal principal =
            new CharronNativePrincipal(UUID.randomUUID());
    private final OperationalAuthorizationService authorizationService =
            new OperationalAuthorizationService();

    @AfterEach
    void clearSecurityContext() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    private UUID planId;
    private UUID cargoSpaceId;
    private LoadingPlanArrangement arrangement;

    @BeforeEach
    void setUp() {
        generationService =
                mock(LoadingPlanArrangementGenerationService.class);

        arrangementService =
                mock(LoadingPlanArrangementService.class);

        TenantContextHolder.establish(
                new TenantContext(
                        principal.getUserId(),
                        organizationId,
                        UUID.randomUUID(),
                        OrganizationRole.OPERATOR,
                        Set.of(
                                OrganizationPermission.READ_OPERATIONAL_DATA,
                                OrganizationPermission.MANAGE_LOADING_PLANS
                        )
                )
        );

        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        principal, null, List.of()
                )
        );

        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        new LoadingPlanArrangementController(
                                generationService,
                                arrangementService,
                                authorizationService
                        )
                )
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new LoadingPlanExceptionHandler())
                .build();

        planId = UUID.randomUUID();
        cargoSpaceId = UUID.randomUUID();

        String requestSnapshot = """
                {
                  "cargoSpaceId": "%s",
                  "cargo": []
                }
                """.formatted(cargoSpaceId);

        String previewSnapshot = """
                {
                  "cargoSpaceId": "%s",
                  "status": "VALID",
                  "reason": "Cargo positioned",
                  "placements": []
                }
                """.formatted(cargoSpaceId);

        arrangement = LoadingPlanArrangement.create(
                planId,
                requestSnapshot,
                previewSnapshot,
                "VALID"
        );
    }

    @Test
    void generatesAndSavesArrangement() throws Exception {
        when(generationService.generateAndSave(organizationId, planId))
                .thenReturn(arrangement);

        mockMvc.perform(
                        post(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/generate",
                                organizationId, planId
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loadingPlanId")
                        .value(planId.toString()))
                .andExpect(jsonPath("$.formatVersion").value(1))
                .andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.requestSnapshot").isString())
                .andExpect(jsonPath("$.previewSnapshot").isString());

        verify(generationService).generateAndSave(organizationId, planId);
    }

    @Test
    void retrievesSavedArrangement() throws Exception {
        when(arrangementService.findByLoadingPlanId(organizationId, planId))
                .thenReturn(Optional.of(arrangement));

        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement",
                                organizationId, planId
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loadingPlanId")
                        .value(planId.toString()))
                .andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.savedAt").exists());

        verify(arrangementService).findByLoadingPlanId(organizationId, planId);
    }

    @Test
    void returns404WhenArrangementDoesNotExist() throws Exception {
        when(arrangementService.findByLoadingPlanId(organizationId, planId))
                .thenReturn(Optional.empty());

        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement",
                                organizationId, planId
                        )
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void returns404WhenLoadingPlanDoesNotExist() throws Exception {
        when(arrangementService.findByLoadingPlanId(organizationId, planId))
                .thenThrow(new LoadingPlanNotFoundException(
                        "Loading plan does not exist"
                ));

        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement",
                                organizationId, planId
                        )
                )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value("Loading plan does not exist"));
    }

    @Test
    void rejectsGenerationWithoutAssignedCargo() throws Exception {
        when(generationService.generateAndSave(organizationId, planId))
                .thenThrow(new InvalidLoadingPlanException(
                        "Add cargo to the loading plan before generating an arrangement"
                ));

        mockMvc.perform(
                        post(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/generate",
                                organizationId, planId
                        )
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value(
                                "Add cargo to the loading plan before generating an arrangement"
                        ));
    }

    @Test
    void returns404WhenGeneratingForUnknownPlan() throws Exception {
        when(generationService.generateAndSave(organizationId, planId))
                .thenThrow(new LoadingPlanNotFoundException(
                        "Loading plan does not exist"
                ));

        mockMvc.perform(
                        post(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/generate",
                                organizationId, planId
                        )
                )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value("Loading plan does not exist"));
    }

    @Test
    void rejectsInvalidPlanId() throws Exception {
        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement",
                                organizationId, "not-a-uuid"
                        )
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(arrangementService);
    }

    @Test
    void preservesInvalidEngineResult() throws Exception {
        LoadingPlanArrangement invalidArrangement =
                LoadingPlanArrangement.create(
                        planId,
                        arrangement.requestSnapshot(),
                        """
                        {
                          "status": "INVALID",
                          "reason": "Cargo placement failed",
                          "placements": []
                        }
                        """,
                        "INVALID"
                );

        when(generationService.generateAndSave(organizationId, planId))
                .thenReturn(invalidArrangement);

        mockMvc.perform(
                        post(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/generate",
                                organizationId, planId
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID"));

        verify(generationService).generateAndSave(organizationId, planId);
    }
}
