package com.charron.api.planning.domain;

import com.charron.api.shipment.domain
        .PendingShipmentGeographicSnapshot;

import com.charron.api.shipment.domain
        .ShipmentGeographicSequence;

import com.charron.api.temporal.domain.TemporalServiceWindow;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record ShipmentPlanningSequence(

        PendingShipmentGeographicSnapshot firstShipment,

        PendingShipmentGeographicSnapshot secondShipment,

        ShipmentGeographicSequence geographicSequence

) {

    public enum Action {

        FIRST_PICKUP,

        FIRST_DELIVERY,

        SECOND_PICKUP,

        SECOND_DELIVERY
    }

    public enum Operation {

        PICKUP,

        DELIVERY
    }

    public record Stop(

            Action action,

            Operation operation,

            UUID shipmentId,

            String shipmentReference,

            long demandRevision,

            PendingShipmentGeographicSnapshot.Endpoint endpoint,

            TemporalServiceWindow serviceWindow

    ) {

        public Stop {

            Objects.requireNonNull(action);
            Objects.requireNonNull(operation);
            Objects.requireNonNull(shipmentId);
            Objects.requireNonNull(shipmentReference);
            Objects.requireNonNull(endpoint);
            Objects.requireNonNull(serviceWindow);
        }

        public String reference() {

            return action.name();
        }

        public UUID locationId() {

            return endpoint.locationId();
        }
    }

    public ShipmentPlanningSequence {

        Objects.requireNonNull(firstShipment);
        Objects.requireNonNull(secondShipment);
        Objects.requireNonNull(geographicSequence);

        if (!firstShipment.organizationId().equals(
                secondShipment.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Shipments must belong to the same organization"
            );
        }

        if (firstShipment.shipmentId().equals(
                secondShipment.shipmentId()
        )) {

            throw new IllegalArgumentException(
                    "Planning requires distinct shipments"
            );
        }
    }

    public UUID organizationId() {

        return firstShipment.organizationId();
    }

    // ========================================================
    // Ordered shipment activities
    // ========================================================

    public List<Stop> stops() {

        return orderedActions()
                .stream()
                .map(this::resolveStop)
                .toList();
    }

    public List<Action> orderedActions() {

        return switch (geographicSequence) {

            case FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY ->
                    List.of(
                            Action.FIRST_PICKUP,
                            Action.SECOND_PICKUP,
                            Action.FIRST_DELIVERY,
                            Action.SECOND_DELIVERY
                    );

            case FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY ->
                    List.of(
                            Action.FIRST_PICKUP,
                            Action.SECOND_PICKUP,
                            Action.SECOND_DELIVERY,
                            Action.FIRST_DELIVERY
                    );

            case SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY ->
                    List.of(
                            Action.SECOND_PICKUP,
                            Action.FIRST_PICKUP,
                            Action.FIRST_DELIVERY,
                            Action.SECOND_DELIVERY
                    );

            case SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY ->
                    List.of(
                            Action.SECOND_PICKUP,
                            Action.FIRST_PICKUP,
                            Action.SECOND_DELIVERY,
                            Action.FIRST_DELIVERY
                    );

            case FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY ->
                    List.of(
                            Action.FIRST_PICKUP,
                            Action.FIRST_DELIVERY,
                            Action.SECOND_PICKUP,
                            Action.SECOND_DELIVERY
                    );

            case SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY ->
                    List.of(
                            Action.SECOND_PICKUP,
                            Action.SECOND_DELIVERY,
                            Action.FIRST_PICKUP,
                            Action.FIRST_DELIVERY
                    );
        };
    }

    public Stop stop(Action action) {

        return resolveStop(
                Objects.requireNonNull(action)
        );
    }

    private Stop resolveStop(Action action) {

        return switch (action) {

            case FIRST_PICKUP ->
                    pickup(action, firstShipment);

            case FIRST_DELIVERY ->
                    delivery(action, firstShipment);

            case SECOND_PICKUP ->
                    pickup(action, secondShipment);

            case SECOND_DELIVERY ->
                    delivery(action, secondShipment);
        };
    }

    // ========================================================
    // Operational service windows
    // ========================================================

    private static Stop pickup(

            Action action,

            PendingShipmentGeographicSnapshot shipment

    ) {

        return new Stop(

                action,

                Operation.PICKUP,

                shipment.shipmentId(),

                shipment.reference(),

                shipment.demandRevision(),

                shipment.origin(),

                TemporalServiceWindow.startingAt(
                        shipment.availableForPickupAt()
                )
        );
    }

    private static Stop delivery(

            Action action,

            PendingShipmentGeographicSnapshot shipment

    ) {

        return new Stop(

                action,

                Operation.DELIVERY,

                shipment.shipmentId(),

                shipment.reference(),

                shipment.demandRevision(),

                shipment.destination(),

                TemporalServiceWindow.between(

                        shipment.deliveryWindowStart(),

                        shipment.deliveryWindowEnd()
                )
        );
    }
}