package com.charron.api.location.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record OperationalLocation(
        UUID id,
        UUID organizationId,
        UUID geographicReferenceId,
        String name,
        LocationType locationType,
        String streetAddress,
        String streetAddressLine2,
        String city,
        String stateProvince,
        String postalCode,
        String countryCode,
        GeographicCoordinates coordinates,
        CoordinateSource coordinateSource,
        Instant createdAt,
        Instant updatedAt
) {

    public OperationalLocation {

        Objects.requireNonNull(
                id,
                "Operational location ID is required"
        );

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                locationType,
                "Location type is required"
        );

        Objects.requireNonNull(
                coordinates,
                "Geographic coordinates are required"
        );

        Objects.requireNonNull(
                coordinateSource,
                "Coordinate source is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Update timestamp is required"
        );

        name = requiredText(
                name,
                "Name",
                255
        );

        streetAddress = optionalText(
                streetAddress,
                "Street address",
                255
        );

        streetAddressLine2 = optionalText(
                streetAddressLine2,
                "Street address line 2",
                255
        );

        city = optionalText(
                city,
                "City",
                150
        );

        stateProvince = optionalText(
                stateProvince,
                "State or province",
                100
        );

        postalCode = optionalText(
                postalCode,
                "Postal code",
                30
        );

        countryCode = requiredText(
                countryCode,
                "Country code",
                2
        );

        if (!countryCode.matches("[A-Z]{2}")) {

            throw new IllegalArgumentException(
                    "Country code must contain two uppercase letters"
            );
        }

        if (updatedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Update timestamp cannot precede creation timestamp"
            );
        }
    }

    private static String requiredText(
            String value,
            String field,
            int maxLength
    ) {

        if (value == null || value.isBlank()) {

            throw new IllegalArgumentException(
                    field + " is required"
            );
        }

        return optionalText(
                value,
                field,
                maxLength
        );
    }

    private static String optionalText(
            String value,
            String field,
            int maxLength
    ) {

        if (value == null || value.isBlank()) {

            return null;
        }

        String normalized = value.trim();

        if (normalized.length() > maxLength) {

            throw new IllegalArgumentException(
                    field + " must not exceed "
                            + maxLength + " characters"
            );
        }

        return normalized;
    }
}