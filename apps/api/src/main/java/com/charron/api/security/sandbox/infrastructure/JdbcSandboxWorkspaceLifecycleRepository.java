package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.security.sandbox.application.SandboxWorkspaceLifecycleRepository;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

@Repository
@ConditionalOnProperty(
        name = "charron.sandbox.lifecycle.enabled",
        havingValue = "true"
)
public class JdbcSandboxWorkspaceLifecycleRepository
        implements SandboxWorkspaceLifecycleRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcSandboxWorkspaceLifecycleRepository(
            @Qualifier("sandboxLifecycleDataSource")
            DataSource dataSource
    ) {

        this.jdbcTemplate = new JdbcTemplate(
                Objects.requireNonNull(dataSource)
        );
    }

    @Override
    public UUID provision(
            UUID sessionId,
            UUID syntheticUserId,
            UUID syntheticOrganizationId,
            UUID syntheticMembershipId,
            Instant expiresAt
    ) {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        OffsetDateTime expiration = OffsetDateTime.ofInstant(
                Objects.requireNonNull(expiresAt),
                ZoneOffset.UTC
        );

        return Objects.requireNonNull(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public.provision_sandbox_workspace(
                            ?, ?, ?, ?, ?
                        )
                        """,
                        UUID.class,
                        Objects.requireNonNull(sessionId),
                        Objects.requireNonNull(syntheticUserId),
                        Objects.requireNonNull(
                                syntheticOrganizationId
                        ),
                        Objects.requireNonNull(
                                syntheticMembershipId
                        ),
                        expiration
                )
        );
    }

    @Override
    public boolean terminate(
            UUID sessionId,
            UUID syntheticOrganizationId
    ) {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public.terminate_sandbox_workspace(
                            ?, ?
                        )
                        """,
                        Boolean.class,
                        Objects.requireNonNull(sessionId),
                        Objects.requireNonNull(
                                syntheticOrganizationId
                        )
                )
        );
    }
}