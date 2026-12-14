package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.security.sandbox.application.SandboxSessionLifecycleRepository;
import com.charron.api.security.sandbox.domain.SandboxSession;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
@ConditionalOnProperty(
        name = "charron.sandbox.lifecycle.enabled",
        havingValue = "true"
)
public class JdbcSandboxSessionLifecycleRepository
        implements SandboxSessionLifecycleRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcSandboxSessionLifecycleRepository(
            @Qualifier("persistentLifecycleDataSource")
            DataSource dataSource
    ) {

        this.jdbcTemplate = new JdbcTemplate(
                Objects.requireNonNull(dataSource)
        );
    }

    @Override
    public boolean activate(UUID sessionId) {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public.activate_sandbox_session(?)
                        """,
                        Boolean.class,
                        Objects.requireNonNull(sessionId)
                )
        );
    }

    @Override
    public boolean forceTermination(UUID sessionId) {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public.force_sandbox_termination(?)
                        """,
                        Boolean.class,
                        Objects.requireNonNull(sessionId)
                )
        );
    }

    @Override
    public boolean confirmTermination(UUID sessionId) {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public.confirm_sandbox_termination(?)
                        """,
                        Boolean.class,
                        Objects.requireNonNull(sessionId)
                )
        );
    }

    @Override
    public int expireSessions() {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        return Objects.requireNonNull(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public.expire_sandbox_sessions()
                        """,
                        Integer.class
                )
        );
    }

    @Override
    public int terminateForAuthenticationSession(
            UUID authenticationSessionBinding
    ) {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        return Objects.requireNonNull(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public
                            .terminate_sandboxes_for_authentication_session(
                                ?
                            )
                        """,
                        Integer.class,
                        Objects.requireNonNull(
                                authenticationSessionBinding
                        )
                )
        );
    }

    @Override
    public List<SandboxSession> findPending(int limit) {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        if (limit < 1 || limit > 100) {

            throw new IllegalArgumentException(
                    "Recovery batch size must be between 1 and 100"
            );
        }

        return List.copyOf(
                jdbcTemplate.query(
                        """
                        SELECT *
                        FROM public.find_pending_sandbox_sessions(?)
                        """,
                        JdbcSandboxSessionRepository
                                .SESSION_ROW_MAPPER,
                        limit
                )
        );
    }
}