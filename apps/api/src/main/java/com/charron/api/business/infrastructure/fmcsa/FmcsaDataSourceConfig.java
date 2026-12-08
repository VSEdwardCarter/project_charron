package com.charron.api.business.infrastructure.fmcsa;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@ConditionalOnProperty(
        name = "charron.fmcsa.enabled",
        havingValue = "true"
)
public class FmcsaDataSourceConfig {

    @Bean(
            name = "fmcsaDataSource",
            destroyMethod = "close"
    )
    public HikariDataSource fmcsaDataSource(
            @Value("${FMCSA_JDBC_URL}") String jdbcUrl,
            @Value("${FMCSA_DB_USERNAME}") String username,
            @Value("${FMCSA_DB_PASSWORD}") String password
    ) {

        HikariDataSource dataSource =
                new HikariDataSource();

        dataSource.setJdbcUrl(jdbcUrl);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setPoolName("CHARRON-FMCSA");
        dataSource.setMaximumPoolSize(3);
        dataSource.setMinimumIdle(0);
        dataSource.setReadOnly(true);

        return dataSource;
    }

    @Bean("fmcsaJdbcTemplate")
    public JdbcTemplate fmcsaJdbcTemplate(
            @Qualifier("fmcsaDataSource")
            HikariDataSource dataSource
    ) {

        return new JdbcTemplate(dataSource);
    }

}