package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.authentication.infrastructure.AuthenticationSessionBinding;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.sandbox.application.SandboxLifecycleService;
import com.charron.api.security.sandbox.domain.SandboxAuthorizationContext;
import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public final class TenantContextFilter
        extends OncePerRequestFilter {

    private static final Pattern ORGANIZATION_PATH =
            Pattern.compile(
                    "^/api/organizations/([^/]+)(?:/.*)?$"
            );

    private static final Pattern SANDBOX_OPERATION_PATH =
            Pattern.compile(
                    "^/api/sandbox/workspaces/([^/]+)/operations(?:/.*)?$"
            );

    private final OrganizationAuthorizationService
            authorizationService;

    private final SandboxLifecycleService
            sandboxLifecycleService;

    public TenantContextFilter(
            OrganizationAuthorizationService authorizationService
    ) {

        this(authorizationService, null);
    }

    public TenantContextFilter(
            OrganizationAuthorizationService authorizationService,
            SandboxLifecycleService sandboxLifecycleService
    ) {

        this.authorizationService =
                Objects.requireNonNull(authorizationService);

        this.sandboxLifecycleService =
                sandboxLifecycleService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        try {

            if (TenantContextHolder.current().isPresent()) {

                throw new IllegalStateException(
                        "Unexpected existing tenant context"
                );
            }

            String path = request.getRequestURI()
                    .substring(request.getContextPath().length());

            var organizationMatcher =
                    ORGANIZATION_PATH.matcher(path);

            var sandboxMatcher =
                    SANDBOX_OPERATION_PATH.matcher(path);

            boolean organization =
                    organizationMatcher.matches();

            boolean sandbox =
                    sandboxMatcher.matches();

            if (!organization && !sandbox) {

                filterChain.doFilter(request, response);

                return;
            }

            if (sandbox && sandboxLifecycleService == null) {

                throw new AccessDeniedException(
                        "Sandbox operations are unavailable"
                );
            }

            UUID identifier;

            try {

                identifier = parseIdentifier(
                        organization
                                ? organizationMatcher.group(1)
                                : sandboxMatcher.group(1)
                );

            } catch (IllegalArgumentException exception) {

                response.setHeader(
                        "Cache-Control",
                        "no-store"
                );

                response.setStatus(
                        HttpServletResponse.SC_BAD_REQUEST
                );

                return;
            }

            CharronPrincipal principal =
                    requirePrincipal();

            if (organization) {

                TenantContext context =
                        authorizationService.requireTenantContext(
                                principal,
                                identifier
                        );

                TenantContextHolder.establish(context);

            } else {

                response.setHeader(
                        "Cache-Control",
                        "no-store"
                );

                establishSandboxContext(
                        request,
                        principal,
                        identifier
                );
            }

            filterChain.doFilter(request, response);

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // Authenticated request identity
    // ========================================================

    private CharronPrincipal requirePrincipal() {

        Authentication authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal()
                instanceof CharronPrincipal principal)) {

            throw new AccessDeniedException(
                    "Authenticated CHARRON identity required"
            );
        }

        return principal;
    }

    private UUID parseIdentifier(String identifier) {

        UUID parsed = UUID.fromString(identifier);

        if (!parsed.toString().equalsIgnoreCase(identifier)) {

            throw new IllegalArgumentException(
                    "Noncanonical workspace identifier"
            );
        }

        return parsed;
    }

    // ========================================================
    // Authoritative sandbox request context
    // ========================================================

    private void establishSandboxContext(
            HttpServletRequest request,
            CharronPrincipal principal,
            UUID sessionId
    ) {

        AuthenticationSessionIdentity identity;

        try {

            identity = AuthenticationSessionBinding
                    .resolve(request.getSession(false))
                    .orElseThrow(() ->
                            new AccessDeniedException(
                                    "Authentication session required"
                            )
                    );

        } catch (IllegalStateException exception) {

            throw new AccessDeniedException(
                    "Authentication session unavailable",
                    exception
            );
        }

        if (!identity.userId().equals(
                principal.getUserId()
        )) {

            throw new AccessDeniedException(
                    "Authentication session identity mismatch"
            );
        }

        // Resolve persistent entitlement before establishing
        // the sandbox context. Persistent repository guards
        // continue to prohibit access after context entry.

        SandboxSession session =
                sandboxLifecycleService.resolveWorkspace(
                        identity.userId(),
                        identity.authenticationSessionBinding(),
                        sessionId
                ).orElseThrow(() ->
                        new AccessDeniedException(
                                "Sandbox workspace unavailable"
                        )
                );

        if (!sessionId.equals(session.id())) {

            throw new AccessDeniedException(
                    "Sandbox session identity mismatch"
            );
        }

        SandboxAuthorizationContext authorization =
                SandboxAuthorizationContext.from(
                        identity,
                        session
                );

        OrganizationRole role =
                OrganizationRole.OPERATOR;

        var permissions =
                OrganizationAuthorizationService
                        .permissionsForRole(role);

        // An authorized sandbox user may configure their own
        // temporary geographic compatibility policy without
        // receiving persistent organization administration rights.

        permissions.add(
                OrganizationPermission
                        .MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY
        );

        // Sandbox users may configure handling expectations
        // within their own temporary operational workspace.

        permissions.add(
                OrganizationPermission
                        .MANAGE_HANDLING_DURATION_PROFILES
        );

        // Sandbox users may configure travel estimation
        // assumptions within their temporary workspace.

        permissions.add(
                OrganizationPermission
                        .MANAGE_TRAVEL_ESTIMATION_POLICY
        );

        // Commercial workflows are permitted within
        // the user's temporary demonstration workspace.

        permissions.add(
                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        permissions.add(
                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        TenantContext context =
                new TenantContext(
                        authorization.syntheticUserId(),
                        authorization.syntheticOrganizationId(),
                        authorization.syntheticMembershipId(),
                        role,
                        permissions,
                        ExecutionMode.SANDBOX
                );

        TenantContextHolder.establish(
                context,
                authorization
        );
    }
}