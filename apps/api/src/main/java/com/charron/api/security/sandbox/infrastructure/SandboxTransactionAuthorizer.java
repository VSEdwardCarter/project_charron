package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.security.sandbox.domain.SandboxAuthorizationContext;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import javax.sql.DataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

public final class SandboxTransactionAuthorizer {

    private static final int QUERY_TIMEOUT_SECONDS = 10;

    private final DataSource persistentLifecycleDataSource;

    private final DataSource sandboxIssuerDataSource;

    private record TransactionIdentity(
            String transactionId,
            int backendPid
    ) {
    }

    public SandboxTransactionAuthorizer(
            DataSource persistentLifecycleDataSource,
            DataSource sandboxIssuerDataSource
    ) {

        this.persistentLifecycleDataSource =
                Objects.requireNonNull(
                        persistentLifecycleDataSource
                );

        this.sandboxIssuerDataSource =
                Objects.requireNonNull(
                        sandboxIssuerDataSource
                );

        if (persistentLifecycleDataSource
                == sandboxIssuerDataSource) {

            throw new IllegalArgumentException(
                    "Authorization requires independent datasources"
            );
        }
    }

    // ========================================================
    // Coordinated authorization
    // ========================================================

    public void authorize(
            Connection runtimeConnection,
            TenantContext tenantContext
    ) throws SQLException {

        Objects.requireNonNull(runtimeConnection);
        Objects.requireNonNull(tenantContext);

        if (!tenantContext.isSandbox()) {

            throw denied(
                    "Sandbox tenant context is required"
            );
        }

        if (runtimeConnection.getAutoCommit()) {

            throw new SQLException(
                    "Sandbox authorization requires an active transaction",
                    "25000"
            );
        }

        if (runtimeConnection.getTransactionIsolation()
                != Connection.TRANSACTION_READ_COMMITTED) {

            throw new SQLException(
                    "Sandbox authorization requires READ COMMITTED",
                    "25000"
            );
        }

        SandboxAuthorizationContext authorization =
                TenantContextHolder.currentSandboxAuthorization()
                        .orElseThrow(() ->
                                denied(
                                        "Sandbox entitlement is required"
                                )
                        );

        if (!authorization.matches(tenantContext)) {

            throw denied(
                    "Sandbox entitlement identity mismatch"
            );
        }

        TransactionIdentity transaction =
                resolveTransactionIdentity(runtimeConnection);

        // This connection intentionally does not participate
        // in the operational Spring transaction.
        //
        // Its only application privileges are the approved
        // persistent lifecycle functions.

        try (Connection entitlementConnection =
                     persistentLifecycleDataSource.getConnection()) {

            entitlementConnection.setReadOnly(false);

            entitlementConnection.setTransactionIsolation(
                    Connection.TRANSACTION_READ_COMMITTED
            );

            entitlementConnection.setAutoCommit(false);

            try {

                configureEntitlementTimeouts(
                        entitlementConnection
                );

                lockEntitlement(
                        entitlementConnection,
                        authorization
                );

                issueAuthorization(
                        transaction,
                        authorization
                );

                admitTransaction(runtimeConnection);

                // Retain persistent locks until sandbox
                // admission has completed successfully.

                entitlementConnection.commit();

            } catch (SQLException | RuntimeException failure) {

                rollback(
                        entitlementConnection,
                        failure
                );

                throw failure;
            }
        }
    }

    // ========================================================
    // Native PostgreSQL transaction identity
    // ========================================================

    private TransactionIdentity resolveTransactionIdentity(
            Connection connection
    ) throws SQLException {

        try (
                PreparedStatement statement = prepare(
                        connection,
                        """
                        SELECT
                            pg_current_xact_id()::TEXT,
                            pg_backend_pid()
                        """
                );

                ResultSet result = statement.executeQuery()
        ) {

            if (!result.next()) {

                throw denied(
                        "Unable to establish transaction identity"
                );
            }

            return new TransactionIdentity(
                    result.getString(1),
                    result.getInt(2)
            );
        }
    }

    // ========================================================
    // Persistent authentication and workspace locking
    // ========================================================

    private void configureEntitlementTimeouts(
            Connection connection
    ) throws SQLException {

        try (PreparedStatement statement = prepare(
                connection,
                """
                SELECT
                    set_config('lock_timeout', '5s', true),
                    set_config('statement_timeout', '10s', true)
                """
        )) {

            statement.execute();
        }
    }

    private void lockEntitlement(
            Connection connection,
            SandboxAuthorizationContext authorization
    ) throws SQLException {

        try (PreparedStatement statement = prepare(
                connection,
                """
                SELECT
                    session_id,
                    synthetic_user_id,
                    synthetic_organization_id,
                    synthetic_membership_id,
                    expires_at
                FROM public.lock_sandbox_transaction_entitlement(
                    ?, ?, ?
                )
                """
        )) {

            statement.setObject(
                    1,
                    authorization.authenticationIdentity()
                            .userId()
            );

            statement.setObject(
                    2,
                    authorization.authenticationIdentity()
                            .authenticationSessionBinding()
            );

            statement.setObject(
                    3,
                    authorization.sessionId()
            );

            try (ResultSet result = statement.executeQuery()) {

                if (!result.next()) {

                    throw denied(
                            "Sandbox entitlement is unavailable"
                    );
                }

                if (!authorization.sessionId().equals(
                        result.getObject(
                                "session_id",
                                UUID.class
                        )
                ) || !authorization.syntheticUserId().equals(
                        result.getObject(
                                "synthetic_user_id",
                                UUID.class
                        )
                ) || !authorization.syntheticOrganizationId().equals(
                        result.getObject(
                                "synthetic_organization_id",
                                UUID.class
                        )
                ) || !authorization.syntheticMembershipId().equals(
                        result.getObject(
                                "synthetic_membership_id",
                                UUID.class
                        )
                )) {

                    throw denied(
                            "Authoritative sandbox identity mismatch"
                    );
                }

                OffsetDateTime expiresAt = result.getObject(
                        "expires_at",
                        OffsetDateTime.class
                );

                if (expiresAt == null || result.next()) {

                    throw denied(
                            "Invalid sandbox entitlement response"
                    );
                }
            }
        }
    }

    // ========================================================
    // Protected sandbox authorization issuance
    // ========================================================

    private void issueAuthorization(
            TransactionIdentity transaction,
            SandboxAuthorizationContext authorization
    ) throws SQLException {

        try (Connection connection =
                     sandboxIssuerDataSource.getConnection()) {

            connection.setReadOnly(false);

            connection.setTransactionIsolation(
                    Connection.TRANSACTION_READ_COMMITTED
            );

            connection.setAutoCommit(false);

            try {

                try (PreparedStatement statement = prepare(
                        connection,
                        """
                        SELECT public.issue_sandbox_transaction_authorization(
                            CAST(? AS XID8),
                            ?, ?, ?, ?, ?
                        )
                        """
                )) {

                    statement.setString(
                            1,
                            transaction.transactionId()
                    );

                    statement.setInt(
                            2,
                            transaction.backendPid()
                    );

                    statement.setObject(
                            3,
                            authorization.sessionId()
                    );

                    statement.setObject(
                            4,
                            authorization.syntheticOrganizationId()
                    );

                    statement.setObject(
                            5,
                            authorization.syntheticUserId()
                    );

                    statement.setObject(
                            6,
                            authorization.syntheticMembershipId()
                    );

                    requireAccepted(
                            statement,
                            "Sandbox authorization issuance denied"
                    );
                }

                // The runtime transaction must be able to
                // observe the committed authorization record.

                connection.commit();

            } catch (SQLException | RuntimeException failure) {

                rollback(connection, failure);

                throw failure;
            }
        }
    }

    // ========================================================
    // Sandbox operational admission
    // ========================================================

    private void admitTransaction(
            Connection connection
    ) throws SQLException {

        try (PreparedStatement statement = prepare(
                connection,
                """
                SELECT public.admit_sandbox_transaction()
                """
        )) {

            requireAccepted(
                    statement,
                    "Sandbox transaction admission denied"
            );
        }
    }

    // ========================================================
    // JDBC helpers
    // ========================================================

    private PreparedStatement prepare(
            Connection connection,
            String sql
    ) throws SQLException {

        PreparedStatement statement =
                connection.prepareStatement(sql);

        try {

            statement.setQueryTimeout(
                    QUERY_TIMEOUT_SECONDS
            );

            return statement;

        } catch (SQLException failure) {

            try {

                statement.close();

            } catch (SQLException cleanupFailure) {

                failure.addSuppressed(cleanupFailure);
            }

            throw failure;
        }
    }

    private void requireAccepted(
            PreparedStatement statement,
            String message
    ) throws SQLException {

        try (ResultSet result = statement.executeQuery()) {

            if (!result.next()
                    || !result.getBoolean(1)
                    || result.wasNull()) {

                throw denied(message);
            }
        }
    }

    private void rollback(
            Connection connection,
            Throwable originalFailure
    ) {

        try {

            connection.rollback();

        } catch (SQLException rollbackFailure) {

            originalFailure.addSuppressed(
                    rollbackFailure
            );
        }
    }

    private SQLException denied(String message) {

        return new SQLException(message, "42501");
    }
}