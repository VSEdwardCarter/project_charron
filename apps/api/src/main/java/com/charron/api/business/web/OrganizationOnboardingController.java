package com.charron.api.business.web;

import com.charron.api.business.application.OrganizationOnboardingService;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationProfile;
import com.charron.api.security.organization.domain.OrganizationRegistration;
import com.charron.api.security.organization.domain.OrganizationStatus;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/business/onboarding")
public class OrganizationOnboardingController {

    private final OrganizationOnboardingService onboardingService;

    public OrganizationOnboardingController(
            OrganizationOnboardingService onboardingService
    ) {

        this.onboardingService = onboardingService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrganizationOnboardingResponse create(
            @AuthenticationPrincipal CharronPrincipal principal,
            @RequestBody OrganizationOnboardingRequest request
    ) {

        if (principal == null || principal.getUserId() == null) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED
            );
        }

        try {

            UUID organizationId = UUID.randomUUID();

            Instant now = Instant.now();

            Organization organization = new Organization(
                    organizationId,
                    request.organizationName(),
                    OrganizationStatus.ACTIVE,
                    now,
                    now
            );

            OrganizationProfile profile =
                    new OrganizationProfile(
                            organizationId,
                            request.legalName(),
                            request.dbaName(),
                            request.businessStructure(),
                            request.countryCode(),
                            request.streetAddress(),
                            request.streetAddressLine2(),
                            request.city(),
                            request.stateProvince(),
                            request.postalCode(),
                            request.businessPhone(),
                            request.businessEmail(),
                            request.website(),
                            now,
                            now
                    );

            List<OrganizationRegistration> registrations =
                    createRegistrations(
                            organizationId,
                            request.registrations(),
                            now
                    );

            UUID persistedOrganizationId =
                    onboardingService.create(
                            principal,
                            organization,
                            profile,
                            registrations
                    );

            return new OrganizationOnboardingResponse(
                    persistedOrganizationId
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage()
            );
        }
    }

    private List<OrganizationRegistration> createRegistrations(
            UUID organizationId,
            List<OrganizationOnboardingRequest.Registration>
                    registrations,
            Instant now
    ) {

        if (registrations == null || registrations.isEmpty()) {

            return List.of();
        }

        return registrations.stream()
                .map(registration -> {

                    if (registration == null) {

                        throw new IllegalArgumentException(
                                "Registration must not be null"
                        );
                    }

                    return new OrganizationRegistration(
                            UUID.randomUUID(),
                            organizationId,
                            registration.registrationType(),
                            registration.registrationValue(),
                            "SELF_REPORTED",
                            now,
                            now
                    );

                })
                .toList();
    }

}