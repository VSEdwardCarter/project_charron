package com.charron.api.security.tenant.application;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.domain.TenantContext;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class OperationalAuthorizationService {

    public UUID requirePermission(
            CharronPrincipal principal,
            UUID requestedOrganizationId,
            UUID requestedSandboxSessionId,
            OrganizationPermission permission
    ) {

        if (principal == null) {

            throw new AccessDeniedException(
                    "Authentication required"
            );
        }

        TenantContext context =
                TenantContextHolder.requireContext();

        if (context.isSandbox()) {

            requireSandboxIdentity(
                    principal,
                    context,
                    requestedOrganizationId,
                    requestedSandboxSessionId
            );

        } else {

            requireOrganizationIdentity(
                    principal,
                    context,
                    requestedOrganizationId,
                    requestedSandboxSessionId
            );
        }

        if (!context.hasPermission(permission)) {

            throw new AccessDeniedException(
                    "Operational permission denied"
            );
        }

        return context.organizationId();
    }

    private void requireOrganizationIdentity(
            CharronPrincipal principal,
            TenantContext context,
            UUID requestedOrganizationId,
            UUID requestedSandboxSessionId
    ) {

        if (requestedSandboxSessionId != null
                || !context.organizationId()
                .equals(requestedOrganizationId)
                || !context.userId()
                .equals(principal.getUserId())) {

            throw new AccessDeniedException(
                    "Organization context mismatch"
            );
        }
    }

    private void requireSandboxIdentity(
            CharronPrincipal principal,
            TenantContext context,
            UUID requestedOrganizationId,
            UUID requestedSandboxSessionId
    ) {

        var authorization =
                TenantContextHolder
                        .requireSandboxAuthorization();

        if (requestedOrganizationId != null
                || !authorization.matches(context)
                || !authorization.sessionId()
                .equals(requestedSandboxSessionId)
                || !authorization.authenticationIdentity()
                .userId()
                .equals(principal.getUserId())) {

            throw new AccessDeniedException(
                    "Sandbox context mismatch"
            );
        }
    }
}