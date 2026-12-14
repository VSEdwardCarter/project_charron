package com.charron.api.config;

import com.zaxxer.hikari.HikariDataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(
        name = "charron.sandbox.lifecycle.enabled",
        havingValue = "true"
)
public class SandboxLifecycleDataSourceConfig {

    @Bean(
            name = "persistentLifecycleDataSource",
            destroyMethod = "close"
    )
    public HikariDataSource persistentLifecycleDataSource(
            @Qualifier("dataSource")
            HikariDataSource persistentDataSource,

            @Value("${charron.sandbox.lifecycle.persistent.username}")
            String username,

            @Value("${charron.sandbox.lifecycle.persistent.password}")
            String password,

            @Value("${charron.sandbox.lifecycle.maximum-pool-size:2}")
            int maximumPoolSize
    ) {

        requireDistinctUsername(
                username,
                persistentDataSource.getUsername()
        );

        return createDataSource(
                persistentDataSource.getJdbcUrl(),
                username,
                password,
                "CHARRON-Persistent-Lifecycle",
                maximumPoolSize
        );
    }

    @Bean(
            name = "sandboxLifecycleDataSource",
            destroyMethod = "close"
    )
    public HikariDataSource sandboxLifecycleDataSource(
            @Qualifier("dataSource")
            HikariDataSource persistentDataSource,

            @Value("${charron.sandbox.datasource.url}")
            String jdbcUrl,

            @Value("${charron.sandbox.datasource.username}")
            String runtimeUsername,

            @Value("${charron.sandbox.lifecycle.sandbox.username}")
            String username,

            @Value("${charron.sandbox.lifecycle.sandbox.password}")
            String password,

            @Value("${charron.sandbox.lifecycle.maximum-pool-size:2}")
            int maximumPoolSize
    ) {

        if (jdbcUrl.equals(persistentDataSource.getJdbcUrl())) {

            throw new IllegalStateException(
                    "Sandbox lifecycle datasource must not "
                            + "target the persistent datasource"
            );
        }

        requireDistinctUsername(
                username,
                runtimeUsername
        );

        return createDataSource(
                jdbcUrl,
                username,
                password,
                "CHARRON-Sandbox-Lifecycle",
                maximumPoolSize
        );
    }

    private HikariDataSource createDataSource(
            String jdbcUrl,
            String username,
            String password,
            String poolName,
            int maximumPoolSize
    ) {

        if (jdbcUrl.isBlank()
                || username.isBlank()
                || password.isBlank()) {

            throw new IllegalStateException(
                    "Incomplete lifecycle datasource configuration: "
                            + poolName
            );
        }

        if (maximumPoolSize < 1) {

            throw new IllegalArgumentException(
                    "Lifecycle pool size must be positive"
            );
        }

        HikariDataSource dataSource =
                new HikariDataSource();

        dataSource.setJdbcUrl(jdbcUrl);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setPoolName(poolName);

        dataSource.setMaximumPoolSize(maximumPoolSize);
        dataSource.setMinimumIdle(0);

        dataSource.setConnectionTimeout(5_000);
        dataSource.setValidationTimeout(2_000);

        dataSource.addDataSourceProperty("connectTimeout", "5");
        dataSource.addDataSourceProperty("socketTimeout", "15");
        dataSource.addDataSourceProperty("tcpKeepAlive", "true");

        return dataSource;
    }

    private void requireDistinctUsername(
            String lifecycleUsername,
            String runtimeUsername
    ) {

        if (runtimeUsername.isBlank()
                || lifecycleUsername.equals(runtimeUsername)) {

            throw new IllegalStateException(
                    "Lifecycle and runtime accounts must be "
                            + "configured separately"
            );
        }
    }
}