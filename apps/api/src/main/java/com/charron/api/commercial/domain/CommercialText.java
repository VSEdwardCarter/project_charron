package com.charron.api.commercial.domain;

import java.util.Locale;

final class CommercialText {

    private CommercialText() {
    }

    static String required(
            String value,
            String field,
            int maximumLength
    ) {

        String normalized = optional(
                value,
                field,
                maximumLength
        );

        if (normalized == null) {

            throw new IllegalArgumentException(
                    field + " is required"
            );
        }

        return normalized;
    }

    static String optional(
            String value,
            String field,
            int maximumLength
    ) {

        if (value == null) {

            return null;
        }

        String normalized = value.strip();

        if (normalized.isBlank()) {

            return null;
        }

        if (normalized.codePointCount(
                0,
                normalized.length()
        ) > maximumLength) {

            throw new IllegalArgumentException(
                    field + " cannot exceed "
                            + maximumLength
                            + " characters"
            );
        }

        return normalized;
    }

    static String countryCode(String value) {

        String normalized = optional(
                value,
                "Country code",
                2
        );

        if (normalized == null) {

            return null;
        }

        if (!normalized.matches("[A-Za-z]{2}")) {

            throw new IllegalArgumentException(
                    "Country code must contain two letters"
            );
        }

        return normalized.toUpperCase(Locale.ROOT);
    }

    static String registrationNumber(
            String value,
            String field
    ) {

        String normalized = optional(
                value,
                field,
                20
        );

        if (normalized == null) {

            return null;
        }

        if (!normalized.matches("[0-9]+")) {

            throw new IllegalArgumentException(
                    field + " must contain only digits"
            );
        }

        return normalized;
    }
}