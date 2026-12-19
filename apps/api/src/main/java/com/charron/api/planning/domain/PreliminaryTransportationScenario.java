package com.charron.api.planning.domain;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.SystemHandlingDurationDefaults;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Applicability;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.Assumptions;

import com.charron.api.planning.domain
        .ShipmentSequenceHandlingResolver.CargoScope;

import com.charron.api.planning.domain
        .ShipmentTransportationOpportunityAssessment.SequenceInputs;

import com.charron.api.shipment.domain
        .ShipmentGeographicCandidateAssessment;

import com.charron.api.shipment.domain
        .ShipmentGeographicSequence;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Establishes explicit assumptions for preliminary
 * transportation opportunity assessment.
 *
 * These assumptions support planning only. They do not
 * establish verified loading or dispatch feasibility.
 */
public final class PreliminaryTransportationScenario {

    public static final String BASIS_REFERENCE =
            "charron:preliminary-transportation-scenario:v1";

    private PreliminaryTransportationScenario() {
    }

    // ========================================================
    // Candidate transportation scenarios
    // ========================================================

    public static Map<ShipmentGeographicSequence, SequenceInputs>
    inputsFor(

            ShipmentGeographicCandidateAssessment candidate,

            Instant initialArrivalAt

    ) {

        Objects.requireNonNull(candidate);
        Objects.requireNonNull(initialArrivalAt);

        var inputs =
                new EnumMap<
                        ShipmentGeographicSequence,
                        SequenceInputs>(
                        ShipmentGeographicSequence.class
                );

        for (var geographicSequence :
                ShipmentGeographicSequence.values()) {

            var sequence = new ShipmentPlanningSequence(

                    candidate.referenceShipment(),

                    candidate.candidateShipment(),

                    geographicSequence
            );

            inputs.put(

                    geographicSequence,

                    inputsFor(
                            sequence,
                            initialArrivalAt
                    )
            );
        }

        return Map.copyOf(inputs);
    }

    // ========================================================
    // Individual transportation sequence assumptions
    // ========================================================

    public static SequenceInputs inputsFor(

            ShipmentPlanningSequence sequence,

            Instant initialArrivalAt

    ) {

        Objects.requireNonNull(sequence);
        Objects.requireNonNull(initialArrivalAt);

        var context =
                ShipmentSequenceOperationalContext.derive(
                        sequence
                );

        var reconfiguration =
                new EnumMap<Action, Applicability>(
                        Action.class
                );

        var fallbackProfiles =
                new EnumMap<Action, HandlingDurationProfile>(
                        Action.class
                );

        for (var stop : context.stops()) {

            Action action = stop.stop().action();

            // Conservatively include reconfiguration
            // whenever another planned shipment remains aboard.

            reconfiguration.put(

                    action,

                    stop.otherPlannedShipmentRemainsAboard()

                            ? Applicability.REQUIRED

                            : Applicability.NOT_REQUIRED
            );

            fallbackProfiles.put(

                    action,

                    SystemHandlingDurationDefaults.profile()
            );
        }

        var assumptions = new Assumptions(

                CargoScope.PLANNED_SHIPMENTS_ONLY,

                // Shared location identity does not establish
                // continuous visit or internal transfer requirements.

                Map.of(),

                reconfiguration
        );

        return new SequenceInputs(

                initialArrivalAt,

                assumptions,

                fallbackProfiles,

                // No verified operator, routing, or historical
                // transfer estimates are supplied by this scenario.

                Map.of()
        );
    }
}