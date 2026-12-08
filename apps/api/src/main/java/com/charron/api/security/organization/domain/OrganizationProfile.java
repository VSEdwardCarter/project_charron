package com.charron.api.security.organization.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record OrganizationProfile(

        UUID organizationId,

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

        Instant createdAt,

        Instant updatedAt

) {

    private static final Set<String> COUNTRY_CODES =
            Set.of(Locale.getISOCountries());

    public OrganizationProfile {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Update timestamp is required"
        );

        legalName = requiredText(
                legalName, 255, "Legal name"
        );

        countryCode = requiredText(
                countryCode, 2, "Country code"
        ).toUpperCase(Locale.ROOT);

        if (!COUNTRY_CODES.contains(countryCode)) {
            throw new IllegalArgumentException(
                    "Invalid country code"
            );
        }

        dbaName = optionalText(
                dbaName, 255, "DBA name"
        );

        businessStructure = optionalText(
                businessStructure, 50, "Business structure"
        );

        streetAddress = optionalText(
                streetAddress, 255, "Street address"
        );

        streetAddressLine2 = optionalText(
                streetAddressLine2, 255, "Street address line 2"
        );

        city = optionalText(
                city, 120, "City"
        );

        stateProvince = optionalText(
                stateProvince, 120, "State or province"
        );

        postalCode = optionalText(
                postalCode, 30, "Postal code"
        );

        businessPhone = optionalText(
                businessPhone, 50, "Business phone"
        );

        businessEmail = optionalText(
                businessEmail, 254, "Business email"
        );

        website = optionalText(
                website, 2048, "Website"
        );

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Update timestamp cannot precede creation timestamp"
            );
        }

    }

    private static String requiredText(
            String value,
            int maxLength,
            String field
    ) {

        String normalized = optionalText(
                value, maxLength, field
        );

        if (normalized == null) {
            throw new IllegalArgumentException(
                    field + " is required"
            );
        }

        return normalized;
    }

    private static String optionalText(
            String value,
            int maxLength,
            String field
    ) {

        if (value == null || value.isBlank()) {
            return null;
        }

        String normalized = value.strip();

        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(
                    field + " must not exceed "
                            + maxLength + " characters"
            );
        }

        return normalized;
    }

}