package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.AuthenticationSessionRepository;
import com.charron.api.security.authentication.domain.AuthenticationInvalidationReason;
import com.charron.api.security.tenant.application.TenantContextHolder;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcAuthenticationSessionRepository
        implements AuthenticationSessionRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcAuthenticationSessionRepository(
            @Qualifier("persistentJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate
        );
    }

    // ========================================================
    // Authentication session creation
    // ========================================================

    @Override
    public UUID create(UUID userId) {

        requireAuthenticationBoundary();

        return Objects.requireNonNull(
                jdbcTemplate.queryForObject(
                        """
                        SELECT
                            public.create_authentication_session(?)
                        """,
                        UUID.class,
                        Objects.requireNonNull(userId)
                ),
                "Authentication session creation returned no binding"
        );
    }

    // ========================================================
    // Authentication session validation
    // ========================================================

    @Override
    public boolean validate(
            UUID userId,
            UUID authenticationSessionBinding
    ) {

        requireAuthenticationBoundary();

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT
                            public.validate_authentication_session(
                                ?, ?
                            )
                        """,
                        Boolean.class,
                        Objects.requireNonNull(userId),
                        Objects.requireNonNull(
                                authenticationSessionBinding
                        )
                )
        );
    }

    // ========================================================
    // Authentication activity renewal
    // ========================================================

    @Override
    public boolean touch(
            UUID userId,
            UUID authenticationSessionBinding
    ) {

        requireAuthenticationBoundary();

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT
                            public.touch_authentication_session(
                                ?, ?
                            )
                        """,
                        Boolean.class,
                        Objects.requireNonNull(userId),
                        Objects.requireNonNull(
                                authenticationSessionBinding
                        )
                )
        );
    }

    // ========================================================
    // Authentication session invalidation
    // ========================================================

    @Override
    public boolean invalidate(
            UUID userId,
            UUID authenticationSessionBinding,
            AuthenticationInvalidationReason reason
    ) {

        requireAuthenticationBoundary();

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT
                            public.invalidate_authentication_session(
                                ?, ?, CAST(? AS VARCHAR)
                            )
                        """,
                        Boolean.class,
                        Objects.requireNonNull(userId),
                        Objects.requireNonNull(
                                authenticationSessionBinding
                        ),
                        Objects.requireNonNull(reason).name()
                )
        );
    }

    // ========================================================
    // Authentication transaction boundary
    // ========================================================

    private static void requireAuthenticationBoundary() {

        if (TransactionSynchronizationManager
                .isActualTransactionActive()
                || TransactionSynchronizationManager
                .isSynchronizationActive()
                || !TransactionSynchronizationManager
                .getResourceMap().isEmpty()) {

            throw new IllegalTransactionStateException(
                    "Authentication session operations must execute "
                            + "outside existing transactions"
            );
        }

        if (TenantContextHolder.current().isPresent()) {

            throw new IllegalTransactionStateException(
                    "Authentication session operations must execute "
                            + "outside operational tenant contexts"
            );
        }
    }
}