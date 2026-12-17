package com.charron.api.shipment.application;

public class ShipmentLifecycleConflictException
        extends IllegalStateException {

    public ShipmentLifecycleConflictException(
            String message
    ) {

        super(message);
    }
}