package com.charron.api.business.infrastructure.charron;

import com.charron.api.business.application.OrganizationOnboardingRepository;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationProfile;
import com.charron.api.security.organization.domain.OrganizationRegistration;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcOrganizationOnboardingRepository
        implements OrganizationOnboardingRepository {

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;

    public JdbcOrganizationOnboardingRepository(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
        this.jsonMapper = Objects.requireNonNull(jsonMapper);
    }

    @Override
    public UUID create(
            UUID userId,
            Organization organization,
            OrganizationProfile profile,
            List<OrganizationRegistration> registrations
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(organization);
        Objects.requireNonNull(profile);
        Objects.requireNonNull(registrations);

        String profileJson = jsonMapper.writeValueAsString(
                buildProfile(profile)
        );

        String registrationsJson = jsonMapper.writeValueAsString(
                registrations.stream()
                        .map(this::buildRegistration)
                        .toList()
        );

        UUID organizationId = jdbcTemplate.queryForObject(
                """
                SELECT public.create_organization(
                    ?,
                    ?,
                    CAST(? AS jsonb),
                    CAST(? AS jsonb)
                )
                """,
                UUID.class,
                userId,
                organization.name(),
                profileJson,
                registrationsJson
        );

        return Objects.requireNonNull(
                organizationId,
                "Organization provisioning returned no ID"
        );
    }

    private Map<String, Object> buildProfile(
            OrganizationProfile profile
    ) {

        Map<String, Object> values = new LinkedHashMap<>();

        values.put("legalName", profile.legalName());
        values.put("dbaName", profile.dbaName());
        values.put("businessStructure", profile.businessStructure());
        values.put("countryCode", profile.countryCode());
        values.put("streetAddress", profile.streetAddress());
        values.put("streetAddressLine2", profile.streetAddressLine2());
        values.put("city", profile.city());
        values.put("stateProvince", profile.stateProvince());
        values.put("postalCode", profile.postalCode());
        values.put("businessPhone", profile.businessPhone());
        values.put("businessEmail", profile.businessEmail());
        values.put("website", profile.website());

        return values;
    }

    private Map<String, String> buildRegistration(
            OrganizationRegistration registration
    ) {

        return Map.of(
                "registrationType",
                registration.registrationType(),
                "registrationValue",
                registration.registrationValue()
        );
    }
}