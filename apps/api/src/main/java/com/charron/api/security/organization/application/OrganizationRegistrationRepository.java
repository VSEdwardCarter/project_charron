package com.charron.api.security.organization.application;

import com.charron.api.security.organization.domain.OrganizationRegistration;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrganizationRegistrationRepository {

    void insert(OrganizationRegistration registration);

    Optional<OrganizationRegistration> findById(
            UUID organizationId,
            UUID registrationId
    );

    List<OrganizationRegistration> findByOrganizationId(
            UUID organizationId
    );

}