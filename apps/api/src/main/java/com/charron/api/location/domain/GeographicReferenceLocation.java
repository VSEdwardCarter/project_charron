package com.charron.api.location.domain;

import java.util.Objects;
import java.util.UUID;

public record GeographicReferenceLocation(
        UUID id,
        String name,
        String countryCode,
        String stateProvince,
        GeographicCoordinates coordinates,
        String sourceSystem,
        String sourceReference
) {

    public GeographicReferenceLocation {

        Objects.requireNonNull(
                id,
                "Geographic reference ID is required"
        );

        Objects.requireNonNull(
                coordinates,
                "Geographic coordinates are required"
        );

        name = requiredText(
                name,
                "Name",
                255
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

        stateProvince = optionalText(
                stateProvince,
                "State or province",
                100
        );

        sourceSystem = requiredText(
                sourceSystem,
                "Source system",
                100
        );

        sourceReference = requiredText(
                sourceReference,
                "Source reference",
                255
        );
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