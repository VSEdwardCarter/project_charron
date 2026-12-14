package com.charron.api.loading.web;

import com.charron.api.loading.application.LoadingPreviewService;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoadingPreviewControllerTest {

    @AfterEach
    void clearTenantContext() {

        TenantContextHolder.clear();
    }

    @Test
    void delegatesPreviewRequestToService() {
        LoadingPreviewService service =
                mock(LoadingPreviewService.class);

        var authorizationService = new OperationalAuthorizationService();
        var principal = new CharronNativePrincipal(UUID.randomUUID());
        UUID organizationId = UUID.randomUUID();

        TenantContextHolder.establish(
                new TenantContext(
                        principal.getUserId(),
                        organizationId,
                        UUID.randomUUID(),
                        OrganizationRole.OPERATOR,
                        Set.of(
                                OrganizationPermission.MANAGE_LOADING_PLANS
                        )
                )
        );

        LoadingPreviewController controller =
                new LoadingPreviewController(service, authorizationService);

        UUID cargoSpaceId = UUID.randomUUID();

        LoadingPreviewRequest request =
                new LoadingPreviewRequest(
                        cargoSpaceId,
                        List.of(
                                new LoadingPreviewRequest.CargoItem(
                                        UUID.randomUUID(),
                                        "Generator",
                                        1,
                                        1200,
                                        800,
                                        1000,
                                        150000L
                                )
                        )
                );

        LoadingPreviewResponse expected =
                new LoadingPreviewResponse(
                        cargoSpaceId,
                        "VALID",
                        "Loading plan passed validation",
                        List.of()
                );

        when(service.preview(organizationId, request)).thenReturn(expected);

        LoadingPreviewResponse actual =
                controller.preview(organizationId, null, principal, request);

        assertSame(expected, actual);
        verify(service).preview(organizationId, request);
        verifyNoMoreInteractions(service);
    }
}
