package com.charron.api.business.application;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationProfile;
import com.charron.api.security.organization.domain.OrganizationRegistration;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class OrganizationOnboardingService {

    private final OrganizationOnboardingRepository repository;

    private final OrganizationAuthorizationService
            authorizationService;

    public OrganizationOnboardingService(
            OrganizationOnboardingRepository repository,
            OrganizationAuthorizationService authorizationService
    ) {

        this.repository =
                Objects.requireNonNull(repository);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    public UUID create(
            CharronPrincipal principal,
            Organization organization,
            OrganizationProfile profile,
            List<OrganizationRegistration> registrations
    ) {

        if (principal == null || principal.getUserId() == null) {

            throw new AuthenticationCredentialsNotFoundException(
                    "Authenticated user is required"
            );
        }

        authorizationService
                .requireOrganizationCreationPermission(principal);

        Objects.requireNonNull(
                organization,
                "Organization is required"
        );

        Objects.requireNonNull(
                profile,
                "Organization profile is required"
        );

        List<OrganizationRegistration> validatedRegistrations =
                registrations == null
                        ? List.of()
                        : List.copyOf(registrations);

        validate(
                organization,
                profile,
                validatedRegistrations
        );

        return repository.create(
                principal.getUserId(),
                organization,
                profile,
                validatedRegistrations
        );
    }

    private void validate(
            Organization organization,
            OrganizationProfile profile,
            List<OrganizationRegistration> registrations
    ) {

        if (!organization.isActive()) {

            throw new IllegalArgumentException(
                    "New organization must be active"
            );
        }

        if (!organization.id().equals(
                profile.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Organization profile does not match organization"
            );
        }

        Set<List<String>> registrationKeys = new HashSet<>();

        for (OrganizationRegistration registration : registrations) {

            if (!organization.id().equals(
                    registration.organizationId()
            )) {

                throw new IllegalArgumentException(
                        "Registration does not match organization"
                );
            }

            if (!"SELF_REPORTED".equals(registration.source())) {

                throw new IllegalArgumentException(
                        "Onboarding registrations must be self-reported"
                );
            }

            boolean added = registrationKeys.add(
                    List.of(
                            registration.registrationType(),
                            registration.registrationValue()
                    )
            );

            if (!added) {

                throw new IllegalArgumentException(
                        "Duplicate organization registration"
                );
            }
        }
    }
}