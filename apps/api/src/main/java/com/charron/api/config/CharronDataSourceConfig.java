package com.charron.api.config;

import com.charron.api.security.sandbox.infrastructure.SandboxTransactionAuthorizer;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.infrastructure.ExecutionModeJdbcTemplate;
import com.charron.api.security.tenant.infrastructure.ExecutionModeTransactionManager;
import com.charron.api.security.tenant.infrastructure.PersistentJdbcTemplate;
import com.charron.api.security.tenant.infrastructure.TenantAwareTransactionManager;
import com.zaxxer.hikari.HikariDataSource;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class CharronDataSourceConfig {

    @Bean(name = "dataSource", destroyMethod = "close")
    @Primary
    public HikariDataSource dataSource(
            @Value("${spring.datasource.url}") String jdbcUrl,
            @Value("${spring.datasource.username}") String username,
            @Value("${spring.datasource.password}") String password,
            @Value("${spring.datasource.hikari.maximum-pool-size:10}")
            int maximumPoolSize,
            @Value("${spring.datasource.hikari.minimum-idle:0}")
            int minimumIdle
    ) {

        HikariDataSource dataSource = new HikariDataSource();

        dataSource.setJdbcUrl(jdbcUrl);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setPoolName("CHARRON-Operational");

        dataSource.setMaximumPoolSize(maximumPoolSize);
        dataSource.setMinimumIdle(minimumIdle);

        return dataSource;
    }

    @Bean(name = {"jdbcTemplate", "persistentJdbcTemplate"})
    @Primary
    public JdbcTemplate jdbcTemplate(
            @Qualifier("dataSource")
            HikariDataSource dataSource
    ) {

        return new PersistentJdbcTemplate(dataSource);
    }

    @Bean(name = "sandboxDataSource", destroyMethod = "close")
    @ConditionalOnProperty(
            name = "charron.sandbox.datasource.enabled",
            havingValue = "true"
    )
    public HikariDataSource sandboxDataSource(
            @Value("${charron.sandbox.datasource.url}")
            String jdbcUrl,
            @Value("${charron.sandbox.datasource.username}")
            String username,
            @Value("${charron.sandbox.datasource.password}")
            String password,
            @Value("${charron.sandbox.datasource.maximum-pool-size:5}")
            int maximumPoolSize,
            @Qualifier("dataSource")
            HikariDataSource persistentDataSource
    ) {

        if (jdbcUrl.equals(persistentDataSource.getJdbcUrl())) {

            throw new IllegalStateException(
                    "Sandbox and persistent datasource URLs must differ"
            );
        }

        HikariDataSource dataSource = new HikariDataSource();

        dataSource.setJdbcUrl(jdbcUrl);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setPoolName("CHARRON-Sandbox");

        dataSource.setMaximumPoolSize(maximumPoolSize);
        dataSource.setMinimumIdle(0);

        return dataSource;
    }

    @Bean(name = "organizationTransactionManager")
    public TenantAwareTransactionManager organizationTransactionManager(
            @Qualifier("dataSource")
            HikariDataSource dataSource
    ) {

        return new TenantAwareTransactionManager(
                dataSource,
                ExecutionMode.ORGANIZATION
        );
    }

    @Bean(name = "sandboxTransactionManager")
    @ConditionalOnProperty(
            name = "charron.sandbox.datasource.enabled",
            havingValue = "true"
    )
    public TenantAwareTransactionManager sandboxTransactionManager(
            @Qualifier("sandboxDataSource")
            HikariDataSource dataSource,
            SandboxTransactionAuthorizer sandboxAuthorizer
    ) {

        return new TenantAwareTransactionManager(
                dataSource,
                ExecutionMode.SANDBOX,
                sandboxAuthorizer
        );
    }

    @Bean(name = "operationalJdbcTemplate")
    public JdbcTemplate operationalJdbcTemplate(
            @Qualifier("dataSource")
            HikariDataSource dataSource,
            @Qualifier("sandboxDataSource")
            ObjectProvider<HikariDataSource> sandboxDataSource,
            @Qualifier("organizationTransactionManager")
            TenantAwareTransactionManager organizationManager,
            @Qualifier("sandboxTransactionManager")
            ObjectProvider<TenantAwareTransactionManager> sandboxManager
    ) {

        HikariDataSource sandbox =
                sandboxDataSource.getIfAvailable();

        TenantAwareTransactionManager sandboxTransaction =
                sandboxManager.getIfAvailable();

        if (sandbox == null && sandboxTransaction == null) {

            return new PersistentJdbcTemplate(dataSource);
        }

        if (sandbox == null || sandboxTransaction == null) {

            throw new IllegalStateException(
                    "Incomplete sandbox persistence configuration"
            );
        }

        return new ExecutionModeJdbcTemplate(
                dataSource,
                sandbox,
                organizationManager,
                sandboxTransaction
        );
    }

    @Bean(name = "transactionManager")
    @Primary
    public PlatformTransactionManager transactionManager(
            @Qualifier("organizationTransactionManager")
            TenantAwareTransactionManager organizationManager,
            @Qualifier("sandboxTransactionManager")
            ObjectProvider<TenantAwareTransactionManager> sandboxManager
    ) {

        TenantAwareTransactionManager sandbox =
                sandboxManager.getIfAvailable();

        if (sandbox == null) {

            return organizationManager;
        }

        return new ExecutionModeTransactionManager(
                organizationManager,
                sandbox
        );
    }
}