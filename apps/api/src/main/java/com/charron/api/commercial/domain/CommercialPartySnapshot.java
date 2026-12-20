package com.charron.api.commercial.domain;

import java.util.Objects;
import java.util.UUID;

public record CommercialPartySnapshot(

        UUID id,

        CommercialPartyRole role,

        int ordinal,

        UUID counterpartyId,

        CommercialPartyIdentity identity

) {

    public CommercialPartySnapshot {

        Objects.requireNonNull(
                id,
                "Commercial party ID is required"
        );

        Objects.requireNonNull(
                role,
                "Commercial party role is required"
        );

        if (ordinal <= 0) {

            throw new IllegalArgumentException(
                    "Commercial party ordinal must be positive"
            );
        }

        Objects.requireNonNull(
                identity,
                "Commercial party identity is required"
        );
    }
}