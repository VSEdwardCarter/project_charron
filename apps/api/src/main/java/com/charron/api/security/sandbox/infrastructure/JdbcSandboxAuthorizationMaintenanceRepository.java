package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.security.sandbox.application.SandboxAuthorizationMaintenanceRepository;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;

import java.util.Objects;

@Repository
@ConditionalOnProperty(
        name = "charron.sandbox.lifecycle.enabled",
        havingValue = "true"
)
public class JdbcSandboxAuthorizationMaintenanceRepository
        implements SandboxAuthorizationMaintenanceRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcSandboxAuthorizationMaintenanceRepository(
            @Qualifier("sandboxLifecycleDataSource")
            DataSource dataSource
    ) {

        this.jdbcTemplate = new JdbcTemplate(
                Objects.requireNonNull(dataSource)
        );

        this.jdbcTemplate.setQueryTimeout(10);
    }

    @Override
    public int cleanupCompletedAuthorizations(int batchSize) {

        JdbcSandboxSessionRepository.requireLifecycleBoundary();

        if (batchSize < 1 || batchSize > 1000) {

            throw new IllegalArgumentException(
                    "Authorization cleanup batch size "
                            + "must be between 1 and 1000"
            );
        }

        return Objects.requireNonNull(
                jdbcTemplate.queryForObject(
                        """
                        SELECT public
                            .cleanup_sandbox_transaction_authorizations(?)
                        """,
                        Integer.class,
                        batchSize
                )
        );
    }
}
