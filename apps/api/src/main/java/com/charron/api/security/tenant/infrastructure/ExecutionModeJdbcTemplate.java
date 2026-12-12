package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.util.Objects;

public final class ExecutionModeJdbcTemplate
        extends JdbcTemplate {

    private final DataSource organizationDataSource;

    private final DataSource sandboxDataSource;

    private final TenantAwareTransactionManager organizationManager;

    private final TenantAwareTransactionManager sandboxManager;

    public ExecutionModeJdbcTemplate(
            DataSource organizationDataSource,
            DataSource sandboxDataSource,
            TenantAwareTransactionManager organizationManager,
            TenantAwareTransactionManager sandboxManager
    ) {

        super(Objects.requireNonNull(organizationDataSource));

        this.organizationDataSource = organizationDataSource;

        this.sandboxDataSource = Objects.requireNonNull(
                sandboxDataSource,
                "Sandbox datasource is required"
        );

        this.organizationManager = Objects.requireNonNull(
                organizationManager
        );

        this.sandboxManager = Objects.requireNonNull(
                sandboxManager
        );

        if (organizationDataSource == sandboxDataSource) {

            throw new IllegalArgumentException(
                    "Execution modes require distinct datasources"
            );
        }

        if (organizationManager.getDataSource()
                != organizationDataSource
                || sandboxManager.getDataSource()
                != sandboxDataSource) {

            throw new IllegalArgumentException(
                    "Transaction manager datasource mismatch"
            );
        }
    }

    @Override
    public DataSource getDataSource() {

        /*
         * JdbcTemplate initialization can invoke this method
         * before subclass fields have been initialized.
         */
        if (organizationDataSource == null) {

            return super.getDataSource();
        }

        boolean sandbox = TenantContextHolder.current()
                .map(TenantContext::isSandbox)
                .orElse(false);

        if (!sandbox) {

            TransactionContextGuard.validate(
                    organizationManager
            );

            return organizationDataSource;
        }

        TransactionContextGuard.validate(sandboxManager);

        if (!TransactionSynchronizationManager
                .isActualTransactionActive()
                || !TransactionSynchronizationManager
                .hasResource(sandboxDataSource)) {

            throw new IllegalTransactionStateException(
                    "Sandbox operations require an active sandbox transaction"
            );
        }

        return sandboxDataSource;
    }
}