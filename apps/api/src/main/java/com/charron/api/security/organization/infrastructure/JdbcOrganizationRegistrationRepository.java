package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.organization.application.OrganizationRegistrationRepository;
import com.charron.api.security.organization.domain.OrganizationRegistration;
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
public class JdbcOrganizationRegistrationRepository
        implements OrganizationRegistrationRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrganizationRegistrationRepository(
            @Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<OrganizationRegistration>
            REGISTRATION_ROW_MAPPER =
            (rs, rowNum) -> new OrganizationRegistration(
                    rs.getObject("id", UUID.class),
                    rs.getObject("organization_id", UUID.class),
                    rs.getString("registration_type"),
                    rs.getString("registration_value"),
                    rs.getString("source"),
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
    public void insert(
            OrganizationRegistration registration
    ) {

        Objects.requireNonNull(
                registration,
                "Organization registration is required"
        );

        jdbcTemplate.update("""
                INSERT INTO organization_registrations (
                    id,
                    organization_id,
                    registration_type,
                    registration_value,
                    source,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                registration.id(),
                registration.organizationId(),
                registration.registrationType(),
                registration.registrationValue(),
                registration.source(),
                registration.createdAt().atOffset(ZoneOffset.UTC),
                registration.updatedAt().atOffset(ZoneOffset.UTC)
        );
    }

    @Override
    public Optional<OrganizationRegistration> findById(
            UUID organizationId,
            UUID registrationId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                registrationId,
                "Registration ID is required"
        );

        List<OrganizationRegistration> results =
                jdbcTemplate.query("""
                        SELECT
                            id,
                            organization_id,
                            registration_type,
                            registration_value,
                            source,
                            created_at,
                            updated_at
                        FROM organization_registrations
                        WHERE organization_id = ?
                          AND id = ?
                        """,
                        REGISTRATION_ROW_MAPPER,
                        organizationId,
                        registrationId
                );

        return results.stream().findFirst();
    }

    @Override
    public List<OrganizationRegistration> findByOrganizationId(
            UUID organizationId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        return jdbcTemplate.query("""
                SELECT
                    id,
                    organization_id,
                    registration_type,
                    registration_value,
                    source,
                    created_at,
                    updated_at
                FROM organization_registrations
                WHERE organization_id = ?
                ORDER BY
                    registration_type,
                    registration_value,
                    id
                """,
                REGISTRATION_ROW_MAPPER,
                organizationId
        );
    }
}