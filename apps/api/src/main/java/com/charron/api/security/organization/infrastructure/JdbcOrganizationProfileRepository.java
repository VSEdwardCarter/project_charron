package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.organization.application.OrganizationProfileRepository;
import com.charron.api.security.organization.domain.OrganizationProfile;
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
public class JdbcOrganizationProfileRepository
        implements OrganizationProfileRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrganizationProfileRepository(
            @Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<OrganizationProfile>
            PROFILE_ROW_MAPPER =
            (rs, rowNum) -> new OrganizationProfile(
                    rs.getObject("organization_id", UUID.class),
                    rs.getString("legal_name"),
                    rs.getString("dba_name"),
                    rs.getString("business_structure"),
                    rs.getString("country_code"),
                    rs.getString("street_address"),
                    rs.getString("street_address_line_2"),
                    rs.getString("city"),
                    rs.getString("state_province"),
                    rs.getString("postal_code"),
                    rs.getString("business_phone"),
                    rs.getString("business_email"),
                    rs.getString("website"),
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
    public void insert(OrganizationProfile profile) {

        Objects.requireNonNull(
                profile,
                "Organization profile is required"
        );

        jdbcTemplate.update("""
                INSERT INTO organization_profiles (
                    organization_id,
                    legal_name,
                    dba_name,
                    business_structure,
                    country_code,
                    street_address,
                    street_address_line_2,
                    city,
                    state_province,
                    postal_code,
                    business_phone,
                    business_email,
                    website,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?
                )
                """,
                profile.organizationId(),
                profile.legalName(),
                profile.dbaName(),
                profile.businessStructure(),
                profile.countryCode(),
                profile.streetAddress(),
                profile.streetAddressLine2(),
                profile.city(),
                profile.stateProvince(),
                profile.postalCode(),
                profile.businessPhone(),
                profile.businessEmail(),
                profile.website(),
                profile.createdAt().atOffset(ZoneOffset.UTC),
                profile.updatedAt().atOffset(ZoneOffset.UTC)
        );
    }

    @Override
    public Optional<OrganizationProfile> findByOrganizationId(
            UUID organizationId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        List<OrganizationProfile> results =
                jdbcTemplate.query("""
                        SELECT
                            organization_id,
                            legal_name,
                            dba_name,
                            business_structure,
                            country_code,
                            street_address,
                            street_address_line_2,
                            city,
                            state_province,
                            postal_code,
                            business_phone,
                            business_email,
                            website,
                            created_at,
                            updated_at
                        FROM organization_profiles
                        WHERE organization_id = ?
                        """,
                        PROFILE_ROW_MAPPER,
                        organizationId
                );

        return results.stream().findFirst();
    }
}