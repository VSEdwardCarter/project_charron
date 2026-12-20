package com.charron.api.routing.domain;

import com.charron.api.common.measurement.Weight;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TruckRoutingProfileTest {

    @Test
    void acceptsCompleteOperatingProfile() {

        var profile = new TruckRoutingProfile(
                new Weight(18_000_000L),
                12_000L,
                2_500L,
                4_000L,
                3
        );

        assertTrue(profile.hasCompleteCharacteristics());

        assertTrue(
                profile.missingCharacteristics().isEmpty()
        );

        assertEquals(
                18_000_000L,
                profile.grossOperatingWeight().grams()
        );
    }

    @Test
    void identifiesMissingCharacteristics() {

        var profile = new TruckRoutingProfile(
                new Weight(18_000_000L),
                null,
                2_500L,
                null,
                null
        );

        assertFalse(profile.hasCompleteCharacteristics());

        assertEquals(
                Set.of(
                        TruckRoutingProfile.Characteristic
                                .OVERALL_LENGTH,

                        TruckRoutingProfile.Characteristic
                                .OVERALL_HEIGHT,

                        TruckRoutingProfile.Characteristic
                                .AXLE_COUNT
                ),
                profile.missingCharacteristics()
        );
    }

    @Test
    void acceptsEntirelyUnknownCharacteristics() {

        var profile = new TruckRoutingProfile(
                null,
                null,
                null,
                null,
                null
        );

        assertFalse(profile.hasCompleteCharacteristics());

        assertEquals(
                TruckRoutingProfile.Characteristic
                        .values().length,
                profile.missingCharacteristics().size()
        );
    }

    @Test
    void rejectsZeroOperatingWeight() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new TruckRoutingProfile(
                        new Weight(0),
                        null,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void rejectsNegativeLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new TruckRoutingProfile(
                        null,
                        -1L,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void rejectsZeroWidth() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new TruckRoutingProfile(
                        null,
                        null,
                        0L,
                        null,
                        null
                )
        );
    }

    @Test
    void rejectsNegativeHeight() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new TruckRoutingProfile(
                        null,
                        null,
                        null,
                        -1L,
                        null
                )
        );
    }

    @Test
    void rejectsZeroAxleCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new TruckRoutingProfile(
                        null,
                        null,
                        null,
                        null,
                        0
                )
        );
    }

    @Test
    void exposesImmutableMissingCharacteristics() {

        var profile = new TruckRoutingProfile(
                null,
                null,
                null,
                null,
                null
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> profile.missingCharacteristics().clear()
        );
    }
}