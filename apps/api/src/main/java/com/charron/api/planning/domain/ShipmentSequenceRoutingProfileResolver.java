package com.charron.api.planning.domain;

import com.charron.api.common.measurement.Weight;
import com.charron.api.routing.domain.TruckRoutingProfile;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;

public final class ShipmentSequenceRoutingProfileResolver {

    private ShipmentSequenceRoutingProfileResolver() {
    }

    // ========================================================
    // Resolve operating characteristics for a transportation leg.
    //
    // The baseline profile represents the complete operating
    // vehicle configuration before adding planned shipment cargo.
    //
    // Baseline weight must include any existing cargo and other
    // weight contributions not represented by the planned cargo.
    //
    // This resolver calculates weight evidence. It does not
    // establish equipment capacity, legal compliance, axle loads,
    // or authorization to operate.
    // ========================================================

    public static TruckRoutingProfile resolve(

            TruckRoutingProfile baselineProfile,

            Optional<BigInteger> plannedCargoWeightGrams

    ) {

        Objects.requireNonNull(
                baselineProfile,
                "Baseline routing profile is required"
        );

        Objects.requireNonNull(
                plannedCargoWeightGrams,
                "Planned cargo weight evidence is required"
        );

        plannedCargoWeightGrams.ifPresent(weight -> {

            if (weight.signum() < 0) {

                throw new IllegalArgumentException(
                        "Planned cargo weight cannot be negative"
                );
            }
        });

        Weight grossOperatingWeight = null;

        if (

                baselineProfile.grossOperatingWeight() != null

                        && plannedCargoWeightGrams.isPresent()

        ) {

            BigInteger grossWeightGrams =

                    BigInteger.valueOf(
                                    baselineProfile
                                            .grossOperatingWeight()
                                            .grams()
                            )

                            .add(
                                    plannedCargoWeightGrams
                                            .orElseThrow()
                            );

            grossOperatingWeight = new Weight(
                    grossWeightGrams.longValueExact()
            );
        }

        return new TruckRoutingProfile(

                grossOperatingWeight,

                baselineProfile.overallLengthMillimeters(),

                baselineProfile.overallWidthMillimeters(),

                baselineProfile.overallHeightMillimeters(),

                baselineProfile.axleCount()
        );
    }

    // ========================================================
    // Resolve from existing shipment payload evidence.
    //
    // The departure payload represents the cargo state after
    // completing the departure stop and before the next stop.
    // ========================================================

    public static TruckRoutingProfile resolveFromPayload(

            TruckRoutingProfile baselineProfile,

            ShipmentSequencePayloadAssessment.PayloadState
                    departurePayload

    ) {

        Objects.requireNonNull(
                departurePayload,
                "Departure payload evidence is required"
        );

        Optional<BigInteger> plannedCargoWeightGrams =

                departurePayload.hasCompleteWeightInformation()

                        ? departurePayload.totalWeightGrams()

                        : Optional.empty();

        return resolve(

                baselineProfile,

                plannedCargoWeightGrams
        );
    }
}