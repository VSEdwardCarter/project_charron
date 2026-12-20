package com.charron.api.commercial.domain;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record ShipmentCommercialAgreement(

        UUID id,

        UUID organizationId,

        long agreementRevision,

        CommercialShipmentSnapshot shipmentSnapshot,

        CommercialTerms terms,

        List<CommercialPartySnapshot> parties,

        List<CommercialCompensation> compensation,

        UUID recordedByUserId,

        Instant recordedAt

) {

    public ShipmentCommercialAgreement {

        Objects.requireNonNull(
                id,
                "Commercial agreement ID is required"
        );

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        if (agreementRevision <= 0) {

            throw new IllegalArgumentException(
                    "Agreement revision must be positive"
            );
        }

        Objects.requireNonNull(
                shipmentSnapshot,
                "Shipment snapshot is required"
        );

        if (!organizationId.equals(
                shipmentSnapshot.shipment().organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Agreement organization must match "
                            + "the shipment organization"
            );
        }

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
                        "Compensation components are required"
                )
        );

        Objects.requireNonNull(
                recordedByUserId,
                "Recording user is required"
        );

        Objects.requireNonNull(
                recordedAt,
                "Recording timestamp is required"
        );

        Set<UUID> partyIds = new HashSet<>();

        Set<PartyPosition> partyPositions =
                new HashSet<>();

        for (CommercialPartySnapshot party : parties) {

            if (!partyIds.add(party.id())) {

                throw new IllegalArgumentException(
                        "Duplicate commercial party ID"
                );
            }

            var position = new PartyPosition(
                    party.role(),
                    party.ordinal()
            );

            if (!partyPositions.add(position)) {

                throw new IllegalArgumentException(
                        "Duplicate commercial party role "
                                + "and ordinal"
                );
            }
        }

        Set<UUID> compensationIds = new HashSet<>();

        Set<Integer> compensationPositions =
                new HashSet<>();

        for (CommercialCompensation component :
                compensation) {

            if (!compensationIds.add(component.id())) {

                throw new IllegalArgumentException(
                        "Duplicate compensation component ID"
                );
            }

            if (!compensationPositions.add(
                    component.ordinal()
            )) {

                throw new IllegalArgumentException(
                        "Duplicate compensation "
                                + "component ordinal"
                );
            }

            if (!component.money().currencyCode().equals(
                    terms.currencyCode()
            )) {

                throw new IllegalArgumentException(
                        "Compensation component currency "
                                + "must match agreement currency"
                );
            }
        }
    }

    public UUID shipmentId() {

        return shipmentSnapshot.shipment().id();
    }

    public long shipmentDemandRevision() {

        return shipmentSnapshot.shipment().demandRevision();
    }

    private record PartyPosition(

            CommercialPartyRole role,

            int ordinal

    ) {
    }
}