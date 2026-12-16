package com.charron.api.cargo.domain;

import com.charron.api.common.measurement.Weight;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CargoHandlingConstraintsTest {

    @Test
    void unknownConstraintsDoNotAuthorizeStacking() {

        var constraints = CargoHandlingConstraints.unknown();

        assertFalse(constraints.permitsSupportingCargo());
        assertFalse(constraints.permitsElevatedPlacement());
        assertFalse(constraints.permitsHorizontalRotation());
    }

    @Test
    void stackabilityWithoutKnownCapacityDoesNotPermitSupport() {

        var constraints = new CargoHandlingConstraints(
                true,
                null,
                false,
                CargoOrientationPolicy.ROTATABLE_UPRIGHT
        );

        assertFalse(constraints.permitsSupportingCargo());
    }

    @Test
    void ratedCargoCanSupportOtherCargo() {

        var constraints = new CargoHandlingConstraints(
                true,
                new Weight(500_000),
                true,
                CargoOrientationPolicy.ROTATABLE_UPRIGHT
        );

        assertTrue(constraints.permitsSupportingCargo());
        assertFalse(constraints.permitsElevatedPlacement());
        assertTrue(constraints.permitsHorizontalRotation());
    }

    @Test
    void nonStackableCargoCannotDeclarePositiveSupportCapacity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CargoHandlingConstraints(
                        false,
                        new Weight(500_000),
                        false,
                        CargoOrientationPolicy.FIXED_UPRIGHT
                )
        );
    }

    @Test
    void unknownStackabilityCannotDeclarePositiveSupportCapacity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CargoHandlingConstraints(
                        null,
                        new Weight(500_000),
                        null,
                        CargoOrientationPolicy.UNKNOWN
                )
        );
    }

    @Test
    void zeroSupportedWeightDoesNotAuthorizeStacking() {

        var constraints = new CargoHandlingConstraints(
                true,
                new Weight(0),
                false,
                CargoOrientationPolicy.FIXED_UPRIGHT
        );

        assertFalse(constraints.permitsSupportingCargo());
        assertTrue(constraints.permitsElevatedPlacement());
        assertFalse(constraints.permitsHorizontalRotation());
    }

    @Test
    void packagingCanBeBothCratedAndPalletized() {

        var packaging = new CargoPackaging(
                CargoPackagingType.CRATED,
                true,
                true
        );

        assertEquals(
                CargoPackagingType.CRATED,
                packaging.type()
        );

        assertTrue(packaging.enclosed());
        assertTrue(packaging.palletized());
    }

    @Test
    void existingCargoDefaultsToUnknownCharacteristics() {

        var cargo = new Cargo(
                UUID.randomUUID(),
                "Generator",
                null,
                null
        );

        assertEquals(
                CargoPackaging.unknown(),
                cargo.getPackaging()
        );

        assertEquals(
                CargoHandlingConstraints.unknown(),
                cargo.getHandlingConstraints()
        );
    }

    @Test
    void cargoAcceptsExplicitPackagingAndHandlingConstraints() {

        var cargo = new Cargo(
                UUID.randomUUID(),
                "Crated Generator",
                null,
                null
        );

        var packaging = new CargoPackaging(
                CargoPackagingType.CRATED,
                true,
                true
        );

        var handling = new CargoHandlingConstraints(
                false,
                new Weight(0),
                true,
                CargoOrientationPolicy.FIXED_UPRIGHT
        );

        cargo.setPackaging(packaging);
        cargo.setHandlingConstraints(handling);

        assertEquals(packaging, cargo.getPackaging());
        assertEquals(handling, cargo.getHandlingConstraints());

        assertFalse(
                cargo.getHandlingConstraints()
                        .permitsElevatedPlacement()
        );
    }
}