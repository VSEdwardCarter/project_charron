package com.charron.api.planning.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class ShipmentSequenceOperationalContext {

    public record StopContext(

            ShipmentPlanningSequence.Stop stop,

            Set<UUID> plannedShipmentsBefore,

            Set<UUID> plannedShipmentsAfter,

            boolean startsNewLocationGroup

    ) {

        public StopContext {

            Objects.requireNonNull(stop);

            plannedShipmentsBefore = Set.copyOf(
                    Objects.requireNonNull(
                            plannedShipmentsBefore
                    )
            );

            plannedShipmentsAfter = Set.copyOf(
                    Objects.requireNonNull(
                            plannedShipmentsAfter
                    )
            );
        }

        public boolean
        otherPlannedShipmentRemainsAboard() {

            return plannedShipmentsBefore
                    .stream()

                    .anyMatch(shipmentId ->

                            !shipmentId.equals(
                                    stop.shipmentId()
                            )

                                    && plannedShipmentsAfter.contains(
                                    shipmentId
                            )
                    );
        }
    }

    public record TransferContext(

            ShipmentPlanningSequence.Stop departure,

            ShipmentPlanningSequence.Stop arrival,

            Set<UUID> plannedShipmentsAboard

    ) {

        public TransferContext {

            Objects.requireNonNull(departure);
            Objects.requireNonNull(arrival);

            plannedShipmentsAboard = Set.copyOf(
                    Objects.requireNonNull(
                            plannedShipmentsAboard
                    )
            );
        }

        public boolean hasPlannedCargo() {

            return !plannedShipmentsAboard.isEmpty();
        }

        public boolean isSameOperationalLocation() {

            return departure.locationId().equals(
                    arrival.locationId()
            );
        }
    }

    private final ShipmentPlanningSequence sequence;

    private final List<StopContext> stops;

    private final List<TransferContext> transfers;

    private ShipmentSequenceOperationalContext(

            ShipmentPlanningSequence sequence,

            List<StopContext> stops,

            List<TransferContext> transfers

    ) {

        this.sequence = sequence;

        this.stops = List.copyOf(stops);

        this.transfers = List.copyOf(transfers);
    }

    // ========================================================
    // Operational context derivation
    // ========================================================

    public static ShipmentSequenceOperationalContext derive(
            ShipmentPlanningSequence sequence
    ) {

        Objects.requireNonNull(sequence);

        List<StopContext> stops =
                new ArrayList<>();

        List<TransferContext> transfers =
                new ArrayList<>();

        Set<UUID> plannedAboard =
                new HashSet<>();

        ShipmentPlanningSequence.Stop previousStop =
                null;

        for (var stop : sequence.stops()) {

            Set<UUID> before =
                    Set.copyOf(plannedAboard);

            boolean startsNewLocationGroup =
                    previousStop == null

                            || !previousStop.locationId()
                            .equals(stop.locationId());

            if (previousStop != null) {

                transfers.add(
                        new TransferContext(

                                previousStop,

                                stop,

                                before
                        )
                );
            }

            switch (stop.operation()) {

                case PICKUP -> {

                    if (!plannedAboard.add(
                            stop.shipmentId()
                    )) {

                        throw new IllegalStateException(
                                "Shipment is already aboard"
                        );
                    }
                }

                case DELIVERY -> {

                    if (!plannedAboard.remove(
                            stop.shipmentId()
                    )) {

                        throw new IllegalStateException(
                                "Cannot deliver shipment "
                                        + "before pickup"
                        );
                    }
                }
            }

            stops.add(
                    new StopContext(

                            stop,

                            before,

                            Set.copyOf(plannedAboard),

                            startsNewLocationGroup
                    )
            );

            previousStop = stop;
        }

        if (!plannedAboard.isEmpty()) {

            throw new IllegalStateException(
                    "Transportation sequence contains "
                            + "undelivered shipments"
            );
        }

        return new ShipmentSequenceOperationalContext(

                sequence,

                stops,

                transfers
        );
    }

    // ========================================================
    // Operational context
    // ========================================================

    public ShipmentPlanningSequence sequence() {

        return sequence;
    }

    public List<StopContext> stops() {

        return stops;
    }

    public List<TransferContext> transfers() {

        return transfers;
    }

    public StopContext stop(
            ShipmentPlanningSequence.Action action
    ) {

        Objects.requireNonNull(action);

        return stops.stream()

                .filter(context ->
                        context.stop().action() == action
                )

                .findFirst()

                .orElseThrow(
                        () -> new IllegalArgumentException(
                                "Action is not part of sequence"
                        )
                );
    }
}