package com.charron.api.shipment.domain;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record ShipmentGeographicDiscoveryPopulation(

        PendingShipmentGeographicSnapshot referenceShipment,

        GeographicCompatibilityPolicySnapshot policySnapshot,

        List<PendingShipmentGeographicSnapshot> candidates

) {

    public ShipmentGeographicDiscoveryPopulation {

        Objects.requireNonNull(
                referenceShipment,
                "Reference shipment is required"
        );

        Objects.requireNonNull(
                policySnapshot,
                "Geographic compatibility policy snapshot is required"
        );

        candidates = List.copyOf(
                Objects.requireNonNull(
                        candidates,
                        "Candidate shipments are required"
                )
        );

        UUID organizationId =
                referenceShipment.organizationId();

        if (!organizationId.equals(
                policySnapshot.policy().organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Policy organization must match "
                            + "the reference shipment organization"
            );
        }

        for (PendingShipmentGeographicSnapshot candidate : candidates) {

            if (!organizationId.equals(
                    candidate.organizationId()
            )) {

                throw new IllegalArgumentException(
                        "Candidate shipments must belong "
                                + "to the reference shipment organization"
                );
            }

            if (referenceShipment.shipmentId().equals(
                    candidate.shipmentId()
            )) {

                throw new IllegalArgumentException(
                        "Candidate population cannot contain "
                                + "the reference shipment"
                );
            }
        }
    }
}