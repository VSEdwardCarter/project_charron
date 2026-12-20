package com.charron.api.commercial.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static com.charron.api.commercial.domain.CommercialCompensation.*;
import static org.junit.jupiter.api.Assertions.*;

class CommercialCompensationTest {

    private static CommercialMoney money(String amount) {

        return new CommercialMoney(
                "USD",
                new BigDecimal(amount)
        );
    }

    private static CommercialCompensation component(
            ComponentType type,
            int ordinal,
            String description,
            String amount
    ) {

        return new CommercialCompensation(
                UUID.randomUUID(),
                ordinal,
                type,
                description,
                money(amount)
        );
    }

    @Test
    void preservesLinehaulCompensation() {

        var component = component(
                ComponentType.LINEHAUL,
                1,
                "Base transportation rate",
                "1500"
        );

        assertEquals(
                ComponentType.LINEHAUL,
                component.componentType()
        );

        assertEquals(money("1500"), component.money());

        assertEquals(1, component.ordinal());
    }

    @Test
    void preservesSeparateFuelAndAccessorialComponents() {

        var fuel = component(
                ComponentType.FUEL_SURCHARGE,
                2,
                "Fuel surcharge",
                "250"
        );

        var accessorial = component(
                ComponentType.ACCESSORIAL,
                3,
                "Lumper charge",
                "100"
        );

        assertEquals(money("250"), fuel.money());

        assertEquals(money("100"), accessorial.money());

        assertNotEquals(
                fuel.componentType(),
                accessorial.componentType()
        );
    }

    @Test
    void allowsPositiveAdjustment() {

        var adjustment = component(
                ComponentType.ADJUSTMENT,
                4,
                "Additional negotiated payment",
                "75"
        );

        assertEquals(money("75"), adjustment.money());
    }

    @Test
    void allowsNegativeAdjustment() {

        var adjustment = component(
                ComponentType.ADJUSTMENT,
                4,
                "Negotiated deduction",
                "-50"
        );

        assertTrue(adjustment.money().isNegative());

        assertEquals(money("-50"), adjustment.money());
    }

    @Test
    void rejectsNegativeOrdinaryCompensation() {

        for (ComponentType type : ComponentType.values()) {

            if (type == ComponentType.ADJUSTMENT) {

                continue;
            }

            assertThrows(
                    IllegalArgumentException.class,
                    () -> component(
                            type,
                            1,
                            null,
                            "-50"
                    )
            );
        }
    }

    @Test
    void permitsZeroCompensation() {

        var component = component(
                ComponentType.FUEL_SURCHARGE,
                1,
                null,
                "0"
        );

        assertTrue(component.money().isZero());
    }

    @Test
    void rejectsInvalidOrdinal() {

        assertThrows(
                IllegalArgumentException.class,
                () -> component(
                        ComponentType.LINEHAUL,
                        0,
                        null,
                        "1500"
                )
        );
    }

    @Test
    void rejectsExcessiveDescriptionLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> component(
                        ComponentType.ACCESSORIAL,
                        1,
                        "A".repeat(501),
                        "100"
                )
        );
    }

    @Test
    void rejectsMissingType() {

        assertThrows(
                NullPointerException.class,
                () -> component(
                        null,
                        1,
                        null,
                        "100"
                )
        );
    }

    @Test
    void rejectsMissingAmount() {

        assertThrows(
                NullPointerException.class,
                () -> new CommercialCompensation(
                        UUID.randomUUID(),
                        1,
                        ComponentType.LINEHAUL,
                        null,
                        null
                )
        );
    }
}