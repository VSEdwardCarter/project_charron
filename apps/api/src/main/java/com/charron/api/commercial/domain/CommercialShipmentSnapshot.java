package com.charron.api.commercial.domain;

import com.charron.api.location.domain.OperationalLocation;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record CommercialShipmentSnapshot(

        int schemaVersion,

        Shipment shipment,

        OperationalLocation origin,

        OperationalLocation destination,

        List<CommercialCargoSnapshot> cargo

) {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public CommercialShipmentSnapshot {

        if (schemaVersion != CURRENT_SCHEMA_VERSION) {

            throw new IllegalArgumentException(
                    "Unsupported commercial shipment "
                            + "snapshot schema version"
            );
        }

        Objects.requireNonNull(
                shipment,
                "Shipment is required"
        );

        Objects.requireNonNull(
                origin,
                "Origin location is required"
        );

        Objects.requireNonNull(
                destination,
                "Destination location is required"
        );

        if (!shipment.organizationId().equals(
                origin.organizationId()
        ) || !shipment.organizationId().equals(
                destination.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Snapshot locations must belong "
                            + "to the shipment organization"
            );
        }

        if (!shipment.originLocationId().equals(
                origin.id()
        )) {

            throw new IllegalArgumentException(
                    "Snapshot origin does not match "
                            + "the shipment origin"
            );
        }

        if (!shipment.destinationLocationId().equals(
                destination.id()
        )) {

            throw new IllegalArgumentException(
                    "Snapshot destination does not match "
                            + "the shipment destination"
            );
        }

        cargo = List.copyOf(
                Objects.requireNonNull(
                        cargo,
                        "Cargo snapshots are required"
                )
        );

        Set<ShipmentCargo> expected =
                Set.copyOf(shipment.cargo());

        Set<ShipmentCargo> captured =
                new HashSet<>();

        for (CommercialCargoSnapshot snapshot : cargo) {

            if (!captured.add(snapshot.line())) {

                throw new IllegalArgumentException(
                        "Duplicate shipment cargo snapshot"
                );
            }
        }

        if (!captured.equals(expected)) {

            throw new IllegalArgumentException(
                    "Cargo snapshots must exactly match "
                            + "the shipment cargo composition"
            );
        }
    }

    public static CommercialShipmentSnapshot capture(

            Shipment shipment,

            OperationalLocation origin,

            OperationalLocation destination,

            List<CommercialCargoSnapshot> cargo

    ) {

        return new CommercialShipmentSnapshot(

                CURRENT_SCHEMA_VERSION,

                shipment,

                origin,

                destination,

                cargo
        );
    }
}