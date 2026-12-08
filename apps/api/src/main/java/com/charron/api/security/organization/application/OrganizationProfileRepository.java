package com.charron.api.security.organization.application;

import com.charron.api.security.organization.domain.OrganizationProfile;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationProfileRepository {

    void insert(OrganizationProfile profile);

    Optional<OrganizationProfile> findByOrganizationId(
            UUID organizationId
    );

}