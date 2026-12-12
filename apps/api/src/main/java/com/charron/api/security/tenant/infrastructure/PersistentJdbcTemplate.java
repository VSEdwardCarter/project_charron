package com.charron.api.security.tenant.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.Objects;

public final class PersistentJdbcTemplate
        extends JdbcTemplate {

    public PersistentJdbcTemplate(DataSource dataSource) {

        super(Objects.requireNonNull(dataSource));
    }

    @Override
    public DataSource getDataSource() {

        TransactionContextGuard.validatePersistentAccess();

        return super.getDataSource();
    }
}