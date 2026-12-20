package com.charron.api.commercial.application;

import com.charron.api.commercial.domain.*;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record CommercialAgreementInput(

        CommercialTerms terms,

        List<PartyInput> parties,

        List<CompensationInput> compensation

) {

    public static final int MAX_PARTIES = 100;

    public static final int MAX_COMPENSATION_COMPONENTS = 100;

    public CommercialAgreementInput {

        Objects.requireNonNull(
                terms,
                "Commercial terms are required"
        );

        parties = List.copyOf(
                Objects.requireNonNull(
                        parties,
                        "Commercial parties are required"
                )
        );

        compensation = List.copyOf(
                Objects.requireNonNull(
                        compensation,
                        "Commercial compensation is required"
                )
        );

        if (parties.size() > MAX_PARTIES) {

            throw new IllegalArgumentException(
                    "Too many commercial parties"
            );
        }

        if (compensation.size()
                > MAX_COMPENSATION_COMPONENTS) {

            throw new IllegalArgumentException(
                    "Too many compensation components"
            );
        }
    }

    public record PartyInput(

            CommercialPartyRole role,

            UUID counterpartyId,

            CommercialPartyIdentity identity

    ) {

        public PartyInput {

            Objects.requireNonNull(
                    role,
                    "Commercial party role is required"
            );

            Objects.requireNonNull(
                    identity,
                    "Commercial party identity is required"
            );
        }
    }

    public record CompensationInput(

            CommercialCompensation.ComponentType componentType,

            String description,

            CommercialMoney money

    ) {

        public CompensationInput {

            Objects.requireNonNull(
                    componentType,
                    "Compensation component type is required"
            );

            Objects.requireNonNull(
                    money,
                    "Compensation amount is required"
            );
        }
    }
}