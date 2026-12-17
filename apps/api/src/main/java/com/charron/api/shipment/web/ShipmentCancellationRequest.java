package com.charron.api.shipment.web;

public record ShipmentCancellationRequest(

        Long expectedDemandRevision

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
}