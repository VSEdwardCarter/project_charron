package com.charron.api.security.tenant.application;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.sandbox.domain.SandboxAuthorizationContext;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeSandboxOperationalAuthorizationServiceTest {

    private final OperationalAuthorizationService service =
            new OperationalAuthorizationService();

    private UUID userId;
    private UUID organizationId;
    private UUID membershipId;

    private UUID sessionId;
    private UUID binding;

    private UUID syntheticUserId;
    private UUID syntheticOrganizationId;
    private UUID syntheticMembershipId;

    private CharronPrincipal principal;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();
        organizationId = UUID.randomUUID();
        membershipId = UUID.randomUUID();

        sessionId = UUID.randomUUID();
        binding = UUID.randomUUID();

        syntheticUserId = UUID.randomUUID();
        syntheticOrganizationId = UUID.randomUUID();
        syntheticMembershipId = UUID.randomUUID();

        principal = mock(CharronPrincipal.class);

        when(principal.getUserId())
                .thenReturn(userId);
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    @Test
    void returnsAuthorizedPersistentOrganization() {

        establishOrganization();

        assertEquals(
                organizationId,
                service.requirePermission(
                        principal,
                        organizationId,
                        null,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void returnsAuthorizedSyntheticOrganization() {

        establishSandbox();

        assertEquals(
                syntheticOrganizationId,
                service.requirePermission(
                        principal,
                        null,
                        sessionId,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsMissingTenantContext() {

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        organizationId,
                        null,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsMissingPrincipal() {

        establishOrganization();

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        null,
                        organizationId,
                        null,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsForeignOrganization() {

        establishOrganization();

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        UUID.randomUUID(),
                        null,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsForeignSandboxSession() {

        establishSandbox();

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        null,
                        UUID.randomUUID(),
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsSandboxRouteWithOrganizationContext() {

        establishOrganization();

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        null,
                        sessionId,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsOrganizationRouteWithSandboxContext() {

        establishSandbox();

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        syntheticOrganizationId,
                        null,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsUnauthorizedPermission() {

        establishSandbox();

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        null,
                        sessionId,
                        OrganizationPermission.MANAGE_MEMBERS
                )
        );
    }

    @Test
    void rejectsMismatchedPersistentPrincipal() {

        establishOrganization();

        when(principal.getUserId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        organizationId,
                        null,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsMismatchedSandboxPrincipal() {

        establishSandbox();

        when(principal.getUserId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        null,
                        sessionId,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    @Test
    void rejectsSandboxContextWithoutProtectedAuthorization() {

        TenantContextHolder.establish(
                sandboxContext()
        );

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        principal,
                        null,
                        sessionId,
                        OrganizationPermission.MANAGE_CARGO
                )
        );
    }

    private void establishOrganization() {

        TenantContextHolder.establish(
                new TenantContext(
                        userId,
                        organizationId,
                        membershipId,
                        OrganizationRole.OPERATOR,
                        Set.of(
                                OrganizationPermission.MANAGE_CARGO,
                                OrganizationPermission.READ_OPERATIONAL_DATA
                        )
                )
        );
    }

    private TenantContext sandboxContext() {

        return new TenantContext(
                syntheticUserId,
                syntheticOrganizationId,
                syntheticMembershipId,
                OrganizationRole.OPERATOR,
                Set.of(
                        OrganizationPermission.MANAGE_CARGO,
                        OrganizationPermission.READ_OPERATIONAL_DATA
                ),
                ExecutionMode.SANDBOX
        );
    }

    private void establishSandbox() {

        var authorization =
                new SandboxAuthorizationContext(
                        new AuthenticationSessionIdentity(
                                userId,
                                binding
                        ),
                        sessionId,
                        syntheticUserId,
                        syntheticOrganizationId,
                        syntheticMembershipId
                );

        TenantContextHolder.establish(
                sandboxContext(),
                authorization
        );
    }
}