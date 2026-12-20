package com.charron.api.commercial.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CommercialCounterparty(

        UUID id,

        UUID organizationId,

        String reference,

        CommercialPartyIdentity identity,

        String taxIdentifier,

        Instant createdAt,

        Instant updatedAt

) {

    public CommercialCounterparty {

        Objects.requireNonNull(
                id,
                "Counterparty ID is required"
        );

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        reference = CommercialText.optional(
                reference,
                "Counterparty reference",
                100
        );

        Objects.requireNonNull(
                identity,
                "Counterparty identity is required"
        );

        taxIdentifier = CommercialText.optional(
                taxIdentifier,
                "Tax identifier",
                100
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Update timestamp is required"
        );

        if (updatedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Update timestamp cannot precede "
                            + "creation timestamp"
            );
        }
    }
}