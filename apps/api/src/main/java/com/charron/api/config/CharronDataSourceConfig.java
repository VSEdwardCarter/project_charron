package com.charron.api.config;

import com.charron.api.security.tenant.infrastructure.TenantAwareTransactionManager;
import com.zaxxer.hikari.HikariDataSource;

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

        return new JdbcTemplate(dataSource);
    }

    @Bean(name = "operationalJdbcTemplate")
    public JdbcTemplate operationalJdbcTemplate(
            @Qualifier("dataSource")
            HikariDataSource dataSource
    ) {

        return new JdbcTemplate(dataSource);
    }

    @Bean(name = "transactionManager")
    @Primary
    public PlatformTransactionManager transactionManager(
            @Qualifier("dataSource")
            HikariDataSource dataSource
    ) {

        return new TenantAwareTransactionManager(
                dataSource
        );
    }
}