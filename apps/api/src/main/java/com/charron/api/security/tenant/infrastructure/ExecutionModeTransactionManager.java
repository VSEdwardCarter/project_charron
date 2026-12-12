package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.util.Objects;

public final class ExecutionModeTransactionManager
        implements PlatformTransactionManager {

    private final PlatformTransactionManager organizationManager;

    private final PlatformTransactionManager sandboxManager;

    public ExecutionModeTransactionManager(
            PlatformTransactionManager organizationManager,
            PlatformTransactionManager sandboxManager
    ) {

        this.organizationManager = Objects.requireNonNull(
                organizationManager,
                "Organization transaction manager is required"
        );

        this.sandboxManager = Objects.requireNonNull(
                sandboxManager,
                "Sandbox transaction manager is required"
        );

        if (organizationManager == sandboxManager) {

            throw new IllegalArgumentException(
                    "Execution modes require distinct transaction managers"
            );
        }
    }

    private PlatformTransactionManager resolveManager() {

        boolean sandbox = TenantContextHolder.current()
                .map(TenantContext::isSandbox)
                .orElse(false);

        return sandbox
                ? sandboxManager
                : organizationManager;
    }

    @Override
    public TransactionStatus getTransaction(
            TransactionDefinition definition
    ) {

        PlatformTransactionManager manager =
                resolveManager();

        TransactionStatus status =
                manager.getTransaction(definition);

        return new RoutedTransactionStatus(
                this,
                manager,
                status
        );
    }

    @Override
    public void commit(TransactionStatus status) {

        RoutedTransactionStatus routed =
                requireRoutedStatus(status);

        routed.manager().commit(routed.delegate());
    }

    @Override
    public void rollback(TransactionStatus status) {

        RoutedTransactionStatus routed =
                requireRoutedStatus(status);

        routed.manager().rollback(routed.delegate());
    }

    private RoutedTransactionStatus requireRoutedStatus(
            TransactionStatus status
    ) {

        if (!(status instanceof RoutedTransactionStatus routed)
                || routed.owner() != this) {

            throw new IllegalTransactionStateException(
                    "Transaction status does not belong to this routing manager"
            );
        }

        return routed;
    }

    private record RoutedTransactionStatus(
            ExecutionModeTransactionManager owner,
            PlatformTransactionManager manager,
            TransactionStatus delegate
    ) implements TransactionStatus {

        @Override
        public String getTransactionName() {
            return delegate.getTransactionName();
        }

        @Override
        public boolean hasTransaction() {
            return delegate.hasTransaction();
        }

        @Override
        public boolean isNewTransaction() {
            return delegate.isNewTransaction();
        }

        @Override
        public boolean isNested() {
            return delegate.isNested();
        }

        @Override
        public boolean isReadOnly() {
            return delegate.isReadOnly();
        }

        @Override
        public boolean hasSavepoint() {
            return delegate.hasSavepoint();
        }

        @Override
        public void setRollbackOnly() {
            delegate.setRollbackOnly();
        }

        @Override
        public boolean isRollbackOnly() {
            return delegate.isRollbackOnly();
        }

        @Override
        public boolean isCompleted() {
            return delegate.isCompleted();
        }

        @Override
        public void flush() {
            delegate.flush();
        }

        @Override
        public Object createSavepoint() {
            return delegate.createSavepoint();
        }

        @Override
        public void rollbackToSavepoint(Object savepoint) {
            delegate.rollbackToSavepoint(savepoint);
        }

        @Override
        public void releaseSavepoint(Object savepoint) {
            delegate.releaseSavepoint(savepoint);
        }
    }
}