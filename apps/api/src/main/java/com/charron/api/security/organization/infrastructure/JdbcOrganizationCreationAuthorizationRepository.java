package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.organization.application.OrganizationCreationAuthorizationRepository;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcOrganizationCreationAuthorizationRepository
        implements OrganizationCreationAuthorizationRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrganizationCreationAuthorizationRepository(
            @Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate
        );
    }

    @Override
    public boolean canCreateOrganization(UUID userId) {

        if (userId == null) {
            return false;
        }

        Boolean authorized = jdbcTemplate.queryForObject(
                """
                SELECT public.can_create_organization(?)
                """,
                Boolean.class,
                userId
        );

        return Boolean.TRUE.equals(authorized);
    }
}