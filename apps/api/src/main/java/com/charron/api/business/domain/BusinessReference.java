package com.charron.api.business.domain;

import java.util.Objects;

public record BusinessReference(

        String source,

        String registrationType,

        String registrationValue,

        String legalName,

        String dbaName,

        String businessStructure,

        String registrationStatus,

        String countryCode,

        String streetAddress,

        String city,

        String stateProvince,

        String postalCode

) {

    public BusinessReference {

        Objects.requireNonNull(
                source,
                "Reference source is required"
        );

        Objects.requireNonNull(
                registrationType,
                "Registration type is required"
        );

        Objects.requireNonNull(
                registrationValue,
                "Registration value is required"
        );

    }
}