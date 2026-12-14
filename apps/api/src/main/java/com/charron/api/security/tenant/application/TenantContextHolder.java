package com.charron.api.security.tenant.application;

import com.charron.api.security.sandbox.domain.SandboxAuthorizationContext;
import com.charron.api.security.tenant.domain.TenantContext;

import org.springframework.security.access.AccessDeniedException;

import java.util.Objects;
import java.util.Optional;

public final class TenantContextHolder {

    private static final ThreadLocal<ContextState> CONTEXT =
            new ThreadLocal<>();

    private TenantContextHolder() {
    }

    private record ContextState(
            TenantContext tenant,
            SandboxAuthorizationContext sandboxAuthorization
    ) {
    }

    // ========================================================
    // Ordinary operational context
    // ========================================================

    public static void establish(TenantContext context) {

        establishState(
                Objects.requireNonNull(
                        context,
                        "Tenant context is required"
                ),
                null
        );
    }

    // ========================================================
    // Authorized sandbox context
    // ========================================================

    public static void establish(
            TenantContext context,
            SandboxAuthorizationContext authorization
    ) {

        Objects.requireNonNull(context);
        Objects.requireNonNull(authorization);

        if (!authorization.matches(context)) {

            throw new AccessDeniedException(
                    "Sandbox authorization does not match tenant context"
            );
        }

        establishState(context, authorization);
    }

    private static void establishState(
            TenantContext context,
            SandboxAuthorizationContext authorization
    ) {

        if (CONTEXT.get() != null) {

            throw new IllegalStateException(
                    "Tenant context is already established"
            );
        }

        CONTEXT.set(
                new ContextState(
                        context,
                        authorization
                )
        );
    }

    // ========================================================
    // Context resolution
    // ========================================================

    public static Optional<TenantContext> current() {

        return Optional.ofNullable(CONTEXT.get())
                .map(ContextState::tenant);
    }

    public static TenantContext requireContext() {

        return current()
                .orElseThrow(() ->
                        new AccessDeniedException(
                                "Tenant context is required"
                        )
                );
    }

    public static Optional<SandboxAuthorizationContext>
    currentSandboxAuthorization() {

        return Optional.ofNullable(CONTEXT.get())
                .map(ContextState::sandboxAuthorization);
    }

    public static SandboxAuthorizationContext
    requireSandboxAuthorization() {

        SandboxAuthorizationContext authorization =
                currentSandboxAuthorization()
                        .orElseThrow(() ->
                                new AccessDeniedException(
                                        "Sandbox authorization is required"
                                )
                        );

        if (!authorization.matches(requireContext())) {

            throw new AccessDeniedException(
                    "Sandbox authorization identity mismatch"
            );
        }

        return authorization;
    }

    // ========================================================
    // Context cleanup
    // ========================================================

    public static void clear() {

        CONTEXT.remove();
    }
}