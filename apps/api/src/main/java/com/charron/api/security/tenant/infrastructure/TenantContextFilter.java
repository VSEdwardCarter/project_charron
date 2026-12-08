package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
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

    private final OrganizationAuthorizationService
            authorizationService;

    public TenantContextFilter(
            OrganizationAuthorizationService authorizationService
    ) {

        this.authorizationService = Objects.requireNonNull(
                authorizationService
        );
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

            var matcher = ORGANIZATION_PATH.matcher(path);

            if (!matcher.matches()) {

                filterChain.doFilter(request, response);

                return;
            }

            UUID organizationId;

            try {

                String identifier = matcher.group(1);

                organizationId = UUID.fromString(identifier);

                if (!organizationId.toString()
                        .equalsIgnoreCase(identifier)) {

                    throw new IllegalArgumentException(
                            "Noncanonical organization identifier"
                    );
                }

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

            TenantContext context =
                    authorizationService.requireTenantContext(
                            principal,
                            organizationId
                    );

            TenantContextHolder.establish(context);

            filterChain.doFilter(request, response);

        } finally {

            TenantContextHolder.clear();
        }
    }
}