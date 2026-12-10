package com.charron.api.security.organization.application;

import java.util.UUID;

public interface OrganizationCreationAuthorizationRepository {

    boolean canCreateOrganization(UUID userId);
}