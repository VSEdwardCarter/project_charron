package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.security.sandbox.application.SandboxReservationConflictException;
import com.charron.api.security.sandbox.application.SandboxSessionRepository;
import com.charron.api.security.sandbox.domain.SandboxSession;
import com.charron.api.security.sandbox.domain.SandboxSessionStatus;
import com.charron.api.security.tenant.application.TenantContextHolder;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
@ConditionalOnProperty(
        name = "charron.sandbox.lifecycle.enabled",
        havingValue = "true"
)
public class JdbcSandboxSessionRepository
        implements SandboxSessionRepository {

    private final JdbcTemplate jdbcTemplate;

    static final RowMapper<SandboxSession> SESSION_ROW_MAPPER =
            (rs, rowNum) -> new SandboxSession(
                    rs.getObject("id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    rs.getObject(
                            "authentication_session_binding",
                            UUID.class
                    ),
                    rs.getObject("synthetic_user_id", UUID.class),
                    rs.getObject(
                            "synthetic_organization_id",
                            UUID.class
                    ),
                    rs.getObject(
                            "synthetic_membership_id",
                            UUID.class
                    ),
                    SandboxSessionStatus.valueOf(
                            rs.getString("status")
                    ),
                    readInstant(rs, "created_at"),
                    readInstant(rs, "activated_at"),
                    readInstant(rs, "expires_at"),
                    readInstant(rs, "termination_requested_at"),
                    readInstant(rs, "terminated_at"),
                    readInstant(rs, "updated_at")
            );

    public JdbcSandboxSessionRepository(
            @Qualifier("persistentJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate
        );
    }

    @Override
    public SandboxSession reserve(
            UUID userId,
            UUID authenticationSessionBinding
    ) {

        requireLifecycleBoundary();

        try {

            return Objects.requireNonNull(
                    jdbcTemplate.queryForObject(
                            """
                            SELECT *
                            FROM public.reserve_sandbox_session(?, ?)
                            """,
                            SESSION_ROW_MAPPER,
                            Objects.requireNonNull(userId),
                            Objects.requireNonNull(
                                    authenticationSessionBinding
                            )
                    )
            );

        } catch (DataAccessException exception) {

            Throwable cause = exception.getMostSpecificCause();

            if (cause instanceof SQLException sqlException
                    && "55000".equals(sqlException.getSQLState())
                    && sqlException.getMessage() != null
                    && sqlException.getMessage().contains(
                            "An outstanding sandbox session already exists"
                    )) {

                throw new SandboxReservationConflictException(
                        "An outstanding sandbox session already exists.",
                        exception
                );
            }

            throw exception;
        }
    }

    @Override
    public Optional<SandboxSession> resolve(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    ) {

        requireLifecycleBoundary();

        return Optional.ofNullable(
                DataAccessUtils.singleResult(
                        jdbcTemplate.query(
                                """
                                SELECT *
                                FROM public.resolve_sandbox_session(
                                    ?, ?, ?
                                )
                                """,
                                SESSION_ROW_MAPPER,
                                Objects.requireNonNull(userId),
                                Objects.requireNonNull(
                                        authenticationSessionBinding
                                ),
                                Objects.requireNonNull(sessionId)
                        )
                )
        );
    }

    @Override
    public boolean requestTermination(
            UUID userId,
            UUID authenticationSessionBinding,
            UUID sessionId
    ) {

        requireLifecycleBoundary();

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public.request_sandbox_termination(
                            ?, ?, ?
                        )
                        """,
                        Boolean.class,
                        Objects.requireNonNull(userId),
                        Objects.requireNonNull(
                                authenticationSessionBinding
                        ),
                        Objects.requireNonNull(sessionId)
                )
        );
    }

    @Override
    public Optional<SandboxSession> requestTerminationDetails(

            UUID userId,

            UUID authenticationSessionBinding,

            UUID sessionId

    ) {

        requireLifecycleBoundary();

        return Optional.ofNullable(

                DataAccessUtils.singleResult(

                        jdbcTemplate.query(

                                """
                                SELECT *
                                FROM public.request_sandbox_termination_details(
                                    ?, ?, ?
                                )
                                """,

                                SESSION_ROW_MAPPER,

                                Objects.requireNonNull(userId),

                                Objects.requireNonNull(
                                        authenticationSessionBinding
                                ),

                                Objects.requireNonNull(sessionId)
                        )
                )
        );
    }

    private static Instant readInstant(
            ResultSet resultSet,
            String column
    ) throws SQLException {

        OffsetDateTime value = resultSet.getObject(
                column,
                OffsetDateTime.class
        );

        return value == null
                ? null
                : value.toInstant();
    }

    static void requireLifecycleBoundary() {

        if (TransactionSynchronizationManager
                .isActualTransactionActive()
                || TransactionSynchronizationManager
                .isSynchronizationActive()
                || !TransactionSynchronizationManager
                .getResourceMap().isEmpty()) {

            throw new IllegalTransactionStateException(
                    "Sandbox lifecycle operations must execute "
                            + "outside existing transactions"
            );
        }

        if (TenantContextHolder.current().isPresent()) {

            throw new IllegalTransactionStateException(
                    "Sandbox lifecycle operations must execute "
                            + "outside operational tenant contexts"
            );
        }
    }
}