package com.charron.api.security.tenant.application;

import com.charron.api.security.tenant.domain.TenantContext;

import org.springframework.security.access.AccessDeniedException;

import java.util.Objects;
import java.util.Optional;

public final class TenantContextHolder {

    private static final ThreadLocal<TenantContext> CONTEXT =
            new ThreadLocal<>();

    private TenantContextHolder() {
    }

    public static void establish(TenantContext context) {

        Objects.requireNonNull(
                context,
                "Tenant context is required"
        );

        if (CONTEXT.get() != null) {

            throw new IllegalStateException(
                    "Tenant context is already established"
            );
        }

        CONTEXT.set(context);
    }

    public static Optional<TenantContext> current() {

        return Optional.ofNullable(
                CONTEXT.get()
        );
    }

    public static TenantContext requireContext() {

        return current()
                .orElseThrow(() ->
                        new AccessDeniedException(
                                "Tenant context is required"
                        )
                );
    }

    public static void clear() {

        CONTEXT.remove();
    }
}