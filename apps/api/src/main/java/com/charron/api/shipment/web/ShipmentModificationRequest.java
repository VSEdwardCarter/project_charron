package com.charron.api.shipment.web;

public record ShipmentModificationRequest(

        Long expectedDemandRevision,

        ShipmentDemandRequest demand

) {

    public long requireExpectedRevision() {

        if (expectedDemandRevision == null
                || expectedDemandRevision < 0) {

            throw new IllegalArgumentException(
                    "A nonnegative expected demand revision "
                            + "is required"
            );
        }

        return expectedDemandRevision;
    }

    public ShipmentDemandRequest requireDemand() {

        if (demand == null) {

            throw new IllegalArgumentException(
                    "Shipment demand is required"
            );
        }

        return demand;
    }
}