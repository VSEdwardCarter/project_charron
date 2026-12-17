package com.charron.api.shipment.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShipmentTest {

    private static final Instant CREATED_AT =
            Instant.parse("2027-01-01T12:00:00Z");

    private static final Instant PICKUP_AT =
            Instant.parse("2027-01-04T08:00:00Z");

    private static final Instant DELIVERY_START =
            Instant.parse("2027-01-05T08:00:00Z");

    private static final Instant DELIVERY_END =
            Instant.parse("2027-01-05T17:00:00Z");

    private final UUID shipmentId = UUID.randomUUID();

    private final UUID organizationId = UUID.randomUUID();

    private final UUID originId = UUID.randomUUID();

    private final UUID destinationId = UUID.randomUUID();

    // ========================================================
    // Valid shipment construction
    // ========================================================

    @Test
    void validShipmentPreservesTransportationDemand() {

        ShipmentCargo line = cargoLine(100);

        Shipment shipment = createShipment(
                List.of(line)
        );

        assertEquals(shipmentId, shipment.id());
        assertEquals(organizationId, shipment.organizationId());
        assertEquals("SHIP-001", shipment.reference());

        assertEquals(originId, shipment.originLocationId());
        assertEquals(destinationId, shipment.destinationLocationId());

        assertEquals(PICKUP_AT, shipment.availableForPickupAt());
        assertEquals(DELIVERY_START, shipment.deliveryWindowStart());
        assertEquals(DELIVERY_END, shipment.deliveryWindowEnd());

        assertEquals(ShipmentStatus.PENDING, shipment.status());

        assertEquals(0L, shipment.demandRevision());

        assertEquals(1, shipment.cargo().size());
        assertEquals(line, shipment.cargo().getFirst());
        assertEquals(100, shipment.cargo().getFirst().quantity());

        assertEquals(CREATED_AT, shipment.createdAt());
        assertEquals(CREATED_AT, shipment.updatedAt());
    }

    @Test
    void shipmentSupportsMultipleCargoTypes() {

        Shipment shipment = createShipment(
                List.of(
                        cargoLine(10),
                        cargoLine(20),
                        cargoLine(30)
                )
        );

        assertEquals(3, shipment.cargo().size());

        assertEquals(
                60,
                shipment.cargo()
                        .stream()
                        .mapToInt(ShipmentCargo::quantity)
                        .sum()
        );
    }

    @Test
    void emptyCargoCompositionIsRepresentable() {

        Shipment shipment = createShipment(List.of());

        assertTrue(shipment.cargo().isEmpty());
    }

    // ========================================================
    // Cargo composition
    // ========================================================

    @Test
    void nonpositiveCargoQuantitiesAreRejected() {

        for (int quantity : new int[]{0, -1}) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> cargoLine(quantity)
            );
        }
    }

    @Test
    void missingCargoIdentityIsRejected() {

        assertThrows(
                NullPointerException.class,
                () -> new ShipmentCargo(
                        UUID.randomUUID(),
                        null,
                        1
                )
        );
    }

    @Test
    void missingCargoLineIdentityIsRejected() {

        assertThrows(
                NullPointerException.class,
                () -> new ShipmentCargo(
                        null,
                        UUID.randomUUID(),
                        1
                )
        );
    }

    @Test
    void duplicateCargoTypesAreRejected() {

        UUID cargoId = UUID.randomUUID();

        ShipmentCargo first = new ShipmentCargo(
                UUID.randomUUID(),
                cargoId,
                10
        );

        ShipmentCargo second = new ShipmentCargo(
                UUID.randomUUID(),
                cargoId,
                20
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> createShipment(
                        List.of(first, second)
                )
        );
    }

    @Test
    void duplicateCargoLineIdentitiesAreRejected() {

        UUID lineId = UUID.randomUUID();

        ShipmentCargo first = new ShipmentCargo(
                lineId,
                UUID.randomUUID(),
                10
        );

        ShipmentCargo second = new ShipmentCargo(
                lineId,
                UUID.randomUUID(),
                20
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> createShipment(
                        List.of(first, second)
                )
        );
    }

    @Test
    void shipmentDefensivelyCopiesCargoComposition() {

        List<ShipmentCargo> source = new ArrayList<>();

        source.add(cargoLine(10));

        Shipment shipment = createShipment(source);

        source.clear();

        assertEquals(1, shipment.cargo().size());

        assertThrows(
                UnsupportedOperationException.class,
                () -> shipment.cargo().add(cargoLine(20))
        );
    }

    @Test
    void missingCargoCompositionIsRejected() {

        assertThrows(
                NullPointerException.class,
                () -> createShipment(null)
        );
    }

    // ========================================================
    // Shipment identity and geography
    // ========================================================

    @Test
    void blankReferenceIsRejected() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createShipment(
                        "   ",
                        destinationId,
                        PICKUP_AT,
                        DELIVERY_START,
                        DELIVERY_END,
                        ShipmentStatus.PENDING,
                        CREATED_AT
                )
        );
    }

    @Test
    void maximumReferenceLengthIsEnforced() {

        assertDoesNotThrow(
                () -> createShipment(
                        "A".repeat(100),
                        destinationId,
                        PICKUP_AT,
                        DELIVERY_START,
                        DELIVERY_END,
                        ShipmentStatus.PENDING,
                        CREATED_AT
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> createShipment(
                        "A".repeat(101),
                        destinationId,
                        PICKUP_AT,
                        DELIVERY_START,
                        DELIVERY_END,
                        ShipmentStatus.PENDING,
                        CREATED_AT
                )
        );
    }

    @Test
    void identicalOriginAndDestinationAreRejected() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createShipment(
                        "SHIP-001",
                        originId,
                        PICKUP_AT,
                        DELIVERY_START,
                        DELIVERY_END,
                        ShipmentStatus.PENDING,
                        CREATED_AT
                )
        );
    }

    // ========================================================
    // Temporal constraints
    // ========================================================

    @Test
    void zeroDurationDeliveryWindowIsRejected() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createShipment(
                        "SHIP-001",
                        destinationId,
                        PICKUP_AT,
                        DELIVERY_START,
                        DELIVERY_START,
                        ShipmentStatus.PENDING,
                        CREATED_AT
                )
        );
    }

    @Test
    void reversedDeliveryWindowIsRejected() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createShipment(
                        "SHIP-001",
                        destinationId,
                        PICKUP_AT,
                        DELIVERY_END,
                        DELIVERY_START,
                        ShipmentStatus.PENDING,
                        CREATED_AT
                )
        );
    }

    @Test
    void pickupAtOrAfterDeliveryDeadlineIsRejected() {

        for (Instant pickup : List.of(
                DELIVERY_END,
                DELIVERY_END.plusSeconds(1)
        )) {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> createShipment(
                            "SHIP-001",
                            destinationId,
                            pickup,
                            DELIVERY_START,
                            DELIVERY_END,
                            ShipmentStatus.PENDING,
                            CREATED_AT
                    )
            );
        }
    }

    @Test
    void pickupWithinDeliveryWindowIsRepresentable() {

        Shipment shipment = createShipment(
                "SHIP-001",
                destinationId,
                DELIVERY_START.plusSeconds(60),
                DELIVERY_START,
                DELIVERY_END,
                ShipmentStatus.PENDING,
                CREATED_AT
        );

        assertEquals(
                DELIVERY_START.plusSeconds(60),
                shipment.availableForPickupAt()
        );
    }

    @Test
    void updateBeforeCreationIsRejected() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createShipment(
                        "SHIP-001",
                        destinationId,
                        PICKUP_AT,
                        DELIVERY_START,
                        DELIVERY_END,
                        ShipmentStatus.PENDING,
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    // ========================================================
    // Shipment status
    // ========================================================

    @Test
    void cancelledShipmentPreservesOriginalDemand() {

        Shipment shipment = createShipment(
                "SHIP-001",
                destinationId,
                PICKUP_AT,
                DELIVERY_START,
                DELIVERY_END,
                ShipmentStatus.CANCELLED,
                CREATED_AT.plusSeconds(1)
        );

        assertEquals(
                ShipmentStatus.CANCELLED,
                shipment.status()
        );

        assertEquals(1, shipment.cargo().size());
        assertEquals(10, shipment.cargo().getFirst().quantity());
    }

    @Test
    void missingShipmentStatusIsRejected() {

        assertThrows(
                NullPointerException.class,
                () -> createShipment(
                        "SHIP-001",
                        destinationId,
                        PICKUP_AT,
                        DELIVERY_START,
                        DELIVERY_END,
                        null,
                        CREATED_AT
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private ShipmentCargo cargoLine(int quantity) {

        return new ShipmentCargo(
                UUID.randomUUID(),
                UUID.randomUUID(),
                quantity
        );
    }

    private Shipment createShipment(
            List<ShipmentCargo> cargo
    ) {

        return new Shipment(
                shipmentId,
                organizationId,
                "SHIP-001",
                originId,
                destinationId,
                PICKUP_AT,
                DELIVERY_START,
                DELIVERY_END,
                ShipmentStatus.PENDING,
                0L,
                cargo,
                CREATED_AT,
                CREATED_AT
        );
    }

    private Shipment createShipment(
            String reference,
            UUID destination,
            Instant pickup,
            Instant deliveryStart,
            Instant deliveryEnd,
            ShipmentStatus status,
            Instant updatedAt
    ) {

        return new Shipment(
                shipmentId,
                organizationId,
                reference,
                originId,
                destination,
                pickup,
                deliveryStart,
                deliveryEnd,
                status,
                0L,
                List.of(cargoLine(10)),
                CREATED_AT,
                updatedAt
        );
    }
}