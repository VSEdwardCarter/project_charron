package com.charron.api.business.application;

import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationProfile;
import com.charron.api.security.organization.domain.OrganizationRegistration;

import java.util.List;
import java.util.UUID;

public interface OrganizationOnboardingRepository {

    UUID create(
            UUID userId,
            Organization organization,
            OrganizationProfile profile,
            List<OrganizationRegistration> registrations
    );

}