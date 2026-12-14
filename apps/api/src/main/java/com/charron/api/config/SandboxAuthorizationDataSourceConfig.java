package com.charron.api.config;

import com.charron.api.security.sandbox.infrastructure.SandboxTransactionAuthorizer;
import com.zaxxer.hikari.HikariDataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(
        name = {
                "charron.sandbox.datasource.enabled",
                "charron.sandbox.lifecycle.enabled"
        },
        havingValue = "true"
)
public class SandboxAuthorizationDataSourceConfig {

    @Bean(
            name = "sandboxIssuerDataSource",
            destroyMethod = "close"
    )
    public HikariDataSource sandboxIssuerDataSource(
            @Qualifier("sandboxDataSource")
            HikariDataSource runtimeDataSource,

            @Qualifier("sandboxLifecycleDataSource")
            HikariDataSource lifecycleDataSource,

            @Qualifier("dataSource")
            HikariDataSource persistentDataSource,

            @Value("${charron.sandbox.authorization.issuer.username}")
            String username,

            @Value("${charron.sandbox.authorization.issuer.password}")
            String password,

            @Value("${charron.sandbox.authorization.issuer.maximum-pool-size:5}")
            int maximumPoolSize
    ) {

        if (username.isBlank() || password.isBlank()) {

            throw new IllegalStateException(
                    "Incomplete sandbox issuer credentials"
            );
        }

        if (username.equals(runtimeDataSource.getUsername())
                || username.equals(
                lifecycleDataSource.getUsername()
        )
                || username.equals(
                persistentDataSource.getUsername()
        )) {

            throw new IllegalStateException(
                    "Sandbox issuer requires a dedicated account"
            );
        }

        String jdbcUrl = runtimeDataSource.getJdbcUrl();

        if (jdbcUrl.equals(
                persistentDataSource.getJdbcUrl()
        )) {

            throw new IllegalStateException(
                    "Sandbox issuer must not target "
                            + "the persistent database"
            );
        }

        if (!jdbcUrl.equals(
                lifecycleDataSource.getJdbcUrl()
        )) {

            throw new IllegalStateException(
                    "Sandbox issuer and lifecycle database mismatch"
            );
        }

        if (maximumPoolSize < 1) {

            throw new IllegalArgumentException(
                    "Issuer pool size must be positive"
            );
        }

        HikariDataSource dataSource =
                new HikariDataSource();

        dataSource.setJdbcUrl(jdbcUrl);
        dataSource.setUsername(username);
        dataSource.setPassword(password);

        dataSource.setPoolName(
                "CHARRON-Sandbox-Authorization-Issuer"
        );

        dataSource.setMaximumPoolSize(maximumPoolSize);
        dataSource.setMinimumIdle(0);

        dataSource.setAutoCommit(true);
        dataSource.setReadOnly(false);

        dataSource.setTransactionIsolation(
                "TRANSACTION_READ_COMMITTED"
        );

        // Bound connection acquisition and validation.

        dataSource.setConnectionTimeout(5_000);
        dataSource.setValidationTimeout(2_000);

        // PostgreSQL JDBC network timeouts, in seconds.

        dataSource.addDataSourceProperty(
                "connectTimeout",
                "5"
        );

        dataSource.addDataSourceProperty(
                "socketTimeout",
                "15"
        );

        dataSource.addDataSourceProperty(
                "tcpKeepAlive",
                "true"
        );

        return dataSource;
    }

    @Bean
    public SandboxTransactionAuthorizer sandboxTransactionAuthorizer(
            @Qualifier("persistentLifecycleDataSource")
            HikariDataSource persistentLifecycleDataSource,

            @Qualifier("sandboxIssuerDataSource")
            HikariDataSource sandboxIssuerDataSource
    ) {

        return new SandboxTransactionAuthorizer(
                persistentLifecycleDataSource,
                sandboxIssuerDataSource
        );
    }
}