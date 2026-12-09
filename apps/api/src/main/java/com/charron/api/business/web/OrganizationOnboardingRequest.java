package com.charron.api.business.web;

import java.util.List;

public record OrganizationOnboardingRequest(

        String organizationName,

        String legalName,

        String dbaName,

        String businessStructure,

        String countryCode,

        String streetAddress,

        String streetAddressLine2,

        String city,

        String stateProvince,

        String postalCode,

        String businessPhone,

        String businessEmail,

        String website,

        List<Registration> registrations

) {

    public record Registration(

            String registrationType,

            String registrationValue

    ) {}

}