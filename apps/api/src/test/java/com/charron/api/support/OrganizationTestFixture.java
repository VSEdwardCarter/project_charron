package com.charron.api.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

public final class OrganizationTestFixture {

    private OrganizationTestFixture() {
    }

    public static UUID create(JdbcTemplate jdbcTemplate) {

        UUID organizationId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO organizations (
                    id,
                    name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, 'ACTIVE',
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                organizationId,
                "Test Organization " + organizationId
        );

        return organizationId;
    }

    public static void delete(
            JdbcTemplate jdbcTemplate,
            UUID organizationId
    ) {

        jdbcTemplate.update("""
                DELETE FROM organizations
                WHERE id = ?
                """,
                organizationId
        );
    }
}