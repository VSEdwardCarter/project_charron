package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.sandbox.domain.SandboxAuthorizationContext;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import org.springframework.transaction.IllegalTransactionStateException;

import java.util.Objects;

final class TransactionContextGuard {

    private static final ThreadLocal<State> STATE =
            new ThreadLocal<>();

    private TransactionContextGuard() {
    }

    private record State(
            Object owner,
            TenantContext context,
            SandboxAuthorizationContext authorization,
            int depth
    ) {
    }

    static void validate(Object owner) {

        Objects.requireNonNull(owner, "Transaction owner is required");

        State state = STATE.get();

        if (state == null) {
            return;
        }

        if (state.owner() != owner) {

            throw new IllegalTransactionStateException(
                    "Cross-manager transaction execution is prohibited"
            );
        }

        TenantContext current =
                TenantContextHolder.current().orElse(null);

        if (!Objects.equals(state.context(), current)
                || !Objects.equals(
                        state.authorization(),
                        TenantContextHolder.currentSandboxAuthorization()
                                .orElse(null)
                )) {

            throw new IllegalTransactionStateException(
                    "Tenant context does not match transaction context"
            );
        }
    }

    static void validatePersistentAccess() {

        State state = STATE.get();

        TenantContext current =
                TenantContextHolder.current().orElse(null);

        if (state != null
                && (!Objects.equals(state.context(), current)
                    || !Objects.equals(
                            state.authorization(),
                            TenantContextHolder.currentSandboxAuthorization()
                                    .orElse(null)
                    ))) {

            throw new IllegalTransactionStateException(
                    "Tenant context does not match transaction context"
            );
        }

        if ((current != null && current.isSandbox())
                || (state != null
                    && state.context() != null
                    && state.context().isSandbox())) {

            throw new IllegalTransactionStateException(
                    "Persistent database access is prohibited "
                            + "within sandbox context"
            );
        }
    }

    static void enter(Object owner) {

        validate(owner);

        State state = STATE.get();

        if (state == null) {

            STATE.set(
                    new State(
                            owner,
                            TenantContextHolder.current().orElse(null),
                            TenantContextHolder.currentSandboxAuthorization()
                                    .orElse(null),
                            1
                    )
            );

            return;
        }

        STATE.set(
                new State(
                        state.owner(),
                        state.context(),
                        state.authorization(),
                        state.depth() + 1
                )
        );
    }

    static void exit(Object owner) {

        Objects.requireNonNull(owner, "Transaction owner is required");

        State state = STATE.get();

        if (state == null) {

            throw new IllegalTransactionStateException(
                    "No transaction guard state exists"
            );
        }

        if (state.owner() != owner) {

            throw new IllegalTransactionStateException(
                    "Transaction guard ownership mismatch"
            );
        }

        if (state.depth() == 1) {

            STATE.remove();

            return;
        }

        STATE.set(
                new State(
                        state.owner(),
                        state.context(),
                        state.authorization(),
                        state.depth() - 1
                )
        );
    }
}