package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.authentication.infrastructure.AuthenticationSessionBinding;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.sandbox.application.SandboxLifecycleService;
import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.sandbox.domain.SandboxSessionStatus;
import com.charron.api.security.tenant.application.TenantContextHolder;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeSandboxRequestAuthorizationTest {

    private OrganizationAuthorizationService organizationService;

    private SandboxLifecycleService sandboxService;

    private TenantContextFilter filter;

    private UUID userId;
    private UUID binding;
    private UUID sessionId;

    private UUID syntheticUserId;
    private UUID syntheticOrganizationId;
    private UUID syntheticMembershipId;

    @BeforeEach
    void setUp() {

        organizationService =
                mock(OrganizationAuthorizationService.class);

        sandboxService =
                mock(SandboxLifecycleService.class);

        filter = new TenantContextFilter(
                organizationService,
                sandboxService
        );

        userId = UUID.randomUUID();
        binding = UUID.randomUUID();
        sessionId = UUID.randomUUID();

        syntheticUserId = UUID.randomUUID();
        syntheticOrganizationId = UUID.randomUUID();
        syntheticMembershipId = UUID.randomUUID();

        CharronPrincipal principal =
                mock(CharronPrincipal.class);

        when(principal.getUserId())
                .thenReturn(userId);

        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken
                                .authenticated(
                                        principal,
                                        null,
                                        List.of()
                                )
                );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void authorizedRequestEstablishesSyntheticContext()
            throws Exception {

        allowWorkspace();

        var request = authorizedRequest(sessionId);

        var response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (req, res) -> {

                    var context =
                            TenantContextHolder.requireContext();

                    var authorization =
                            TenantContextHolder
                                    .requireSandboxAuthorization();

                    assertTrue(context.isSandbox());

                    assertEquals(
                            OrganizationRole.OPERATOR,
                            context.role()
                    );

                    assertEquals(
                            syntheticUserId,
                            context.userId()
                    );

                    assertEquals(
                            syntheticOrganizationId,
                            context.organizationId()
                    );

                    assertEquals(
                            syntheticMembershipId,
                            context.membershipId()
                    );

                    assertEquals(
                            userId,
                            authorization.authenticationIdentity()
                                    .userId()
                    );

                    assertEquals(
                            sessionId,
                            authorization.sessionId()
                    );

                    assertTrue(
                            context.hasPermission(
                                    OrganizationPermission.MANAGE_CARGO
                            )
                    );

                    assertFalse(
                            context.hasPermission(
                                    OrganizationPermission.MANAGE_MEMBERS
                            )
                    );

                    assertFalse(
                            context.hasPermission(
                                    OrganizationPermission.MANAGE_ORGANIZATION
                            )
                    );
                }
        );

        assertEquals(
                "no-store",
                response.getHeader("Cache-Control")
        );

        assertContextCleared();

        verify(sandboxService).resolveWorkspace(
                userId,
                binding,
                sessionId
        );

        verifyNoInteractions(organizationService);
    }

    @Test
    void missingAuthenticationBindingRejectsRequest() {

        var request = new MockHttpServletRequest(
                "GET",
                operationPath(sessionId)
        );

        assertThrows(
                AccessDeniedException.class,
                () -> filter.doFilter(
                        request,
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Missing authentication was accepted"
                        )
                )
        );

        verifyNoInteractions(sandboxService);

        assertContextCleared();
    }

    @Test
    void mismatchedAuthenticationIdentityRejectsRequest() {

        var request = authorizedRequest(sessionId);

        AuthenticationSessionBinding.bind(
                request.getSession(),
                new AuthenticationSessionIdentity(
                        UUID.randomUUID(),
                        binding
                )
        );

        assertThrows(
                AccessDeniedException.class,
                () -> filter.doFilter(
                        request,
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Mismatched identity was accepted"
                        )
                )
        );

        verifyNoInteractions(sandboxService);

        assertContextCleared();
    }

    @Test
    void unavailableWorkspaceRejectsRequest() {

        when(sandboxService.resolveWorkspace(
                userId,
                binding,
                sessionId
        )).thenReturn(Optional.empty());

        assertThrows(
                AccessDeniedException.class,
                () -> filter.doFilter(
                        authorizedRequest(sessionId),
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Unavailable workspace was accepted"
                        )
                )
        );

        assertContextCleared();
    }

    @Test
    void foreignWorkspaceIdentifierRejectsRequest() {

        UUID foreignSessionId = UUID.randomUUID();

        when(sandboxService.resolveWorkspace(
                userId,
                binding,
                foreignSessionId
        )).thenReturn(Optional.empty());

        assertThrows(
                AccessDeniedException.class,
                () -> filter.doFilter(
                        authorizedRequest(foreignSessionId),
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Foreign workspace was accepted"
                        )
                )
        );

        verify(sandboxService).resolveWorkspace(
                userId,
                binding,
                foreignSessionId
        );

        assertContextCleared();
    }

    @Test
    void disabledSandboxRejectsOperationalRequest() {

        var disabledFilter =
                new TenantContextFilter(organizationService);

        assertThrows(
                AccessDeniedException.class,
                () -> disabledFilter.doFilter(
                        authorizedRequest(sessionId),
                        new MockHttpServletResponse(),
                        (req, res) -> fail(
                                "Disabled sandbox was accepted"
                        )
                )
        );

        assertContextCleared();
    }

    @Test
    void malformedSessionIdentifierReturnsBadRequest()
            throws Exception {

        var request = new MockHttpServletRequest(
                "GET",
                "/api/sandbox/workspaces/invalid/operations/cargo"
        );

        var response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (req, res) -> fail(
                        "Malformed identifier was accepted"
                )
        );

        assertEquals(400, response.getStatus());

        verifyNoInteractions(sandboxService);

        assertContextCleared();
    }

    @Test
    void lifecycleRequestRemainsContextFree()
            throws Exception {

        var request = new MockHttpServletRequest(
                "POST",
                "/api/sandbox/workspaces"
        );

        filter.doFilter(
                request,
                new MockHttpServletResponse(),
                (req, res) -> assertContextCleared()
        );

        verifyNoInteractions(sandboxService);

        assertContextCleared();
    }

    @Test
    void downstreamFailureClearsSandboxContext() {

        allowWorkspace();

        assertThrows(
                IllegalStateException.class,
                () -> filter.doFilter(
                        authorizedRequest(sessionId),
                        new MockHttpServletResponse(),
                        (req, res) -> {

                            assertTrue(
                                    TenantContextHolder.current()
                                            .isPresent()
                            );

                            throw new IllegalStateException(
                                    "Intentional downstream failure"
                            );
                        }
                )
        );

        assertContextCleared();
    }

    // ========================================================
    // Test helpers
    // ========================================================

    private void allowWorkspace() {

        SandboxSession session =
                mock(SandboxSession.class);

        when(session.id()).thenReturn(sessionId);
        when(session.userId()).thenReturn(userId);

        when(session.authenticationSessionBinding())
                .thenReturn(binding);

        when(session.status())
                .thenReturn(SandboxSessionStatus.ACTIVE);

        when(session.syntheticUserId())
                .thenReturn(syntheticUserId);

        when(session.syntheticOrganizationId())
                .thenReturn(syntheticOrganizationId);

        when(session.syntheticMembershipId())
                .thenReturn(syntheticMembershipId);

        when(sandboxService.resolveWorkspace(
                userId,
                binding,
                sessionId
        )).thenReturn(Optional.of(session));
    }

    private MockHttpServletRequest authorizedRequest(
            UUID requestedSessionId
    ) {

        var request = new MockHttpServletRequest(
                "GET",
                operationPath(requestedSessionId)
        );

        AuthenticationSessionBinding.bind(
                request.getSession(),
                new AuthenticationSessionIdentity(
                        userId,
                        binding
                )
        );

        return request;
    }

    private String operationPath(UUID identifier) {

        return "/api/sandbox/workspaces/"
                + identifier
                + "/operations/cargo";
    }

    private void assertContextCleared() {

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        assertTrue(
                TenantContextHolder
                        .currentSandboxAuthorization()
                        .isEmpty()
        );
    }
}