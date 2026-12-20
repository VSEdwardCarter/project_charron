package com.charron.api.routing.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public record RoutingProvenance(

        String provider,

        Optional<String> providerVersion,

        Optional<String> datasetReference,

        Instant calculatedAt

) {

    public RoutingProvenance {

        provider = requireText(
                provider,
                "Routing provider"
        );

        providerVersion = Objects.requireNonNull(
                providerVersion,
                "Provider version optional is required"
        ).map(value -> requireText(
                value,
                "Provider version"
        ));

        datasetReference = Objects.requireNonNull(
                datasetReference,
                "Dataset reference optional is required"
        ).map(value -> requireText(
                value,
                "Dataset reference"
        ));

        Objects.requireNonNull(
                calculatedAt,
                "Routing calculation timestamp is required"
        );
    }

    private static String requireText(

            String value,

            String description

    ) {

        Objects.requireNonNull(
                value,
                description + " is required"
        );

        if (value.isBlank()) {

            throw new IllegalArgumentException(
                    description + " cannot be blank"
            );
        }

        return value.trim();
    }
}