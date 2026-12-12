package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.organization.application.OrganizationRepository;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcOrganizationRepository
        implements OrganizationRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrganizationRepository(
            @Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<Organization>
            ORGANIZATION_ROW_MAPPER =
            (rs, rowNum) -> new Organization(
                    rs.getObject("id", UUID.class),
                    rs.getString("name"),
                    OrganizationStatus.valueOf(
                            rs.getString("status")
                    ),
                    rs.getObject(
                            "created_at",
                            OffsetDateTime.class
                    ).toInstant(),
                    rs.getObject(
                            "updated_at",
                            OffsetDateTime.class
                    ).toInstant()
            );

    @Override
    public void insert(Organization organization) {

        Objects.requireNonNull(
                organization,
                "Organization is required"
        );

        jdbcTemplate.update("""
                INSERT INTO organizations (
                    id,
                    name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?)
                """,
                organization.id(),
                organization.name(),
                organization.status().name(),
                organization.createdAt().atOffset(ZoneOffset.UTC),
                organization.updatedAt().atOffset(ZoneOffset.UTC)
        );
    }

    @Override
    public Optional<Organization> findById(
            UUID organizationId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        List<Organization> results = jdbcTemplate.query("""
                SELECT
                    id,
                    name,
                    status,
                    created_at,
                    updated_at
                FROM organizations
                WHERE id = ?
                """,
                ORGANIZATION_ROW_MAPPER,
                organizationId
        );

        return results.stream().findFirst();
    }

}