package com.charron.api.shipment.application;

public class ShipmentGeographicDiscoveryLimitException
        extends RuntimeException {

    private final int maximumCandidates;

    public ShipmentGeographicDiscoveryLimitException(
            int maximumCandidates
    ) {

        super(
                "The selected discovery window exceeds the maximum "
                        + "of " + maximumCandidates
                        + " candidate shipments. "
                        + "Select a narrower discovery window."
        );

        this.maximumCandidates = maximumCandidates;
    }

    public int maximumCandidates() {

        return maximumCandidates;
    }
}