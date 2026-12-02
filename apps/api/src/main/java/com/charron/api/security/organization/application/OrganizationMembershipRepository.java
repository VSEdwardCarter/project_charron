package com.charron.api.security.organization.application;

import com.charron.api.security.organization.domain.OrganizationMembership;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrganizationMembershipRepository {

    void insert(OrganizationMembership membership);

    Optional<OrganizationMembership> findById(
            UUID membershipId
    );

    Optional<OrganizationMembership> findByOrganizationIdAndUserId(
            UUID organizationId,
            UUID userId
    );

    List<OrganizationMembership> findByUserId(
            UUID userId
    );

    List<OrganizationMembership> findByOrganizationId(
            UUID organizationId
    );

}