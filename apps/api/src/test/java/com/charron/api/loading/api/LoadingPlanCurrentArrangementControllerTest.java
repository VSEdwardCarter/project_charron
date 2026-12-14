package com.charron.api.loading.api;

import com.charron.api.loading.application.LoadingPlanArrangementFreshnessService;
import com.charron.api.loading.application.LoadingPlanArrangementService;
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

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LoadingPlanCurrentArrangementControllerTest {

    private LoadingPlanArrangementService arrangementService;
    private LoadingPlanArrangementFreshnessService freshnessService;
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
    private LoadingPlanArrangement arrangement;

    @BeforeEach
    void setUp() {
        arrangementService = mock(LoadingPlanArrangementService.class);
        freshnessService = mock(LoadingPlanArrangementFreshnessService.class);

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
                        new LoadingPlanCurrentArrangementController(
                                arrangementService,
                                freshnessService,
                                authorizationService
                        )
                )
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new LoadingPlanExceptionHandler())
                .build();

        planId = UUID.randomUUID();
        UUID cargoSpaceId = UUID.randomUUID();

        arrangement = LoadingPlanArrangement.create(
                planId,
                """
                {"cargoSpaceId":"%s","cargo":[]}
                """.formatted(cargoSpaceId),
                """
                {
                  "cargoSpaceId":"%s",
                  "status":"VALID",
                  "reason":"Cargo positioned",
                  "placements":[]
                }
                """.formatted(cargoSpaceId),
                "VALID"
        );
    }

    @Test
    void returnsCurrentArrangement() throws Exception {
        when(arrangementService.findByLoadingPlanId(organizationId, planId))
                .thenReturn(Optional.of(arrangement));

        when(freshnessService.isCurrent(organizationId, arrangement))
                .thenReturn(true);

        mockMvc.perform(
                        get("/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/current", organizationId, planId)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loadingPlanId")
                        .value(planId.toString()))
                .andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.previewSnapshot").isString());

        verify(freshnessService).isCurrent(organizationId, arrangement);
    }

    @Test
    void returns409ForOutdatedArrangement() throws Exception {
        when(arrangementService.findByLoadingPlanId(organizationId, planId))
                .thenReturn(Optional.of(arrangement));

        when(freshnessService.isCurrent(organizationId, arrangement))
                .thenReturn(false);

        mockMvc.perform(
                        get("/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/current", organizationId, planId)
                )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error")
                        .value(org.hamcrest.Matchers.containsString("outdated")));
    }

    @Test
    void returns404WhenNoArrangementExists() throws Exception {
        when(arrangementService.findByLoadingPlanId(organizationId, planId))
                .thenReturn(Optional.empty());

        mockMvc.perform(
                        get("/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/current", organizationId, planId)
                )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value(org.hamcrest.Matchers.containsString(
                                "No saved arrangement"
                        )));

        verifyNoInteractions(freshnessService);
    }

    @Test
    void returns400ForMalformedPlanId() throws Exception {
        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/loading-plans/{planId}/arrangement/current",
                                organizationId, "invalid-uuid"
                        )
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(arrangementService, freshnessService);
    }
}
