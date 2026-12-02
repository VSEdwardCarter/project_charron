package com.charron.api.security.organization.application;

import com.charron.api.security.organization.domain.Organization;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationRepository {

    void insert(Organization organization);

    Optional<Organization> findById(UUID organizationId);

}