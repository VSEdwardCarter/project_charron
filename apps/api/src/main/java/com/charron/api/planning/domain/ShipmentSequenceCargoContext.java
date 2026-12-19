package com.charron.api.planning.domain;

import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentStatus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class ShipmentSequenceCargoContext {

    // ========================================================
    // Shipment-specific cargo identity
    // ========================================================

    public record CargoLine(

            UUID shipmentId,

            ShipmentCargo shipmentCargo

    ) {

        public CargoLine {

            Objects.requireNonNull(
                    shipmentId,
                    "Shipment ID is required"
            );

            Objects.requireNonNull(
                    shipmentCargo,
                    "Shipment cargo is required"
            );
        }

        public UUID shipmentCargoId() {

            return shipmentCargo.id();
        }

        public UUID cargoId() {

            return shipmentCargo.cargoId();
        }

        public int quantity() {

            return shipmentCargo.quantity();
        }
    }

    // ========================================================
    // Planned cargo state
    // ========================================================

    public record CargoState(

            Set<UUID> shipmentsAboard,

            List<CargoLine> cargoLines,

            Set<UUID> shipmentsWithoutCargoComposition

    ) {

        public CargoState {

            shipmentsAboard = Set.copyOf(
                    Objects.requireNonNull(shipmentsAboard)
            );

            cargoLines = List.copyOf(
                    Objects.requireNonNull(cargoLines)
            );

            shipmentsWithoutCargoComposition = Set.copyOf(
                    Objects.requireNonNull(
                            shipmentsWithoutCargoComposition
                    )
            );

            if (!shipmentsAboard.containsAll(
                    shipmentsWithoutCargoComposition
            )) {

                throw new IllegalArgumentException(
                        "Unknown cargo composition must belong "
                                + "to a shipment aboard"
                );
            }

            Set<UUID> representedShipments = new HashSet<>();

            for (CargoLine line : cargoLines) {

                if (!shipmentsAboard.contains(
                        line.shipmentId()
                )) {

                    throw new IllegalArgumentException(
                            "Cargo must belong to a shipment aboard"
                    );
                }

                if (shipmentsWithoutCargoComposition.contains(
                        line.shipmentId()
                )) {

                    throw new IllegalArgumentException(
                            "A shipment cannot have both known "
                                    + "and unspecified cargo composition"
                    );
                }

                representedShipments.add(
                        line.shipmentId()
                );
            }

            representedShipments.addAll(
                    shipmentsWithoutCargoComposition
            );

            if (!representedShipments.equals(shipmentsAboard)) {

                throw new IllegalArgumentException(
                        "Every shipment aboard must be represented"
                );
            }
        }

        public boolean isEmpty() {

            return shipmentsAboard.isEmpty();
        }

        public boolean hasCompleteCargoComposition() {

            return shipmentsWithoutCargoComposition.isEmpty();
        }

        public long knownCargoQuantity() {

            long quantity = 0L;

            for (CargoLine line : cargoLines) {

                quantity = Math.addExact(
                        quantity,
                        line.quantity()
                );
            }

            return quantity;
        }

        public List<CargoLine> cargoForShipment(
                UUID shipmentId
        ) {

            Objects.requireNonNull(shipmentId);

            return cargoLines.stream()

                    .filter(line ->
                            line.shipmentId().equals(shipmentId)
                    )

                    .toList();
        }
    }

    // ========================================================
    // Stop-specific cargo context
    // ========================================================

    public record StopCargoContext(

            ShipmentSequenceOperationalContext.StopContext
            operationalContext,

            CargoState cargoBefore,

            CargoState cargoAfter

    ) {

        public StopCargoContext {

            Objects.requireNonNull(operationalContext);

            Objects.requireNonNull(cargoBefore);

            Objects.requireNonNull(cargoAfter);

            if (!operationalContext.plannedShipmentsBefore()
                    .equals(cargoBefore.shipmentsAboard())) {

                throw new IllegalArgumentException(
                        "Cargo state before stop does not match "
                                + "the operational context"
                );
            }

            if (!operationalContext.plannedShipmentsAfter()
                    .equals(cargoAfter.shipmentsAboard())) {

                throw new IllegalArgumentException(
                        "Cargo state after stop does not match "
                                + "the operational context"
                );
            }
        }

        public ShipmentPlanningSequence.Stop stop() {

            return operationalContext.stop();
        }
    }

    // ========================================================
    // Sequence cargo context
    // ========================================================

    private final ShipmentSequenceOperationalContext
            operationalContext;

    private final List<StopCargoContext> stops;

    private ShipmentSequenceCargoContext(

            ShipmentSequenceOperationalContext operationalContext,

            List<StopCargoContext> stops

    ) {

        this.operationalContext = Objects.requireNonNull(
                operationalContext
        );

        this.stops = List.copyOf(stops);
    }

    // ========================================================
    // Derivation
    // ========================================================

    public static ShipmentSequenceCargoContext derive(

            ShipmentPlanningSequence sequence,

            Shipment firstShipment,

            Shipment secondShipment

    ) {

        Objects.requireNonNull(
                sequence,
                "Shipment planning sequence is required"
        );

        validateShipment(
                sequence.firstShipment(),
                firstShipment
        );

        validateShipment(
                sequence.secondShipment(),
                secondShipment
        );

        var operationalContext =
                ShipmentSequenceOperationalContext.derive(
                        sequence
                );

        List<Shipment> shipments = List.of(
                firstShipment,
                secondShipment
        );

        List<StopCargoContext> cargoStops =
                new ArrayList<>();

        for (var stop : operationalContext.stops()) {

            CargoState before = resolveCargoState(

                    stop.plannedShipmentsBefore(),

                    shipments
            );

            CargoState after = resolveCargoState(

                    stop.plannedShipmentsAfter(),

                    shipments
            );

            cargoStops.add(
                    new StopCargoContext(

                            stop,

                            before,

                            after
                    )
            );
        }

        return new ShipmentSequenceCargoContext(

                operationalContext,

                cargoStops
        );
    }

    private static CargoState resolveCargoState(

            Set<UUID> shipmentsAboard,

            List<Shipment> shipments

    ) {

        List<CargoLine> cargoLines =
                new ArrayList<>();

        Set<UUID> unspecifiedComposition =
                new HashSet<>();

        for (Shipment shipment : shipments) {

            if (!shipmentsAboard.contains(
                    shipment.id()
            )) {

                continue;
            }

            if (shipment.cargo().isEmpty()) {

                unspecifiedComposition.add(
                        shipment.id()
                );

                continue;
            }

            for (ShipmentCargo cargo : shipment.cargo()) {

                cargoLines.add(
                        new CargoLine(

                                shipment.id(),

                                cargo
                        )
                );
            }
        }

        return new CargoState(

                shipmentsAboard,

                cargoLines,

                unspecifiedComposition
        );
    }

    // ========================================================
    // Snapshot consistency
    // ========================================================

    private static void validateShipment(

            PendingShipmentGeographicSnapshot snapshot,

            Shipment shipment

    ) {

        Objects.requireNonNull(
                shipment,
                "Shipment cargo snapshot is required"
        );

        if (!snapshot.organizationId().equals(
                shipment.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Shipment organization does not match "
                            + "the planning sequence"
            );
        }

        if (!snapshot.shipmentId().equals(
                shipment.id()
        )) {

            throw new IllegalArgumentException(
                    "Shipment identity does not match "
                            + "the planning sequence"
            );
        }

        if (shipment.status() != ShipmentStatus.PENDING) {

            throw new IllegalArgumentException(
                    "Transportation planning requires "
                            + "pending shipments"
            );
        }

        if (snapshot.demandRevision() !=
                shipment.demandRevision()) {

            throw new IllegalArgumentException(
                    "Shipment demand revision has changed"
            );
        }

        if (

                !snapshot.reference().equals(
                        shipment.reference()
                )

                        || !snapshot.origin().locationId().equals(
                        shipment.originLocationId()
                )

                        || !snapshot.destination().locationId().equals(
                        shipment.destinationLocationId()
                )

                        || !snapshot.availableForPickupAt().equals(
                        shipment.availableForPickupAt()
                )

                        || !snapshot.deliveryWindowStart().equals(
                        shipment.deliveryWindowStart()
                )

                        || !snapshot.deliveryWindowEnd().equals(
                        shipment.deliveryWindowEnd()
                )

        ) {

            throw new IllegalArgumentException(
                    "Shipment planning attributes do not match "
                            + "the geographic snapshot"
            );
        }
    }

    // ========================================================
    // Context access
    // ========================================================

    public ShipmentSequenceOperationalContext
    operationalContext() {

        return operationalContext;
    }

    public ShipmentPlanningSequence sequence() {

        return operationalContext.sequence();
    }

    public List<StopCargoContext> stops() {

        return stops;
    }

    public StopCargoContext stop(
            ShipmentPlanningSequence.Action action
    ) {

        Objects.requireNonNull(action);

        return stops.stream()

                .filter(context ->
                        context.stop().action() == action
                )

                .findFirst()

                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Action is not part of sequence"
                        )
                );
    }
}