package com.charron.api.commercial.infrastructure;

import com.charron.api.cargo.domain.*;
import com.charron.api.commercial.domain.*;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.location.domain.*;
import com.charron.api.shipment.domain.*;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommercialShipmentSnapshotCodecTest {

    private static final Instant NOW =
            Instant.parse("2026-12-20T12:00:00Z");

    private final JsonMapper mapper =
            JsonMapper.builder().build();

    private final CommercialShipmentSnapshotCodec codec =
            new CommercialShipmentSnapshotCodec(mapper);

    private static OperationalLocation location(

            UUID organizationId,

            String name,

            double latitude,

            double longitude

    ) {

        return new OperationalLocation(

                UUID.randomUUID(),

                organizationId,

                null,

                name,

                LocationType.WAREHOUSE,

                "100 Example Street",

                null,

                "Denver",

                "CO",

                "80202",

                "US",

                new GeographicCoordinates(
                        latitude,
                        longitude
                ),

                CoordinateSource.USER_PROVIDED,

                NOW,

                NOW
        );
    }

    private static CommercialShipmentSnapshot snapshot(
            boolean includeMeasurements
    ) {

        UUID organizationId = UUID.randomUUID();

        var origin = location(
                organizationId,
                "Origin warehouse",
                39.7392,
                -104.9903
        );

        var destination = location(
                organizationId,
                "Destination warehouse",
                40.5853,
                -105.0844
        );

        var cargo = new Cargo(
                UUID.randomUUID(),
                "Packaged produce",
                "PRODUCE-001",
                null
        );

        if (includeMeasurements) {

            cargo.setMeasurements(
                    new CargoMeasurements(

                            new Weight(250000),

                            new Dimensions(
                                    1200,
                                    1000,
                                    1500
                            )
                    )
            );

            cargo.setPackaging(
                    new CargoPackaging(
                            null,
                            true,
                            true
                    )
            );

            cargo.setHandlingConstraints(
                    new CargoHandlingConstraints(
                            true,
                            new Weight(100000),
                            false,
                            CargoOrientationPolicy.ROTATABLE_UPRIGHT
                    )
            );
        }

        var line = new ShipmentCargo(
                UUID.randomUUID(),
                cargo.getId(),
                10
        );

        var shipment = new Shipment(

                UUID.randomUUID(),

                organizationId,

                "LOAD-123",

                origin.id(),

                destination.id(),

                NOW.plusSeconds(3600),

                NOW.plusSeconds(7200),

                NOW.plusSeconds(14400),

                ShipmentStatus.PENDING,

                3,

                List.of(line),

                NOW,

                NOW
        );

        return CommercialShipmentSnapshot.capture(

                shipment,

                origin,

                destination,

                List.of(
                        CommercialCargoSnapshot.capture(
                                line,
                                cargo
                        )
                )
        );
    }

    @Test
    void preservesCompleteSnapshotThroughJsonRoundTrip() {

        var original = snapshot(true);

        String json = codec.encode(original);

        var restored = codec.decode(json);

        assertEquals(original, restored);
    }

    @Test
    void preservesMeasurementUnitsAndCargoQuantity() {

        var restored = codec.decode(
                codec.encode(snapshot(true))
        );

        var cargo = restored.cargo().getFirst();

        assertEquals(
                250000L,
                cargo.measurements().weight().grams()
        );

        assertEquals(
                1200L,
                cargo.measurements().dimensions().lengthMm()
        );

        assertEquals(
                1000L,
                cargo.measurements().dimensions().widthMm()
        );

        assertEquals(
                1500L,
                cargo.measurements().dimensions().heightMm()
        );

        assertEquals(10, cargo.line().quantity());

        assertEquals(
                100000L,
                cargo.handlingConstraints()
                        .maxSupportedWeight()
                        .grams()
        );
    }

    @Test
    void preservesUnknownMeasurementsAndHandlingProperties() {

        var original = snapshot(false);

        var restored = codec.decode(
                codec.encode(original)
        );

        assertEquals(original, restored);

        var cargo = restored.cargo().getFirst();

        assertNull(cargo.measurements());

        assertNull(cargo.packaging().enclosed());

        assertNull(cargo.packaging().palletized());

        assertNull(cargo.handlingConstraints().stackable());

        assertNull(
                cargo.handlingConstraints().maxSupportedWeight()
        );
    }

    @Test
    void preservesHistoricalShipmentIdentityAndRevision() {

        var original = snapshot(true);

        var restored = codec.decode(
                codec.encode(original)
        );

        assertEquals(
                original.shipment().id(),
                restored.shipment().id()
        );

        assertEquals(
                original.shipment().organizationId(),
                restored.shipment().organizationId()
        );

        assertEquals(
                3,
                restored.shipment().demandRevision()
        );

        assertEquals(
                original.shipment().deliveryWindowEnd(),
                restored.shipment().deliveryWindowEnd()
        );
    }

    @Test
    void preservesHistoricalLocationCoordinates() {

        var original = snapshot(true);

        var restored = codec.decode(
                codec.encode(original)
        );

        assertEquals(
                original.origin().coordinates(),
                restored.origin().coordinates()
        );

        assertEquals(
                original.destination().coordinates(),
                restored.destination().coordinates()
        );

        assertEquals(
                CoordinateSource.USER_PROVIDED,
                restored.origin().coordinateSource()
        );
    }

    @Test
    void includesExplicitSchemaVersion() {

        var json = mapper.readTree(
                codec.encode(snapshot(true))
        );

        assertEquals(
                1,
                json.get("schemaVersion").intValue()
        );
    }

    @Test
    void rejectsUnsupportedSchemaVersion() {

        var json = mapper.readTree(
                codec.encode(snapshot(true))
        );

        var modified =
                (tools.jackson.databind.node.ObjectNode) json;

        modified.put("schemaVersion", 999);

        assertThrows(
                RuntimeException.class,
                () -> codec.decode(
                        mapper.writeValueAsString(modified)
                )
        );
    }

    @Test
    void rejectsMissingSnapshot() {

        assertThrows(
                IllegalArgumentException.class,
                () -> codec.decode(null)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> codec.decode(" ")
        );
    }

    @Test
    void rejectsJsonNullSnapshot() {

        assertThrows(
                RuntimeException.class,
                () -> codec.decode("null")
        );
    }

    @Test
    void rejectsMalformedJson() {

        assertThrows(
                RuntimeException.class,
                () -> codec.decode("{invalid-json")
        );
    }
}