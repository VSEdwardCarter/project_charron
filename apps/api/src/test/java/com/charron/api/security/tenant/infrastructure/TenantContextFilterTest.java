package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import jakarta.servlet.ServletException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TenantContextFilterTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private OrganizationAuthorizationService authorizationService;

    private TenantContextFilter filter;

    private CharronPrincipal principal;

    private TenantContext tenantContext;

    @BeforeEach
    void setUp() {

        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();

        authorizationService =
                mock(OrganizationAuthorizationService.class);

        filter = new TenantContextFilter(
                authorizationService
        );

        principal = () -> USER_ID;

        tenantContext = new TenantContext(
                USER_ID,
                ORGANIZATION_ID,
                UUID.randomUUID(),
                OrganizationRole.VIEWER,
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void nonOrganizationRequestContinuesWithoutContext()
            throws Exception {

        var request = new MockHttpServletRequest(
                "GET",
                "/api/auth/session"
        );

        var response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (req, res) -> assertTrue(
                        TenantContextHolder.current().isEmpty()
                )
        );

        verifyNoInteractions(authorizationService);
    }

    @Test
    void authorizedRequestEstablishesAndClearsContext()
            throws Exception {

        authenticate();

        authorize(ORGANIZATION_ID, tenantContext);

        filter.doFilter(
                organizationRequest(ORGANIZATION_ID),
                new MockHttpServletResponse(),
                (req, res) -> assertEquals(
                        tenantContext,
                        TenantContextHolder.requireContext()
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        verify(authorizationService)
                .requireTenantContext(
                        principal,
                        ORGANIZATION_ID
                );
    }

    @Test
    void invalidOrganizationIdentifierIsRejected()
            throws Exception {

        authenticate();

        var request = new MockHttpServletRequest(
                "GET",
                "/api/organizations/invalid/equipment"
        );

        var response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (req, res) -> fail(
                        "Invalid organization request continued"
                )
        );

        assertEquals(400, response.getStatus());

        assertEquals(
                "no-store",
                response.getHeader("Cache-Control")
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        verifyNoInteractions(authorizationService);
    }

    @Test
    void unauthenticatedOrganizationRequestIsRejected() {

        assertThrows(
                AccessDeniedException.class,
                () -> filter.doFilter(
                        organizationRequest(ORGANIZATION_ID),
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Unauthenticated request continued"
                        )
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        verifyNoInteractions(authorizationService);
    }

    @Test
    void unsupportedPrincipalIsRejected() {

        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "unsupported-principal",
                                null,
                                List.of()
                        )
                );

        assertThrows(
                AccessDeniedException.class,
                () -> filter.doFilter(
                        organizationRequest(ORGANIZATION_ID),
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Unsupported principal continued"
                        )
                )
        );

        verifyNoInteractions(authorizationService);
    }

    @Test
    void unauthorizedMembershipIsRejected() {

        authenticate();

        when(authorizationService.requireTenantContext(
                principal,
                ORGANIZATION_ID
        )).thenThrow(
                new AccessDeniedException(
                        "Organization access denied"
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> filter.doFilter(
                        organizationRequest(ORGANIZATION_ID),
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Unauthorized request continued"
                        )
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void contextIsClearedWhenDownstreamExecutionFails() {

        authenticate();

        authorize(ORGANIZATION_ID, tenantContext);

        assertThrows(
                ServletException.class,
                () -> filter.doFilter(
                        organizationRequest(ORGANIZATION_ID),
                        new MockHttpServletResponse(),
                        (req, res) -> {

                            assertEquals(
                                    tenantContext,
                                    TenantContextHolder.requireContext()
                            );

                            throw new ServletException(
                                    "Simulated downstream failure"
                            );
                        }
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void unexpectedExistingContextIsRejectedAndCleared() {

        TenantContextHolder.establish(tenantContext);

        assertThrows(
                IllegalStateException.class,
                () -> filter.doFilter(
                        organizationRequest(ORGANIZATION_ID),
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Request continued with stale context"
                        )
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        verifyNoInteractions(authorizationService);
    }

    @Test
    void sequentialRequestsCanUseDifferentOrganizations()
            throws Exception {

        authenticate();

        UUID secondOrganizationId = UUID.randomUUID();

        TenantContext secondContext = new TenantContext(
                USER_ID,
                secondOrganizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of(OrganizationPermission.values())
        );

        authorize(ORGANIZATION_ID, tenantContext);
        authorize(secondOrganizationId, secondContext);

        filter.doFilter(
                organizationRequest(ORGANIZATION_ID),
                new MockHttpServletResponse(),
                (req, res) -> assertEquals(
                        tenantContext,
                        TenantContextHolder.requireContext()
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        filter.doFilter(
                organizationRequest(secondOrganizationId),
                new MockHttpServletResponse(),
                (req, res) -> assertEquals(
                        secondContext,
                        TenantContextHolder.requireContext()
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void supportsApplicationContextPath()
            throws Exception {

        authenticate();

        authorize(ORGANIZATION_ID, tenantContext);

        var request = new MockHttpServletRequest(
                "GET",
                "/charron/api/organizations/"
                        + ORGANIZATION_ID
                        + "/equipment"
        );

        request.setContextPath("/charron");

        filter.doFilter(
                request,
                new MockHttpServletResponse(),
                (req, res) -> assertEquals(
                        tenantContext,
                        TenantContextHolder.requireContext()
                )
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    private void authenticate() {

        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                principal,
                                null,
                                List.of()
                        )
                );
    }

    private void authorize(
            UUID organizationId,
            TenantContext context
    ) {

        when(authorizationService.requireTenantContext(
                principal,
                organizationId
        )).thenReturn(context);
    }

    private MockHttpServletRequest organizationRequest(
            UUID organizationId
    ) {

        return new MockHttpServletRequest(
                "GET",
                "/api/organizations/"
                        + organizationId
                        + "/equipment"
        );
    }
}