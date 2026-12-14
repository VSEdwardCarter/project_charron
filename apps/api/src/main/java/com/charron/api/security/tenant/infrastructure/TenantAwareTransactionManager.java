package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.sandbox.infrastructure.SandboxTransactionAuthorizer;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

public class TenantAwareTransactionManager
        extends JdbcTransactionManager {

    private static final String ESTABLISH_CONTEXT_SQL = """
            SELECT
                set_config(
                    'charron.organization_id',
                    ?,
                    true
                ),
                set_config(
                    'charron.user_id',
                    ?,
                    true
                ),
                set_config(
                    'charron.membership_id',
                    ?,
                    true
                )
            """;

    private static final String READ_CONTEXT_SQL = """
            SELECT
                NULLIF(current_setting(
                    'charron.organization_id', true
                ), ''),
                NULLIF(current_setting(
                    'charron.user_id', true
                ), ''),
                NULLIF(current_setting(
                    'charron.membership_id', true
                ), '')
            """;

    private final ThreadLocal<Deque<TransactionIdentity>>
            suspendedIdentities = new ThreadLocal<>();

    private final ExecutionMode executionMode;

    private final SandboxTransactionAuthorizer sandboxAuthorizer;

    public TenantAwareTransactionManager(
            DataSource dataSource
    ) {
        this(dataSource, ExecutionMode.ORGANIZATION);
    }

    public TenantAwareTransactionManager(
            DataSource dataSource,
            ExecutionMode executionMode
    ) {

        this(dataSource, executionMode, null);
    }

    public TenantAwareTransactionManager(
            DataSource dataSource,
            ExecutionMode executionMode,
            SandboxTransactionAuthorizer sandboxAuthorizer
    ) {

        super(Objects.requireNonNull(dataSource));

        this.executionMode = Objects.requireNonNull(
                executionMode,
                "Transaction execution mode is required"
        );

        if (executionMode == ExecutionMode.SANDBOX
                && sandboxAuthorizer == null) {

            throw new IllegalArgumentException(
                    "Sandbox transaction authorization is required"
            );
        }

        if (executionMode == ExecutionMode.ORGANIZATION
                && sandboxAuthorizer != null) {

            throw new IllegalArgumentException(
                    "Organization transactions cannot use sandbox authorization"
            );
        }

        this.sandboxAuthorizer = sandboxAuthorizer;
    }

    // ========================================================
    // Transaction identity
    // ========================================================

    private record TransactionIdentity(
            String organizationId,
            String userId,
            String membershipId,
            ExecutionMode executionMode
    ) {

        static TransactionIdentity from(
                TenantContext context
        ) {

            if (context == null) {

                return new TransactionIdentity(
                        null,
                        null,
                        null,
                        null
                );
            }

            return new TransactionIdentity(
                    context.organizationId().toString(),
                    context.userId().toString(),
                    context.membershipId().toString(),
                    context.executionMode()
            );
        }
    }

    private TransactionIdentity currentIdentity() {

        TenantContext context =
                TenantContextHolder.current()
                        .orElse(null);

        if (context == null
                && executionMode == ExecutionMode.SANDBOX) {

            throw new IllegalTransactionStateException(
                    "Sandbox tenant context is required"
            );
        }

        if (context != null
                && context.executionMode() != executionMode) {

            throw new IllegalTransactionStateException(
                    executionMode == ExecutionMode.ORGANIZATION
                            ? "Sandbox transaction routing is not enabled"
                            : "Organization context cannot execute sandbox transactions"
            );
        }

        return TransactionIdentity.from(context);
    }

    // ========================================================
    // Establish context for new transactions
    // ========================================================

    @Override
    protected void doBegin(
            Object transaction,
            TransactionDefinition definition
    ) {

        TransactionContextGuard.enter(this);

        boolean started = false;

        try {

            super.doBegin(transaction, definition);

            started = true;

        } finally {

            if (!started) {

                TransactionContextGuard.exit(this);
            }
        }
    }

    @Override
    protected void prepareTransactionalConnection(
            Connection connection,
            TransactionDefinition definition
    ) throws SQLException {

        super.prepareTransactionalConnection(
                connection,
                definition
        );

        TransactionIdentity identity =
                currentIdentity();

        if (executionMode == ExecutionMode.SANDBOX) {

            sandboxAuthorizer.authorize(
                    connection,
                    TenantContextHolder.requireContext()
            );
        }

        try (PreparedStatement statement =
                     connection.prepareStatement(
                             ESTABLISH_CONTEXT_SQL
                     )) {

            statement.setString(
                    1,
                    Objects.toString(
                            identity.organizationId(),
                            ""
                    )
            );

            statement.setString(
                    2,
                    Objects.toString(
                            identity.userId(),
                            ""
                    )
            );

            statement.setString(
                    3,
                    Objects.toString(
                            identity.membershipId(),
                            ""
                    )
            );

            statement.execute();
        }
    }

    // ========================================================
    // Validate transaction entry
    // ========================================================

    @Override
    protected boolean isExistingTransaction(Object transaction) {

        TransactionContextGuard.validate(this);

        validateSuspendedTenantContext();

        boolean existing =
                super.isExistingTransaction(transaction);

        if (existing) {

            validateExistingTenantContext();
        }

        return existing;
    }

    private void validateExistingTenantContext() {

        Object resource =
                TransactionSynchronizationManager.getResource(
                        obtainDataSource()
                );

        if (!(resource instanceof ConnectionHolder holder)) {

            throw new IllegalTransactionStateException(
                    "Existing transaction has no bound connection"
            );
        }

        TransactionIdentity expected =
                currentIdentity();

        Connection connection =
                holder.getConnection();

        try (
                PreparedStatement statement =
                        connection.prepareStatement(
                                READ_CONTEXT_SQL
                        );

                ResultSet result =
                        statement.executeQuery()
        ) {

            if (!result.next()) {

                throw new IllegalTransactionStateException(
                        "Unable to resolve existing transaction context"
                );
            }

            TransactionIdentity actual =
                    new TransactionIdentity(
                            result.getString(1),
                            result.getString(2),
                            result.getString(3),
                            result.getString(1) == null
                                    ? null
                                    : executionMode
                    );

            if (!expected.equals(actual)) {

                throw new IllegalTransactionStateException(
                        "Tenant context does not match existing transaction"
                );
            }

        } catch (SQLException exception) {

            throw new IllegalTransactionStateException(
                    "Unable to validate existing transaction context",
                    exception
            );
        }
    }

    @Override
    protected void doCleanupAfterCompletion(Object transaction) {

        try {

            super.doCleanupAfterCompletion(transaction);

        } finally {

            TransactionContextGuard.exit(this);
        }
    }

    // ========================================================
    // Suspended transaction protection
    // ========================================================

    @Override
    protected Object doSuspend(Object transaction) {

        TransactionIdentity identity =
                currentIdentity();

        Object resources =
                super.doSuspend(transaction);

        Deque<TransactionIdentity> identities =
                suspendedIdentities.get();

        if (identities == null) {

            identities = new ArrayDeque<>();

            suspendedIdentities.set(identities);
        }

        identities.push(identity);

        return resources;
    }

    @Override
    protected void doResume(
            Object transaction,
            Object suspendedResources
    ) {

        try {

            super.doResume(
                    transaction,
                    suspendedResources
            );

        } finally {

            Deque<TransactionIdentity> identities =
                    suspendedIdentities.get();

            if (identities != null) {

                identities.pollFirst();

                if (identities.isEmpty()) {

                    suspendedIdentities.remove();
                }
            }
        }
    }

    private void validateSuspendedTenantContext() {

        Deque<TransactionIdentity> identities =
                suspendedIdentities.get();

        if (identities == null || identities.isEmpty()) {

            return;
        }

        TransactionIdentity expected =
                identities.peek();

        TransactionIdentity actual =
                currentIdentity();

        if (!Objects.equals(expected, actual)) {

            throw new IllegalTransactionStateException(
                    "Tenant context does not match suspended transaction"
            );
        }
    }
}